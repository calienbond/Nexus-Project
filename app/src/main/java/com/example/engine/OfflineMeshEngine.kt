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

enum class MeshPriority(val rank: Int) {
    EMERGENCY(0),
    DIRECT(1),
    SHELL_SYNC(2),
    PUBLIC_FEEDS(3)
}

enum class SenderKind {
    HUMAN,
    AI_AGENT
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
    val mac: String = "",
    val priority: MeshPriority = MeshPriority.DIRECT,
    val expiresAtMs: Long = 0L,
    val senderKind: SenderKind = SenderKind.HUMAN,
    val signatureB64: String = "",
    val signerPubKeyB64: String = ""
) {
    fun resolvedDigest(): String =
        payloadDigest.ifBlank { MeshSecurityAndGeo.sha256Hex(payload, 16) }

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > 0L && nowMs > expiresAtMs

    fun exceedsSizeCap(maxBytes: Int = MAX_PACKET_BYTES): Boolean =
        payload.toByteArray(Charsets.UTF_8).size > maxBytes

    fun canonicalForMac(): String =
        "v1|$id|$parentHash|$ttl|$fromPeerId|$transport|$nexusHash|${resolvedDigest()}|$geohash|$timestampMs|${priority.name}|${senderKind.name}|$expiresAtMs"

    companion object {
        const val DEFAULT_TTL = 3
        const val MAX_PACKET_BYTES = 16_384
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
    val localLabel: String = NexusNeighborWifiEngine.DEFAULT_HOTSPOT_SSID,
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
    private val localLabel: String = NexusNeighborWifiEngine.DEFAULT_HOTSPOT_SSID,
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
                put("prio", signed.priority.name)
                if (signed.expiresAtMs > 0L) put("exp", signed.expiresAtMs)
                put("skind", signed.senderKind.name)
                if (signed.signatureB64.isNotBlank()) put("sig", signed.signatureB64)
                if (signed.signerPubKeyB64.isNotBlank()) put("pub", signed.signerPubKeyB64)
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
                mac = o.optString("mac", ""),
                priority = runCatching { MeshPriority.valueOf(o.optString("prio", MeshPriority.DIRECT.name)) }
                    .getOrDefault(MeshPriority.DIRECT),
                expiresAtMs = o.optLong("exp", 0L),
                senderKind = runCatching { SenderKind.valueOf(o.optString("skind", SenderKind.HUMAN.name)) }
                    .getOrDefault(SenderKind.HUMAN),
                signatureB64 = o.optString("sig", ""),
                signerPubKeyB64 = o.optString("pub", "")
            )
            if (pkt.exceedsSizeCap()) return null
            if (pkt.isExpired()) return null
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
            AtomicFileStore.writeTextAtomic(outFile, json, Charsets.UTF_8).getOrThrow()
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
                "Relay HMAC-SHA256 + AES-256-GCM ON"
            } else {
                "Private-by-default (capability beacons only; no plaintext payloads)"
            }
        )
    }

    fun getSharedPassphrase(): String = sharedPassphrase

    fun currentAnonNodeId(): String = MeshPrivacyGuard.rotateAnonNodeId(localPeerId)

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
        if (packet.isExpired() || packet.exceedsSizeCap()) {
            _state.value = _state.value.copy(
                packetsDroppedIntegrity = _state.value.packetsDroppedIntegrity + 1,
                lastPacketNote = "Dropped expired/oversized frame from ${packet.fromLabel}"
            )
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

    /** Merges a peer discovered by an optional add-on transport (e.g. Freeinternet dongle LAN) into the unified table. */
    @Synchronized
    fun mergeExternalPeer(peer: MeshPeer) {
        if (peer.peerId.isBlank() || peer.peerId == localPeerId) return
        val cur = _state.value
        val existing = cur.peers.filterNot { it.peerId == peer.peerId }
        _state.value = cur.copy(
            peers = (listOf(peer) + existing).take(24)
        )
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

    fun startLanMesh(
        onPacket: (MeshPacket) -> Unit,
        onRawHeard: (peerId: String, text: String, senderIp: String) -> Unit = { _, _, _ -> },
        onDonglePeerHandshake: (peerId: String, label: String, senderIp: String) -> Unit = { _, _, _ -> },
        onGibberLinkFrame: (frame: GibberLinkProtocol.Frame, senderIp: String) -> Unit = { _, _ -> },
        onCalienFrame: (rawFrame: String, senderIp: String) -> Unit = { _, _ -> },
        onGeneFrame: (rawFrame: String, senderIp: String) -> Unit = { _, _ -> },
        onFileMeshFrame: (rawFrame: String, senderIp: String) -> Unit = { _, _ -> }
    ) {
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
                    val rawWire = String(dp.data, 0, dp.length, Charsets.UTF_8)
                    val senderIp = dp.address?.hostAddress ?: "LAN"
                    val raw = if (MeshPrivacyGuard.isEncryptedEnvelope(rawWire)) {
                        when (val u = MeshAutoCipherEngine.unwrapInbound(rawWire, sharedPassphrase)) {
                            is MeshAutoCipherEngine.UnwrapResult.Decrypted -> u.plaintext
                            is MeshAutoCipherEngine.UnwrapResult.OpenMetadata -> u.plaintext
                            is MeshAutoCipherEngine.UnwrapResult.Rejected -> continue
                        }
                    } else {
                        rawWire
                    }
                    val heard = NexusMicProtocol.parseHeardPacket(raw)
                    if (heard != null) {
                        val (heardNodeId, rawHeardText) = heard
                        val anonSelf = currentAnonNodeId()
                        if (heardNodeId != localPeerId && heardNodeId != anonSelf) {
                            val decodedText = if (MeshPrivacyGuard.isEncryptedEnvelope(rawHeardText)) {
                                MeshPrivacyGuard.decryptPayload(rawHeardText, sharedPassphrase) ?: continue
                            } else {
                                rawHeardText
                            }
                            onRawHeard(heardNodeId, decodedText, senderIp)
                        }
                        continue
                    }
                    val hs = DongleHandshakeProtocol.parseHandshake(raw)
                    if (hs != null) {
                        val anonSelf = currentAnonNodeId()
                        if (hs.nodeId != localPeerId && hs.nodeId != anonSelf) {
                            onDonglePeerHandshake(hs.nodeId, hs.label, senderIp)
                            if (!hs.isAck && dp.address != null) {
                                val ackBytes = DongleHandshakeProtocol.formatAck(
                                    anonSelf,
                                    MeshPrivacyGuard.BROADCAST_NAME,
                                    MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
                                ).toByteArray(Charsets.UTF_8)
                                runCatching {
                                    sock.send(DatagramPacket(ackBytes, ackBytes.size, dp.address, dp.port))
                                }
                            }
                        }
                        continue
                    }
                    if (raw.startsWith("${GibberLinkProtocol.MAGIC}|") || raw.startsWith("${GibberLinkProtocol.COMPACT_MAGIC}|")) {
                        val glFrame = GibberLinkProtocol.decodeAnyFrame(raw, sharedPassphrase)
                        val anonSelf = currentAnonNodeId()
                        val selfSuffix = anonSelf.removePrefix("anon-").take(6)
                        if (glFrame != null && glFrame.anonNodeId != anonSelf && !glFrame.anonNodeId.endsWith(selfSuffix)) {
                            onGibberLinkFrame(glFrame, senderIp)
                        }
                        continue
                    }
                    if (raw.startsWith(CalienBeaconMatrixEngine.BEACON_PREFIX)) {
                        onCalienFrame(raw, senderIp)
                        continue
                    }
                    if (raw.startsWith(NexusGeneEngine.SIGNED_PREFIX)) {
                        onGeneFrame(raw, senderIp)
                        continue
                    }
                    if (raw.startsWith(UniversalFileMeshEngine.MESH_FRAME_PREFIX)) {
                        onFileMeshFrame(raw, senderIp)
                        continue
                    }
                    val pkt = decodePacketJson(raw, MeshTransport.LAN_UDP.label, sharedPassphrase) ?: continue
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
        includeLocation: Boolean = false,
        allowPlaintextPayload: Boolean = false,
        onComplete: (Boolean) -> Unit = {}
    ) {
        lastBeaconSentMs = System.currentTimeMillis()
        val anonId = currentAnonNodeId()
        val safePayload = when {
            sharedPassphrase.isNotBlank() && payload.isNotBlank() ->
                MeshPrivacyGuard.encryptPayload(payload, sharedPassphrase) ?: MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
            allowPlaintextPayload -> payload
            else -> MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
        }
        val pkt = MeshPacket(
            id = UUID.randomUUID().toString().take(12),
            fromPeerId = anonId,
            fromLabel = MeshPrivacyGuard.BROADCAST_NAME,
            transport = MeshTransport.LAN_UDP.label,
            payload = safePayload,
            nexusHash = nexusHash,
            swarmOrderR = swarmOrderR,
            parentHash = parentHash,
            ttl = ttl.coerceIn(1, 4),
            geohash = if (includeLocation) geohash.take(4) else ""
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
                    fromPeerId = anonId,
                    toPeerId = "*",
                    transport = MeshTransport.LAN_UDP.label,
                    direction = "TX",
                    label = MeshPrivacyGuard.BROADCAST_NAME,
                    timestampMs = System.currentTimeMillis()
                )
                val cur = _state.value
                _state.value = cur.copy(
                    recentPulses = (listOf(txPulse) + cur.recentPulses).take(16),
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = "Broadcast ${MeshPrivacyGuard.BROADCAST_NAME} :$udpPort (#$nexusHash)"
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

    /**
     * Broadcasts `NEXUS_HEARD|anonNodeId|payload` on UDP :47470.
     * Private by default: refuses plaintext broadcast unless [allowPlaintextBroadcast] is true
     * or a shared passphrase encrypts the payload with AES-256-GCM (`ENC1:...`).
     */
    fun broadcastRawHeardPacket(
        text: String,
        nodeId: String = currentAnonNodeId(),
        allowPlaintextBroadcast: Boolean = false,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val encBody = if (sharedPassphrase.isNotBlank()) {
            MeshPrivacyGuard.encryptPayload(text, sharedPassphrase)
        } else null
        if (encBody == null && !allowPlaintextBroadcast) {
            onComplete(false)
            return
        }
        val wireBody = encBody ?: text
        val anonId = MeshPrivacyGuard.rotateAnonNodeId(nodeId)
        val wire = NexusMicProtocol.formatHeardPacket(anonId, wireBody)
        val bytes = wire.toByteArray(Charsets.UTF_8)
        thread(start = true, isDaemon = true, name = "NexusHeardTx") {
            var ok = false
            try {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val bcast = InetAddress.getByName("255.255.255.255")
                    sock.send(DatagramPacket(bytes, bytes.size, bcast, udpPort))
                }
                ok = true
                val cur = _state.value
                val txPulse = MeshPacketPulse(
                    id = "heard_${System.currentTimeMillis()}",
                    fromPeerId = anonId,
                    toPeerId = "*",
                    transport = MeshTransport.LAN_UDP.label,
                    direction = "TX",
                    label = if (encBody != null) "ENC1 heard" else "opt-in heard",
                    timestampMs = System.currentTimeMillis()
                )
                _state.value = cur.copy(
                    recentPulses = (listOf(txPulse) + cur.recentPulses).take(16),
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = if (encBody != null) "TX encrypted :$udpPort" else "TX opt-in :$udpPort"
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    lastPacketNote = "Heard TX error: ${t.message ?: "no local Wi-Fi/hotspot"}"
                )
            } finally {
                onComplete(ok)
            }
        }
    }

    /**
     * Synchronous best-effort UDP :47470 broadcast routed through [MeshAutoCipherEngine]:
     * automatically encrypts when keyed, allows only PII-free open metadata when unkeyed,
     * and refuses unkeyed private plaintext.
     */
    fun trySendRawBlocking(rawPayload: String): Boolean {
        val wire = when (val wrapped = MeshAutoCipherEngine.wrapOutbound(rawPayload, sharedPassphrase)) {
            is MeshAutoCipherEngine.WrapResult.Encrypted -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.OpenMetadata -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                _state.value = _state.value.copy(lastPacketNote = wrapped.reason)
                return false
            }
        }
        val bytes = wire.toByteArray(Charsets.UTF_8)
        return runCatching {
            DatagramSocket().use { sock ->
                sock.broadcast = true
                val bcast = InetAddress.getByName("255.255.255.255")
                sock.send(DatagramPacket(bytes, bytes.size, bcast, udpPort))
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Broadcasts a privacy-checked GibberLink (`GL1`/`GLC`) frame over UDP :47470.
     * Blocks unencrypted `TRANSLATE`/`DATA` frames and any frame containing personal info.
     */
    fun sendGibberLinkFrame(rawFrame: String, onComplete: (Boolean) -> Unit = {}) {
        if (!GibberLinkProtocol.isSafeForMeshBroadcast(rawFrame)) {
            onComplete(false)
            return
        }
        val bytes = rawFrame.toByteArray(Charsets.UTF_8)
        thread(start = true, isDaemon = true, name = "NexusGibberLinkTx") {
            var ok = false
            try {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val bcast = InetAddress.getByName("255.255.255.255")
                    sock.send(DatagramPacket(bytes, bytes.size, bcast, udpPort))
                }
                ok = true
                val cur = _state.value
                val txPulse = MeshPacketPulse(
                    id = "gl_${System.currentTimeMillis()}",
                    fromPeerId = currentAnonNodeId(),
                    toPeerId = "*",
                    transport = MeshTransport.LAN_UDP.label,
                    direction = "TX",
                    label = "GibberLink",
                    timestampMs = System.currentTimeMillis()
                )
                _state.value = cur.copy(
                    recentPulses = (listOf(txPulse) + cur.recentPulses).take(16),
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = "TX GibberLink :$udpPort"
                )
            } catch (_: Throwable) {
                ok = false
            } finally {
                onComplete(ok)
            }
        }
    }

    /**
     * Broadcasts a zero-toll, zero-extraction `CALIEN1|` beacon or `CALIEN1|SYNC|` horizontal
     * cascade frame over UDP :47470 using [MeshAutoCipherEngine].
     */
    fun sendCalienFrame(rawFrame: String, onComplete: (Boolean) -> Unit = {}) {
        if (!rawFrame.startsWith(CalienBeaconMatrixEngine.BEACON_PREFIX)) {
            onComplete(false)
            return
        }
        thread(start = true, isDaemon = true, name = "NexusCalienTx") {
            val ok = trySendRawBlocking(rawFrame)
            if (ok) {
                val cur = _state.value
                val txPulse = MeshPacketPulse(
                    id = "cal_${System.currentTimeMillis()}",
                    fromPeerId = currentAnonNodeId(),
                    toPeerId = "*",
                    transport = MeshTransport.LAN_UDP.label,
                    direction = "TX",
                    label = if (rawFrame.startsWith(CalienHorizontalSyncEngine.SYNC_PREFIX)) "CALIEN1 sync" else "CALIEN1 beacon",
                    timestampMs = System.currentTimeMillis()
                )
                _state.value = cur.copy(
                    recentPulses = (listOf(txPulse) + cur.recentPulses).take(16),
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = "TX ${txPulse.label} :$udpPort"
                )
            }
            onComplete(ok)
        }
    }

    /**
     * Broadcasts an opt-in, CRC32-hashed, TTL-bounded `NXGENE1|S|` frame over UDP :47470.
     * Callers MUST verify `gene.shareOptIn == true` and Air-Gap OFF before invoking.
     */
    fun sendGeneFrame(rawFrame: String, onComplete: (Boolean) -> Unit = {}) {
        if (!rawFrame.startsWith(NexusGeneEngine.SIGNED_PREFIX)) {
            onComplete(false)
            return
        }
        thread(start = true, isDaemon = true, name = "NexusGeneTx") {
            val ok = trySendRawBlocking(rawFrame)
            if (ok) {
                val cur = _state.value
                val txPulse = MeshPacketPulse(
                    id = "gen_${System.currentTimeMillis()}",
                    fromPeerId = currentAnonNodeId(),
                    toPeerId = "*",
                    transport = MeshTransport.LAN_UDP.label,
                    direction = "TX",
                    label = "NXGENE1|S| opt-in",
                    timestampMs = System.currentTimeMillis()
                )
                _state.value = cur.copy(
                    recentPulses = (listOf(txPulse) + cur.recentPulses).take(16),
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = "TX opt-in NXGENE1|S| :$udpPort"
                )
            }
            onComplete(ok)
        }
    }

    /** Broadcasts a CRC32-checked `NXMESH1|` file manifest frame over UDP :47470 (used by 7s auto-sync). */
    fun sendFileMeshFrame(rawFrame: String, onComplete: (Boolean) -> Unit = {}) {
        if (!rawFrame.startsWith(UniversalFileMeshEngine.MESH_FRAME_PREFIX)) {
            onComplete(false)
            return
        }
        thread(start = true, isDaemon = true, name = "NexusFileMeshTx") {
            val ok = trySendRawBlocking(rawFrame)
            if (ok) {
                val cur = _state.value
                _state.value = cur.copy(
                    packetsSent = cur.packetsSent + 1,
                    lastPacketNote = "TX NXMESH1| sync :$udpPort"
                )
            }
            onComplete(ok)
        }
    }
}
