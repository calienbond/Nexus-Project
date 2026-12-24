package com.example.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.UUID
import kotlin.concurrent.thread

enum class MeshTransport(val label: String) {
    LAN_UDP("LAN / Hotspot UDP"),
    ACOUSTIC_BFSK("Acoustic BFSK"),
    FILE_RELAY("Offline File Relay")
}

data class MeshPacket(
    val id: String,
    val fromPeerId: String,
    val fromLabel: String,
    val transport: String,
    val payload: String,
    val nexusHash: String,
    val swarmOrderR: Float,
    val timestampMs: Long = System.currentTimeMillis(),
    val parentHash: String = "",
    val ttl: Int = DEFAULT_TTL,
    val payloadDigest: String = "",
    val geohash: String = "",
    val mac: String = ""
) {
    fun resolvedDigest(): String =
        payloadDigest.ifBlank { MeshSecurityAndGeo.sha256Hex(payload, 16) }

    fun canonicalForMac(): String =
        "v1|$id|$parentHash|$ttl|$fromPeerId|$transport|$nexusHash|${resolvedDigest()}|$geohash|$timestampMs"

    companion object {
        const val DEFAULT_TTL = 3
    }
}

data class MeshPeer(
    val peerId: String,
    val label: String,
    val transport: String,
    val endpoint: String,
    val nexusHash: String,
    val swarmOrderR: Float,
    val lastSeenMs: Long,
    val geohash: String = "",
    val verifiedMac: Boolean = false
)

data class MeshPacketPulse(
    val id: String,
    val fromPeerId: String,
    val toPeerId: String,
    val transport: String,
    val direction: String, // "TX" or "RX"
    val label: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class OfflineMeshState(
    val localPeerId: String = "",
    val localLabel: String = "LocalForge Node",
    val isLanMeshRunning: Boolean = false,
    val localEndpoints: List<String> = emptyList(),
    val peers: List<MeshPeer> = emptyList(),
    val recentPulses: List<MeshPacketPulse> = emptyList(),
    val packetsSent: Int = 0,
    val packetsReceived: Int = 0,
    val packetsDroppedIntegrity: Int = 0,
    val packetsDroppedTtl: Int = 0,
    val signingEnabled: Boolean = false,
    val lastPacketNote: String = "Offline mesh standby — zero internet required.",
    val udpPort: Int = DEFAULT_PORT
) {
    fun activeTransportsSummary(isAcousticListening: Boolean): String {
        val active = mutableListOf<String>()
        if (isLanMeshRunning) active += "LAN:$udpPort"
        if (isAcousticListening) active += "BFSK-Mic"
        active += "FileRelay"
        return active.joinToString(" + ")
    }

    companion object {
        const val DEFAULT_PORT = 47470
    }
}

/**
 * Unified 100% offline multi-transport mesh router for LocalForge / Nexus.
 * Meshes together:
 *   1. LAN / Wi-Fi Hotspot / Ethernet UDP broadcast (zero internet, zero location/BLE perms)
 *   2. Acoustic BFSK Air-Link (speaker/mic sound waves, Android ↔ iOS cross-platform)
 *   3. Offline File Relay Bundle (`.nexus.json` via USB, SD, AirDrop, Nearby Share, Bluetooth file)
 *
 * Strictly deduplicates packets by ID across all transports and reports zero fabricated peers.
 */
class OfflineMeshEngine(
    private val localPeerId: String = UUID.randomUUID().toString().take(8),
    private val localLabel: String = "A16-${android.os.Build.MODEL?.take(10)?.ifBlank { "Node" } ?: "Node"}",
    private val udpPort: Int = OfflineMeshState.DEFAULT_PORT
) {
    companion object {
        private const val MAGIC = "LF_NEXUS_1"
        private const val MAX_SEEN_IDS = 128

        fun encodePacketJson(packet: MeshPacket, sharedPassphrase: String = ""): String {
            val digest = packet.resolvedDigest()
            val signed = packet.copy(payloadDigest = digest)
            val mac = signed.mac.ifBlank {
                MeshSecurityAndGeo.computeHmacHex(signed.canonicalForMac(), sharedPassphrase)
            }
            return JSONObject().apply {
                put("magic", MAGIC)
                put("id", signed.id)
                put("from", signed.fromPeerId)
                put("label", signed.fromLabel)
                put("transport", signed.transport)
                put("payload", signed.payload.take(240))
                put("hash", signed.nexusHash)
                put("swarmR", signed.swarmOrderR.toDouble())
                put("ts", signed.timestampMs)
                put("parent", signed.parentHash)
                put("ttl", signed.ttl)
                put("digest", digest)
                if (signed.geohash.isNotBlank()) put("geo", signed.geohash.take(6))
                if (mac.isNotBlank()) put("mac", mac)
            }.toString()
        }

        fun decodePacketJson(
            raw: String,
            fallbackTransport: String,
            sharedPassphrase: String = ""
        ): MeshPacket? = runCatching {
            val o = JSONObject(raw)
            if (o.optString("magic") != MAGIC) return null
            val id = o.optString("id")
            if (id.isBlank()) return null
            val pkt = MeshPacket(
                id = id,
                fromPeerId = o.optString("from", "unknown"),
                fromLabel = o.optString("label", "Peer"),
                transport = o.optString("transport", fallbackTransport).ifBlank { fallbackTransport },
                payload = o.optString("payload", ""),
                nexusHash = o.optString("hash", "00000000"),
                swarmOrderR = o.optDouble("swarmR", 0.5).toFloat().coerceIn(0f, 1f),
                timestampMs = o.optLong("ts", System.currentTimeMillis()),
                parentHash = o.optString("parent", ""),
                ttl = o.optInt("ttl", MeshPacket.DEFAULT_TTL),
                payloadDigest = o.optString("digest", ""),
                geohash = o.optString("geo", "").take(6),
                mac = o.optString("mac", "")
            )
            // Verify payload digest if sender provided one
            if (pkt.payloadDigest.isNotBlank()) {
                val actual = MeshSecurityAndGeo.sha256Hex(pkt.payload, pkt.payloadDigest.length)
                if (!actual.equals(pkt.payloadDigest, ignoreCase = true)) return null
            }
            // Verify HMAC-SHA256 when a shared passphrase is configured
            if (sharedPassphrase.isNotBlank() &&
                !MeshSecurityAndGeo.verifyHmacHex(pkt.canonicalForMac(), sharedPassphrase, pkt.mac)
            ) {
                return null
            }
            pkt
        }.getOrNull()

        fun detectLocalIpv4Addresses(): List<String> = runCatching {
            val out = mutableListOf<String>()
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { out.add(it) }
                    }
                }
            }
            out.distinct()
        }.getOrDefault(emptyList())

        fun exportRelayBundle(
            context: Context,
            meshState: OfflineMeshState,
            nexusState: NexusState,
            swarmOrderR: Float,
            blackboard: List<BlackboardEntry>
        ): File {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(dir, "nexus_relay_${nexusState.fingerprintHash}.nexus.json")
            val bbArr = JSONArray()
            blackboard.takeLast(8).forEach { e ->
                bbArr.put(
                    JSONObject().apply {
                        put("source", e.source)
                        put("summary", e.summary)
                        put("quantTag", e.quantTag)
                    }
                )
            }
            val json = JSONObject().apply {
                put("magic", MAGIC)
                put("id", UUID.randomUUID().toString().take(12))
                put("from", meshState.localPeerId)
                put("label", meshState.localLabel)
                put("transport", MeshTransport.FILE_RELAY.label)
                put("hash", nexusState.fingerprintHash)
                put("swarmR", swarmOrderR.toDouble())
                put("payload", "Relay bundle: ${nexusState.lastDeltaSummary}".take(200))
                put("blackboard", bbArr)
                put("ts", System.currentTimeMillis())
            }.toString(2)
            outFile.writeText(json, Charsets.UTF_8)
            return outFile
        }

        fun shareRelayBundle(
            context: Context,
            meshState: OfflineMeshState,
            nexusState: NexusState,
            swarmOrderR: Float,
            blackboard: List<BlackboardEntry>
        ): Result<File> = runCatching {
            val file = exportRelayBundle(context, meshState, nexusState, swarmOrderR, blackboard)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share Nexus Offline Relay").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            file
        }

        fun parseRelayBundle(raw: String): Pair<MeshPacket, List<String>>? {
            val pkt = decodePacketJson(raw, MeshTransport.FILE_RELAY.label) ?: return null
            val notes = mutableListOf<String>()
            runCatching {
                val arr = JSONObject(raw).optJSONArray("blackboard") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val summary = item.optString("summary")
                    if (summary.isNotBlank()) notes += "[${item.optString("source", "peer")}] $summary"
                }
            }
            return pkt to notes
        }
    }

    private val _state = MutableStateFlow(
        OfflineMeshState(
            localPeerId = localPeerId,
            localLabel = localLabel,
            localEndpoints = detectLocalIpv4Addresses(),
            udpPort = udpPort
        )
    )
    val state: StateFlow<OfflineMeshState> = _state.asStateFlow()

    private val seenIds = LinkedHashSet<String>()
    @Volatile
    private var rxRunning = false
    private var rxSocket: DatagramSocket? = null
    @Volatile
    private var sharedPassphrase: String = ""
    @Volatile
    private var lastBeaconSentMs: Long = 0L

    fun setSharedPassphrase(passphrase: String) {
        sharedPassphrase = passphrase.trim()
        _state.value = _state.value.copy(
            signingEnabled = sharedPassphrase.isNotBlank(),
            lastPacketNote = if (sharedPassphrase.isNotBlank()) {
                "Relay HMAC-SHA256 signing ON"
            } else {
                "Open neighbor mode (unsigned local mesh)"
            }
        )
    }

    fun canBroadcastBeacon(
        nowMs: Long = System.currentTimeMillis(),
        minIntervalMs: Long = 15_000L
    ): Boolean = MeshSecurityAndGeo.canSendBeacon(lastBeaconSentMs, nowMs, minIntervalMs)

    fun refreshInterfaces() {
        _state.value = _state.value.copy(localEndpoints = detectLocalIpv4Addresses())
    }

    /** Records & deduplicates an incoming packet from ANY transport (LAN, Acoustic, File Relay). */
    @Synchronized
    fun ingestPacket(packet: MeshPacket, endpoint: String = packet.transport): Boolean {
        if (packet.fromPeerId == localPeerId) return false
        if (packet.ttl <= 0) {
            _state.value = _state.value.copy(packetsDroppedTtl = _state.value.packetsDroppedTtl + 1)
            return false
        }
        val key = sharedPassphrase
        val macOk = MeshSecurityAndGeo.verifyHmacHex(packet.canonicalForMac(), key, packet.mac)
        if (!macOk) {
            _state.value = _state.value.copy(
                packetsDroppedIntegrity = _state.value.packetsDroppedIntegrity + 1,
                lastPacketNote = "Dropped tampered/unsigned frame from ${packet.fromLabel}"
            )
            return false
        }
        if (packet.payloadDigest.isNotBlank()) {
            val actual = MeshSecurityAndGeo.sha256Hex(packet.payload, packet.payloadDigest.length)
            if (!actual.equals(packet.payloadDigest, ignoreCase = true)) {
                _state.value = _state.value.copy(
                    packetsDroppedIntegrity = _state.value.packetsDroppedIntegrity + 1,
                    lastPacketNote = "Dropped digest mismatch from ${packet.fromLabel}"
                )
                return false
            }
        }
        if (!seenIds.add(packet.id)) return false
        while (seenIds.size > MAX_SEEN_IDS) {
            val first = seenIds.iterator().next()
            seenIds.remove(first)
        }
        val cur = _state.value
        val existing = cur.peers.filterNot { it.peerId == packet.fromPeerId }
        val updatedPeer = MeshPeer(
            peerId = packet.fromPeerId,
            label = packet.fromLabel,
            transport = packet.transport,
            endpoint = endpoint,
            nexusHash = packet.nexusHash,
            swarmOrderR = packet.swarmOrderR,
            lastSeenMs = packet.timestampMs,
            geohash = packet.geohash.take(6),
            verifiedMac = key.isNotBlank() && packet.mac.isNotBlank()
        )
        val rxPulse = MeshPacketPulse(
            id = "rx_${packet.id}",
            fromPeerId = packet.fromPeerId,
            toPeerId = localPeerId,
            transport = packet.transport,
            direction = "RX",
            label = packet.payload.take(28),
            timestampMs = System.currentTimeMillis()
        )
        _state.value = cur.copy(
            peers = (listOf(updatedPeer) + existing).take(16),
            recentPulses = (listOf(rxPulse) + cur.recentPulses).take(16),
            packetsReceived = cur.packetsReceived + 1,
            lastPacketNote = "RX [${packet.transport}] ${packet.fromLabel}: ${packet.payload.take(48)}"
        )
        return true
    }

    /** Records an acoustic BFSK packet received through AcousticModemEngine into the unified mesh. */
    fun ingestAcousticPayload(text: String, nexusHash: String = "acoust", swarmOrderR: Float = 0.5f): Boolean {
        val pkt = MeshPacket(
            id = "bfsk_${text.hashCode()}_${System.currentTimeMillis() / 2000L}",
            fromPeerId = "acoustic_${text.take(4)}",
            fromLabel = "Acoustic Peer",
            transport = MeshTransport.ACOUSTIC_BFSK.label,
            payload = text,
            nexusHash = nexusHash,
            swarmOrderR = swarmOrderR
        )
        return ingestPacket(pkt, "Speaker/Mic")
    }

    fun startLanMesh(onPacket: (MeshPacket) -> Unit) {
        if (rxRunning) return
        rxRunning = true
        refreshInterfaces()
        _state.value = _state.value.copy(
            isLanMeshRunning = true,
            lastPacketNote = "LAN/Hotspot UDP listening on :$udpPort (offline-ready)"
        )
        thread(start = true, isDaemon = true, name = "NexusLanMeshRx") {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(udpPort))
                }
                rxSocket = sock
                val buf = ByteArray(2048)
                while (rxRunning) {
                    val dp = DatagramPacket(buf, buf.size)
                    sock.receive(dp)
                    val raw = String(dp.data, 0, dp.length, Charsets.UTF_8)
                    val pkt = decodePacketJson(raw, MeshTransport.LAN_UDP.label, sharedPassphrase) ?: continue
                    val senderIp = dp.address?.hostAddress ?: "LAN"
                    if (ingestPacket(pkt, senderIp)) {
                        onPacket(pkt)
                    }
                }
            } catch (t: Throwable) {
                if (rxRunning) {
                    _state.value = _state.value.copy(
                        lastPacketNote = "LAN mesh stopped: ${t.message ?: "socket closed"}"
                    )
                }
            } finally {
                rxRunning = false
                runCatching { rxSocket?.close() }
                rxSocket = null
                _state.value = _state.value.copy(isLanMeshRunning = false)
            }
        }
    }

    fun stopLanMesh() {
        rxRunning = false
        runCatching { rxSocket?.close() }
        rxSocket = null
        _state.value = _state.value.copy(
            isLanMeshRunning = false,
            lastPacketNote = "LAN mesh standby"
        )
    }

    fun broadcastLanPacket(
        payload: String,
        nexusHash: String,
        swarmOrderR: Float,
        geohash: String = "",
        parentHash: String = "",
        ttl: Int = MeshPacket.DEFAULT_TTL,
        onComplete: (Boolean) -> Unit = {}
    ) {
        lastBeaconSentMs = System.currentTimeMillis()
        val pkt = MeshPacket(
            id = UUID.randomUUID().toString().take(12),
            fromPeerId = localPeerId,
            fromLabel = localLabel,
            transport = MeshTransport.LAN_UDP.label,
            payload = payload,
            nexusHash = nexusHash,
            swarmOrderR = swarmOrderR,
            parentHash = parentHash,
            ttl = ttl.coerceIn(1, 4),
            geohash = geohash.take(4) // coarse privacy cell only
        )
        synchronized(this) { seenIds.add(pkt.id) }
        val bytes = encodePacketJson(pkt, sharedPassphrase).toByteArray(Charsets.UTF_8)
        thread(start = true, isDaemon = true, name = "NexusLanMeshTx") {
            var ok = false
            try {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val bcast = InetAddress.getByName("255.255.255.255")
                    sock.send(DatagramPacket(bytes, bytes.size, bcast, udpPort))
                }
                ok = true
                val txPulse = MeshPacketPulse(
                    id = "tx_${pkt.id}",
                    fromPeerId = localPeerId,
                    toPeerId = "*",
                    transport = MeshTransport.LAN_UDP.label,
                    direction = "TX",
                    label = payload.take(28),
                    timestampMs = System.currentTimeMillis()
                )
                val cur = _state.value
                _state.value = cur.copy(
                    recentPulses = (listOf(txPulse) + cur.recentPulses).take(16),
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = "Broadcast LAN :$udpPort (#$nexusHash)"
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    lastPacketNote = "LAN TX error: ${t.message ?: "no local Wi-Fi/hotspot"}"
                )
            } finally {
                onComplete(ok)
            }
        }
    }
}
