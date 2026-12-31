package com.example.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import kotlin.concurrent.thread

data class NeighborPeerNode(
    val peerId: String,
    val label: String,
    val ipAddress: String,
    val coarseGeohash: String = "",
    val hasGatewayUplink: Boolean = false,
    val guestIsolated: Boolean = true,
    val swarmOrderR: Float = 0.5f,
    val packetsAccepted: Int = 0,
    val packetsRateLimited: Int = 0,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class StoredForwardEnvelope(
    val id: String,
    val fromPeerId: String,
    val fromLabel: String,
    val body: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val ttl: Int = 3
)

data class RateLimitDecision(
    val allowed: Boolean,
    val remainingTokens: Int
)

/**
 * Pure-Kotlin per-client token bucket for guest-isolated neighbor Wi-Fi clients.
 * Refills at `refillPerSec` up to `capacity` tokens per client key.
 */
class ClientRateLimiter(
    private val capacity: Int = 12,
    private val windowMs: Long = 10_000L
) {
    private data class Bucket(var tokens: Double, var lastRefillMs: Long)
    private val buckets = mutableMapOf<String, Bucket>()

    @Synchronized
    fun check(clientKey: String, nowMs: Long = System.currentTimeMillis()): RateLimitDecision {
        val b = buckets.getOrPut(clientKey) { Bucket(capacity.toDouble(), nowMs) }
        val elapsed = (nowMs - b.lastRefillMs).coerceAtLeast(0L)
        val refill = (elapsed.toDouble() / windowMs.toDouble()) * capacity.toDouble()
        b.tokens = (b.tokens + refill).coerceAtMost(capacity.toDouble())
        b.lastRefillMs = nowMs
        return if (b.tokens >= 1.0) {
            b.tokens -= 1.0
            RateLimitDecision(allowed = true, remainingTokens = b.tokens.toInt())
        } else {
            RateLimitDecision(allowed = false, remainingTokens = 0)
        }
    }
}

data class NeighborWifiState(
    val hotspotActive: Boolean = false,
    val configuredSsid: String = NexusNeighborWifiEngine.DEFAULT_HOTSPOT_SSID,
    val configuredPassphrase: String = NexusNeighborWifiEngine.DEFAULT_HOTSPOT_PASSPHRASE,
    val alwaysBroadcastHotspot: Boolean = true,
    val usingOsAssignedCredentials: Boolean = false,
    val hotspotSsid: String = "",
    val hotspotPassphrase: String = "",
    val hotspotNote: String = "Always-broadcast target: Freewifi / Freewifi. Auto-starts LocalOnlyHotspot when Wi-Fi permission is granted; set System Hotspot for exact SSID/key.",
    val udp47801Running: Boolean = false,
    val udpPort: Int = NexusNeighborWifiEngine.DISCOVERY_PORT,
    val cellular4gGatewayActive: Boolean = false,
    val gatewayLabel: String = "Checking uplink…",
    val guestIsolationEnabled: Boolean = true,
    val rateLimitPer10s: Int = 12,
    val peers: List<NeighborPeerNode> = emptyList(),
    val storeForwardQueue: List<StoredForwardEnvelope> = emptyList(),
    val takeCount: Int = 0, // RX accepted
    val giveCount: Int = 0, // TX sent
    val storeForwardedCount: Int = 0,
    val droppedRateLimitCount: Int = 0,
    val dNdtPerMin: Float = 0f,
    val lastActivityNote: String = "UDP :47801 ready — maintain don't close, take·give·store."
) {
    /** Real give+relay vs take balance ratio (honest counter ratio, never fabricated). */
    val balanceRatioB: Float
        get() = if (takeCount <= 0) {
            (giveCount + storeForwardedCount).toFloat().coerceAtLeast(0f)
        } else {
            (giveCount + storeForwardedCount).toFloat() / takeCount.toFloat()
        }
}

/**
 * Nexus Free Neighbor Wi-Fi Broadcast engine:
 * - Real Android LocalOnlyHotspot (API 26+) so neighbors can join directly with OS-assigned SSID/key.
 * - Honest platform boundary: Android does NOT allow non-root apps to open an unencrypted AP or
 *   automatically NAT cellular 4G traffic; "Open System Hotspot Settings" lets the user share 4G
 *   via Android's built-in tethering UI when desired.
 * - Real UDP mesh discovery & store-and-forward relay on port 47801.
 * - Guest-isolated client registry + per-client token-bucket rate limiter.
 * - Self-hosted WireGuard & Yggdrasil ONLY config generator (zero paid systems/VPNs).
 */
class NexusNeighborWifiEngine(
    private val context: Context,
    private val localPeerId: String = UUID.randomUUID().toString().take(8),
    private val localLabel: String = DEFAULT_HOTSPOT_SSID
) {
    companion object {
        const val DISCOVERY_PORT = 47801
        const val DEFAULT_HOTSPOT_SSID = "Freewifi"
        const val DEFAULT_HOTSPOT_PASSPHRASE = "Freewifi"
        private const val HOTSPOT_RETRY_COOLDOWN_MS = 30_000L
        private const val MAGIC = "NEXUS_WIFI_47801"
        private const val STORE_FILE = "neighbor_store_forward.json"
        private const val MAX_QUEUE = 64
        private const val MAX_PEERS = 24

        fun encodeBeaconJson(
            peerId: String,
            label: String,
            coarseGeohash: String,
            hasGatewayUplink: Boolean,
            guestIsolated: Boolean,
            swarmOrderR: Float,
            kind: String = "BEACON",
            msgId: String = UUID.randomUUID().toString().take(10),
            body: String = "",
            ttl: Int = 3,
            ssid: String = DEFAULT_HOTSPOT_SSID,
            includeLocation: Boolean = false,
            capabilityTag: String = MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
        ): String = buildString {
            append('{')
            append("\"magic\":\"").append(jsonEscape(MAGIC)).append("\",")
            append("\"ver\":").append(MeshPrivacyGuard.PROTOCOL_VERSION).append(',')
            append("\"kind\":\"").append(jsonEscape(kind)).append("\",")
            append("\"id\":\"").append(jsonEscape(msgId)).append("\",")
            append("\"from\":\"").append(jsonEscape(peerId)).append("\",")
            append("\"label\":\"").append(jsonEscape(label.take(28))).append("\",")
            append("\"ssid\":\"").append(jsonEscape(ssid.take(32))).append("\",")
            append("\"chain\":\"").append(jsonEscape(MeshPrivacyGuard.LINK_CHAIN_WIRE)).append("\",")
            append("\"caps\":\"").append(jsonEscape(capabilityTag.take(96))).append("\",")
            if (includeLocation && coarseGeohash.isNotBlank()) {
                append("\"geo\":\"").append(jsonEscape(coarseGeohash.take(4))).append("\",")
            }
            append("\"gw\":").append(hasGatewayUplink).append(',')
            append("\"iso\":").append(guestIsolated).append(',')
            append("\"r\":").append(swarmOrderR.coerceIn(0f, 1f).toDouble()).append(',')
            if (body.isNotBlank()) {
                append("\"body\":\"").append(jsonEscape(body.take(180))).append("\",")
            }
            append("\"ttl\":").append(ttl.coerceIn(1, 5)).append(',')
            append("\"ts\":").append(System.currentTimeMillis())
            append('}')
        }

        private fun jsonEscape(s: String): String = buildString(s.length) {
            for (c in s) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
                }
            }
        }

        private fun parseFlatJsonObject(raw: String): Map<String, String>? {
            val s = raw.trim()
            if (s.length < 2 || s.first() != '{' || s.last() != '}') return null
            val out = LinkedHashMap<String, String>()
            var i = 1
            val end = s.length - 1
            fun skipWs() {
                while (i < end && s[i].isWhitespace()) i++
            }
            fun readQuoted(): String? {
                if (i >= end || s[i] != '"') return null
                i++
                val sb = StringBuilder()
                while (i < end) {
                    val c = s[i++]
                    if (c == '\\') {
                        if (i >= end) return null
                        when (val esc = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > end) return null
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> sb.append(esc)
                        }
                    } else if (c == '"') {
                        return sb.toString()
                    } else {
                        sb.append(c)
                    }
                }
                return null
            }
            while (true) {
                skipWs()
                if (i >= end) break
                val key = readQuoted() ?: return null
                skipWs()
                if (i >= end || s[i] != ':') return null
                i++
                skipWs()
                if (i >= end) return null
                val value = if (s[i] == '"') {
                    readQuoted() ?: return null
                } else {
                    val start = i
                    while (i < end && s[i] != ',') i++
                    s.substring(start, i).trim()
                }
                out[key] = value
                skipWs()
                if (i < end && s[i] == ',') {
                    i++
                } else if (i < end) {
                    return null
                }
            }
            return out
        }

        data class Decoded47801Packet(
            val kind: String,
            val id: String,
            val fromPeerId: String,
            val label: String,
            val coarseGeohash: String,
            val hasGatewayUplink: Boolean,
            val guestIsolated: Boolean,
            val swarmOrderR: Float,
            val body: String,
            val ttl: Int,
            val timestampMs: Long,
            val ssid: String = ""
        )

        fun decodeBeaconJson(raw: String): Decoded47801Packet? = runCatching {
            val map = parseFlatJsonObject(raw) ?: return null
            if (map["magic"] != MAGIC) return null
            val from = map["from"].orEmpty()
            val id = map["id"].orEmpty()
            if (from.isBlank() || id.isBlank()) return null
            Decoded47801Packet(
                kind = (map["kind"] ?: "BEACON").uppercase(),
                id = id,
                fromPeerId = from,
                label = (map["label"] ?: "Neighbor").take(28),
                coarseGeohash = map["geo"].orEmpty().take(4),
                hasGatewayUplink = map["gw"]?.toBooleanStrictOrNull() ?: false,
                guestIsolated = map["iso"]?.toBooleanStrictOrNull() ?: true,
                swarmOrderR = (map["r"]?.toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f),
                body = map["body"].orEmpty().take(180),
                ttl = (map["ttl"]?.toIntOrNull() ?: 3).coerceIn(0, 5),
                timestampMs = map["ts"]?.toLongOrNull() ?: System.currentTimeMillis(),
                ssid = map["ssid"].orEmpty().take(32)
            )
        }.getOrNull()

        /** Real honest rate of peer-count change (nodes/min) from timestamped observations. */
        fun computeNodeDeltaPerMin(samples: List<Pair<Long, Int>>): Float {
            if (samples.size < 2) return 0f
            val first = samples.first()
            val last = samples.last()
            val dtMin = ((last.first - first.first).coerceAtLeast(1_000L)) / 60_000f
            return (last.second - first.second) / dtMin
        }

        /** Self-hosted WireGuard config template (zero paid VPN endpoints). */
        fun buildSelfHostedWireGuardConfig(
            nodeLabel: String,
            peerId: String,
            meshSubnetOctet: Int = 2
        ): String {
            val octet = meshSubnetOctet.coerceIn(2, 250)
            return """
                # Nexus Self-Hosted WireGuard Mesh Template
                # Node: $nodeLabel ($peerId)
                # Zero paid providers — enter YOUR own self-hosted keys & endpoint.
                [Interface]
                PrivateKey = <GENERATE_LOCAL_WG_PRIVATE_KEY>
                Address = 10.77.0.$octet/24, fd77:nexus::$octet/64
                ListenPort = 51820

                [Peer]
                # Replace with your self-hosted gateway or neighbor's public key
                PublicKey = <REPLACE_WITH_PEER_PUBLIC_KEY>
                AllowedIPs = 10.77.0.0/24, fd77:nexus::/48
                # Optional: point to your own home/4G self-hosted node (never a paid relay)
                Endpoint = <YOUR_HOST_OR_LAN_IP>:51820
                PersistentKeepalive = 25
            """.trimIndent()
        }

        /** Self-hosted Yggdrasil encrypted IPv6 mesh template (zero paid providers). */
        fun buildSelfHostedYggdrasilConfig(nodeLabel: String, peerId: String): String = """
            // Nexus Self-Hosted Yggdrasil Overlay Config Template
            // Node: $nodeLabel ($peerId)
            // Zero paid services — peer directly over LAN multicast or your own self-hosted TCP/TLS node.
            {
              "Peers": [
                // Add ONLY self-hosted or neighbor endpoints, e.g.:
                // "tcp://192.168.43.1:9001"
              ],
              "InterfacePeers": {},
              "Listen": [
                "tcp://0.0.0.0:9001"
              ],
              "MulticastInterfaces": [
                {
                  "Regex": ".*",
                  "Beacon": true,
                  "Listen": true,
                  "Port": 9001,
                  "Priority": 0
                }
              ],
              "NodeInfo": {
                "name": "$nodeLabel",
                "nexus_peer_id": "$peerId",
                "nexus_udp_discovery": $DISCOVERY_PORT,
                "guest_isolated": true
              }
            }
        """.trimIndent()

        fun openSystemTetheringSettings(context: Context): Result<Unit> = runCatching {
            val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private val _state = MutableStateFlow(NeighborWifiState())
    val state: StateFlow<NeighborWifiState> = _state.asStateFlow()

    private val storeFile: File = File(context.filesDir, STORE_FILE)
    private val rateLimiter = ClientRateLimiter(capacity = 12, windowMs = 10_000L)
    private val seenIds = LinkedHashSet<String>()
    private val peerSamples = mutableListOf<Pair<Long, Int>>()

    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile
    private var lastHotspotAttemptMs: Long = 0L
    @Volatile
    private var udpRunning = false
    private var udpSocket: DatagramSocket? = null
    @Volatile
    private var sharedPassphrase: String = ""

    fun updateSharedPassphrase(passphrase: String) {
        sharedPassphrase = passphrase.trim()
    }

    init {
        loadQueue()
        refreshGatewayStatus()
    }

    fun refreshGatewayStatus() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.activeNetwork?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val label = when {
            isCellular && hasInternet -> "Cellular 4G/5G uplink ready"
            isWifi && hasInternet -> "Wi-Fi uplink active"
            isWifi -> "Local Wi-Fi (offline mesh)"
            else -> "Offline (store-and-forward)"
        }
        _state.value = _state.value.copy(
            cellular4gGatewayActive = isCellular && hasInternet,
            gatewayLabel = label
        )
    }

    fun setGuestIsolation(enabled: Boolean) {
        _state.value = _state.value.copy(
            guestIsolationEnabled = enabled,
            lastActivityNote = if (enabled) {
                "Guest isolation ON — neighbor frames stay sandboxed from local files/keys."
            } else {
                "Guest isolation OFF — direct LAN peer trust mode."
            }
        )
    }

    fun hasHotspotPermission(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val nearbyGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
            nearbyGranted || fineGranted
        } else {
            fineGranted
        }
    }

    fun setAlwaysBroadcastHotspot(enabled: Boolean) {
        _state.value = _state.value.copy(alwaysBroadcastHotspot = enabled)
    }

    /**
     * Keeps the local hotspot broadcasting automatically when permissions are already
     * granted, with a cooldown so the watchdog never spams the OS Wi-Fi service.
     */
    fun ensureHotspotBroadcastIfPermitted(force: Boolean = false) {
        val cur = _state.value
        if (!cur.alwaysBroadcastHotspot || cur.hotspotActive || hotspotReservation != null) return
        if (!hasHotspotPermission()) return
        val now = System.currentTimeMillis()
        if (!force && now - lastHotspotAttemptMs < HOTSPOT_RETRY_COOLDOWN_MS) return
        lastHotspotAttemptMs = now
        startLocalHotspot { _, _ -> }
    }

    @SuppressLint("MissingPermission")
    fun startLocalHotspot(onResult: (Boolean, String) -> Unit) {
        if (hotspotReservation != null) {
            onResult(true, "Neighbor hotspot is already active.")
            return
        }
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm == null) {
            onResult(false, "Wi-Fi hardware unavailable on this device.")
            return
        }
        lastHotspotAttemptMs = System.currentTimeMillis()
        // NOTE: Non-system Android apps cannot pass a custom SoftApConfiguration (SSID/password)
        // to startLocalOnlyHotspot — that overload is @SystemApi (NETWORK_SETTINGS / MDM only).
        // We always keep the target profile "Freewifi" / "Freewifi" ready for System Hotspot
        // settings while honestly reporting the real OS-assigned credentials returned in onStarted.
        runCatching {
            wm.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                        hotspotReservation = reservation
                        val cfg = reservation?.softApConfiguration
                        @Suppress("DEPRECATION")
                        val legacyCfg = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) reservation?.wifiConfiguration else null
                        val ssid = when {
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                                cfg?.wifiSsid?.toString().orEmpty().trim('"')
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                                @Suppress("DEPRECATION") cfg?.ssid.orEmpty()
                            else ->
                                legacyCfg?.SSID.orEmpty().trim('"')
                        }
                        val pass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            cfg?.passphrase.orEmpty()
                        } else {
                            legacyCfg?.preSharedKey.orEmpty().trim('"')
                        }
                        val matchesTarget = ssid == DEFAULT_HOTSPOT_SSID && pass == DEFAULT_HOTSPOT_PASSPHRASE
                        _state.value = _state.value.copy(
                            hotspotActive = true,
                            configuredSsid = DEFAULT_HOTSPOT_SSID,
                            configuredPassphrase = DEFAULT_HOTSPOT_PASSPHRASE,
                            usingOsAssignedCredentials = !matchesTarget,
                            hotspotSsid = ssid.ifBlank { "LocalOnlyHotspot" },
                            hotspotPassphrase = pass,
                            hotspotNote = if (matchesTarget) {
                                "Broadcasting $DEFAULT_HOTSPOT_SSID (key: $DEFAULT_HOTSPOT_PASSPHRASE)."
                            } else {
                                "Android assigned random LocalOnlyHotspot credentials. To broadcast exact '$DEFAULT_HOTSPOT_SSID' / '$DEFAULT_HOTSPOT_PASSPHRASE', copy them into System Hotspot Settings."
                            }
                        )
                        onResult(true, "Hotspot live: ${ssid.ifBlank { "ready" }}")
                    }

                    override fun onStopped() {
                        hotspotReservation = null
                        _state.value = _state.value.copy(
                            hotspotActive = false,
                            usingOsAssignedCredentials = false,
                            hotspotNote = if (_state.value.alwaysBroadcastHotspot) {
                                "Hotspot stopped by OS — watchdog will retry auto-broadcast (target: $DEFAULT_HOTSPOT_SSID)."
                            } else {
                                "LocalOnlyHotspot paused."
                            }
                        )
                    }

                    override fun onFailed(reason: Int) {
                        hotspotReservation = null
                        val msg = when (reason) {
                            ERROR_NO_CHANNEL -> "Hotspot failed: Wi-Fi busy / no channel."
                            ERROR_GENERIC -> "Hotspot failed: turn on Wi-Fi/Location and retry."
                            ERROR_INCOMPATIBLE_MODE -> "Hotspot failed: turn off existing tethering first."
                            ERROR_TETHERING_DISALLOWED -> "Hotspot disallowed by device policy."
                            else -> "Hotspot failed (code $reason)."
                        }
                        _state.value = _state.value.copy(hotspotActive = false, hotspotNote = msg)
                        onResult(false, msg)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        }.onFailure { err ->
            val msg = "Permission needed for LocalOnlyHotspot: ${err.message ?: "grant Nearby Wi-Fi"}"
            _state.value = _state.value.copy(hotspotActive = false, hotspotNote = msg)
            onResult(false, msg)
        }
    }

    fun stopLocalHotspot(userInitiated: Boolean = false) {
        runCatching { hotspotReservation?.close() }
        hotspotReservation = null
        val cur = _state.value
        val keepAuto = if (userInitiated) false else cur.alwaysBroadcastHotspot
        _state.value = cur.copy(
            hotspotActive = false,
            alwaysBroadcastHotspot = keepAuto,
            usingOsAssignedCredentials = false,
            hotspotSsid = "",
            hotspotPassphrase = "",
            hotspotNote = if (userInitiated) {
                "LocalOnlyHotspot paused — tap Start Wi-Fi to resume always-broadcast ($DEFAULT_HOTSPOT_SSID)."
            } else {
                "Always-broadcast target: $DEFAULT_HOTSPOT_SSID / $DEFAULT_HOTSPOT_PASSPHRASE."
            }
        )
    }

    @Volatile
    private var signalingListener: ((rawJson: String, senderIp: String) -> Unit)? = null

    fun setSignalingListener(listener: ((rawJson: String, senderIp: String) -> Unit)?) {
        signalingListener = listener
    }

    fun startUdp47801(
        onPacketReceived: (Decoded47801Packet, String) -> Unit = { _, _ -> }
    ) {
        if (udpRunning) return
        udpRunning = true
        refreshGatewayStatus()
        _state.value = _state.value.copy(
            udp47801Running = true,
            lastActivityNote = "UDP :$DISCOVERY_PORT listening (guest isolated, rate-limited)"
        )
        thread(start = true, isDaemon = true, name = "NexusNeighbor47801Rx") {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                udpSocket = sock
                val buf = ByteArray(4096)
                while (udpRunning) {
                    val dp = DatagramPacket(buf, buf.size)
                    sock.receive(dp)
                    val senderIp = dp.address?.hostAddress ?: "LAN"
                    val rawWire = String(dp.data, 0, dp.length, Charsets.UTF_8)
                    val raw = when (val unwrapped = MeshAutoCipherEngine.unwrapInbound(rawWire, sharedPassphrase)) {
                        is MeshAutoCipherEngine.UnwrapResult.Decrypted -> unwrapped.plaintext
                        is MeshAutoCipherEngine.UnwrapResult.OpenMetadata -> unwrapped.plaintext
                        is MeshAutoCipherEngine.UnwrapResult.Rejected -> continue
                    }
                    if (MeshRtcSignalCodec.isRtcSignalJson(raw)) {
                        signalingListener?.invoke(raw, senderIp)
                        continue
                    }
                    val pkt = decodeBeaconJson(raw) ?: continue
                    if (pkt.fromPeerId == localPeerId) continue

                    val decision = rateLimiter.check("${senderIp}|${pkt.fromPeerId}")
                    if (!decision.allowed) {
                        val cur = _state.value
                        val updatedPeers = cur.peers.map { p ->
                            if (p.peerId == pkt.fromPeerId) p.copy(packetsRateLimited = p.packetsRateLimited + 1) else p
                        }
                        _state.value = cur.copy(
                            peers = updatedPeers,
                            droppedRateLimitCount = cur.droppedRateLimitCount + 1,
                            lastActivityNote = "Rate-limited noisy client ${pkt.label} ($senderIp)"
                        )
                        continue
                    }
                    if (!recordSeen(pkt.id)) continue
                    handleAcceptedPacket(pkt, senderIp)
                    onPacketReceived(pkt, senderIp)
                }
            } catch (t: Throwable) {
                if (udpRunning) {
                    _state.value = _state.value.copy(
                        lastActivityNote = "UDP :$DISCOVERY_PORT stopped: ${t.message ?: "socket closed"}"
                    )
                }
            } finally {
                udpRunning = false
                runCatching { udpSocket?.close() }
                udpSocket = null
                _state.value = _state.value.copy(udp47801Running = false)
            }
        }
    }

    fun stopUdp47801() {
        udpRunning = false
        runCatching { udpSocket?.close() }
        udpSocket = null
        _state.value = _state.value.copy(
            udp47801Running = false,
            lastActivityNote = "UDP :$DISCOVERY_PORT standby"
        )
    }

    @Synchronized
    private fun recordSeen(id: String): Boolean {
        if (!seenIds.add(id)) return false
        while (seenIds.size > 200) {
            val first = seenIds.iterator().next()
            seenIds.remove(first)
        }
        return true
    }

    private fun handleAcceptedPacket(pkt: Decoded47801Packet, senderIp: String) {
        val cur = _state.value
        val prev = cur.peers.firstOrNull { it.peerId == pkt.fromPeerId }
        val node = NeighborPeerNode(
            peerId = pkt.fromPeerId,
            label = pkt.label,
            ipAddress = senderIp,
            coarseGeohash = pkt.coarseGeohash,
            hasGatewayUplink = pkt.hasGatewayUplink,
            guestIsolated = cur.guestIsolationEnabled,
            swarmOrderR = pkt.swarmOrderR,
            packetsAccepted = (prev?.packetsAccepted ?: 0) + 1,
            packetsRateLimited = prev?.packetsRateLimited ?: 0,
            lastSeenMs = pkt.timestampMs
        )
        val nextPeers = (listOf(node) + cur.peers.filterNot { it.peerId == pkt.fromPeerId }).take(MAX_PEERS)
        val now = System.currentTimeMillis()
        synchronized(peerSamples) {
            peerSamples += (now to nextPeers.size)
            while (peerSamples.size > 20) peerSamples.removeAt(0)
        }
        val dNdt = synchronized(peerSamples) { computeNodeDeltaPerMin(peerSamples) }
        val nextQueue = if (pkt.kind == "SFW" && pkt.body.isNotBlank()) {
            val env = StoredForwardEnvelope(
                id = pkt.id,
                fromPeerId = pkt.fromPeerId,
                fromLabel = pkt.label,
                body = pkt.body,
                createdAtMs = pkt.timestampMs,
                ttl = (pkt.ttl - 1).coerceAtLeast(0)
            )
            if (cur.storeForwardQueue.any { it.id == env.id }) cur.storeForwardQueue
            else (listOf(env) + cur.storeForwardQueue).take(MAX_QUEUE).also { persistQueue(it) }
        } else cur.storeForwardQueue

        _state.value = cur.copy(
            peers = nextPeers,
            storeForwardQueue = nextQueue,
            takeCount = cur.takeCount + 1,
            dNdtPerMin = dNdt,
            lastActivityNote = if (pkt.kind == "SFW") {
                "Stored offline relay from ${pkt.label}: ${pkt.body.take(36)}"
            } else {
                "RX :$DISCOVERY_PORT beacon from ${pkt.label} ($senderIp)"
            }
        )
    }

    fun broadcastBeacon47801(
        coarseGeohash: String,
        swarmOrderR: Float,
        onComplete: (Boolean) -> Unit = {}
    ) {
        refreshGatewayStatus()
        val cur = _state.value
        val msgId = UUID.randomUUID().toString().take(10)
        val payload = encodeBeaconJson(
            peerId = MeshPrivacyGuard.rotateAnonNodeId(localPeerId),
            label = MeshPrivacyGuard.BROADCAST_NAME,
            coarseGeohash = "",
            hasGatewayUplink = cur.cellular4gGatewayActive,
            guestIsolated = cur.guestIsolationEnabled,
            swarmOrderR = swarmOrderR,
            kind = "BEACON",
            msgId = msgId,
            ssid = cur.configuredSsid,
            includeLocation = false
        )
        sendRawBroadcast(payload) { ok ->
            if (ok) {
                val now = _state.value
                _state.value = now.copy(
                    giveCount = now.giveCount + 1,
                    lastActivityNote = "Broadcast :$DISCOVERY_PORT beacon (guest-isolated)"
                )
            }
            onComplete(ok)
        }
    }

    fun queueAndBroadcastStoreForward(
        body: String,
        coarseGeohash: String,
        swarmOrderR: Float,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val clean = body.trim().take(180)
        if (clean.isEmpty()) return
        val env = StoredForwardEnvelope(
            id = "sfw_${UUID.randomUUID().toString().take(8)}",
            fromPeerId = localPeerId,
            fromLabel = localLabel,
            body = clean
        )
        val cur = _state.value
        val nextQ = (listOf(env) + cur.storeForwardQueue).take(MAX_QUEUE)
        persistQueue(nextQ)
        _state.value = cur.copy(
            storeForwardQueue = nextQ,
            lastActivityNote = "Stored locally (${nextQ.size} queued) — forwarding on :$DISCOVERY_PORT…"
        )
        val payload = encodeBeaconJson(
            peerId = MeshPrivacyGuard.rotateAnonNodeId(localPeerId),
            label = MeshPrivacyGuard.BROADCAST_NAME,
            coarseGeohash = "",
            hasGatewayUplink = cur.cellular4gGatewayActive,
            guestIsolated = cur.guestIsolationEnabled,
            swarmOrderR = swarmOrderR,
            kind = "SFW",
            msgId = env.id,
            body = clean,
            ttl = env.ttl,
            includeLocation = false
        )
        sendRawBroadcast(payload) { ok ->
            if (ok) {
                val now = _state.value
                _state.value = now.copy(
                    giveCount = now.giveCount + 1,
                    storeForwardedCount = now.storeForwardedCount + 1,
                    lastActivityNote = "Sent + stored offline relay (${now.storeForwardQueue.size} in queue)"
                )
            }
            onComplete(ok)
        }
    }

    fun flushStoreForwardQueue(
        coarseGeohash: String,
        swarmOrderR: Float,
        onComplete: (Int) -> Unit = {}
    ) {
        val items = _state.value.storeForwardQueue.take(12)
        if (items.isEmpty()) {
            onComplete(0)
            return
        }
        thread(start = true, isDaemon = true, name = "Nexus47801Flush") {
            var sent = 0
            items.forEach { env ->
                val payload = encodeBeaconJson(
                    peerId = env.fromPeerId,
                    label = env.fromLabel,
                    coarseGeohash = coarseGeohash,
                    hasGatewayUplink = _state.value.cellular4gGatewayActive,
                    guestIsolated = _state.value.guestIsolationEnabled,
                    swarmOrderR = swarmOrderR,
                    kind = "SFW",
                    msgId = env.id,
                    body = env.body,
                    ttl = env.ttl
                )
                val ok = sendRawBroadcastBlocking(payload)
                if (ok) sent++
            }
            val now = _state.value
            _state.value = now.copy(
                giveCount = now.giveCount + sent,
                storeForwardedCount = now.storeForwardedCount + sent,
                lastActivityNote = "Flushed $sent/${items.size} stored envelope(s) on :$DISCOVERY_PORT"
            )
            onComplete(sent)
        }
    }

    fun clearStoreForwardQueue() {
        persistQueue(emptyList())
        _state.value = _state.value.copy(
            storeForwardQueue = emptyList(),
            lastActivityNote = "Cleared offline store-and-forward queue."
        )
    }

    fun exportMeshConfig(type: String): Result<File> = runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val (name, body) = if (type.equals("yggdrasil", ignoreCase = true)) {
            "nexus_yggdrasil.conf" to buildSelfHostedYggdrasilConfig(localLabel, localPeerId)
        } else {
            "nexus_wg0.conf" to buildSelfHostedWireGuardConfig(localLabel, localPeerId)
        }
        val file = File(dir, name)
        AtomicFileStore.writeTextAtomic(file, body, Charsets.UTF_8).getOrThrow()
        file
    }

    fun shareMeshConfig(type: String): Result<Unit> = exportMeshConfig(type).mapCatching { file ->
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            setType("text/plain")
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share self-hosted ${file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun sendRawSignalingBlocking(rawJson: String, targetIp: String = ""): Boolean {
        val wire = when (val wrapped = MeshAutoCipherEngine.wrapOutbound(rawJson, sharedPassphrase)) {
            is MeshAutoCipherEngine.WrapResult.Encrypted -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.OpenMetadata -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                _state.value = _state.value.copy(lastActivityNote = wrapped.reason)
                return false
            }
        }
        return runCatching {
            val bytes = wire.toByteArray(Charsets.UTF_8)
            DatagramSocket().use { sock ->
                if (targetIp.isNotBlank()) {
                    val clean = targetIp.substringBefore('%').trim()
                    val addr = InetAddress.getByName(clean)
                    sock.send(DatagramPacket(bytes, bytes.size, addr, DISCOVERY_PORT))
                } else {
                    sock.broadcast = true
                    val addr = InetAddress.getByName("255.255.255.255")
                    sock.send(DatagramPacket(bytes, bytes.size, addr, DISCOVERY_PORT))
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun sendRawBroadcast(json: String, onComplete: (Boolean) -> Unit) {
        thread(start = true, isDaemon = true, name = "Nexus47801Tx") {
            onComplete(sendRawBroadcastBlocking(json))
        }
    }

    private fun sendRawBroadcastBlocking(json: String): Boolean {
        val wire = when (val wrapped = MeshAutoCipherEngine.wrapOutbound(json, sharedPassphrase)) {
            is MeshAutoCipherEngine.WrapResult.Encrypted -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.OpenMetadata -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                _state.value = _state.value.copy(lastActivityNote = wrapped.reason)
                return false
            }
        }
        return runCatching {
            val bytes = wire.toByteArray(Charsets.UTF_8)
            DatagramSocket().use { sock ->
                sock.broadcast = true
                val addr = InetAddress.getByName("255.255.255.255")
                sock.send(DatagramPacket(bytes, bytes.size, addr, DISCOVERY_PORT))
            }
            true
        }.getOrDefault(false)
    }

    private fun persistQueue(queue: List<StoredForwardEnvelope>) {
        runCatching {
            val arr = JSONArray()
            queue.take(MAX_QUEUE).forEach { e ->
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("from", e.fromPeerId)
                    put("label", e.fromLabel)
                    put("body", e.body)
                    put("ts", e.createdAtMs)
                    put("ttl", e.ttl)
                })
            }
            AtomicFileStore.writeTextAtomic(storeFile, arr.toString(), Charsets.UTF_8)
        }
    }

    private fun loadQueue() {
        runCatching {
            val raw = AtomicFileStore.readTextValidated(storeFile, Charsets.UTF_8) {
                AtomicFileStore.looksLikeCompleteJson(it)
            }.content ?: return
            val arr = JSONArray(raw)
            val loaded = mutableListOf<StoredForwardEnvelope>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                loaded += StoredForwardEnvelope(
                    id = o.optString("id", UUID.randomUUID().toString().take(8)),
                    fromPeerId = o.optString("from", "local"),
                    fromLabel = o.optString("label", "Node"),
                    body = o.optString("body", ""),
                    createdAtMs = o.optLong("ts", 0L),
                    ttl = o.optInt("ttl", 2)
                )
            }
            _state.value = _state.value.copy(storeForwardQueue = loaded.take(MAX_QUEUE))
        }
    }

    fun stopAll() {
        stopUdp47801()
        stopLocalHotspot()
    }
}
