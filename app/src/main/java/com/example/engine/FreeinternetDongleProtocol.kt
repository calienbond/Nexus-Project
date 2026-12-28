package com.example.engine

import java.io.File
import java.io.FileOutputStream

/**
 * Ground-truth constants and pure-Kotlin helpers for the optional Freeinternet
 * LTE/MiFi dongle LAN path. Zero Android or org.json dependencies so detection,
 * subnet/DHCP math, handshake codec, and store-forward queue are 100% JVM-testable.
 *
 * This transport is strictly OPTIONAL — the app never assumes internet/WAN on it,
 * never depends on it as a hub, and stays dormant without error when absent.
 */
object DongleLanSpec {
    const val SSID = "Freeinternet"
    const val SUBNET_PREFIX = "192.168.1."
    const val SUBNET_CIDR = "192.168.1.0/24"
    const val GATEWAY_IP = "192.168.1.100"
    const val SUBNET_BROADCAST_IP = "192.168.1.255"
    const val DHCP_START_OCTET = 200
    const val DHCP_END_OCTET = 254
    const val PORT = OfflineMeshState.DEFAULT_PORT // 47470
    const val MAX_CLIENTS = 32
    const val BROADCAST_NETWORK_NAME = "Freewifi"
    const val SECURITY_MODE = "WPA2(AES)-PSK"
    const val SUBNET_MASK = "255.255.255.0"
    const val REGION_CODE = "UNITED STATES"
    const val CHANNEL_MODE = "Auto"
    const val LINK_CHAIN_LABEL = "PAGER -> 1G -> 2G -> 3G -> 4G -> 5G -> Wi-Fi mesh"
    const val WIFI_RADIO_SUMMARY = "2.4 GHz · 802.11b/g/n/ax · 20/40 MHz · WPA2(AES)-PSK · Broadcast ON · US · Auto ch · max 32"
    const val PORT_FORWARD_SUMMARY = "TCP+UDP 47470 -> 192.168.1.100:47470"
    const val PORT_MAP_RULE = "47470 -> 192.168.1.100:47470 (TCP+UDP · NEXUS)"
    const val IPV4_FILTER_RULE = "IPv4 192.168.1.100 -> 192.168.1.100 ALL Accept NEXUS"
    const val LTE_BANDS = "2,4,5,7,12,13,17,25,26,66"
    const val WCDMA_BANDS = "2,4,5"
    const val DHCP_LEASE_HOURS = 65535
    const val HANDSHAKE_PREFIX = "NEXUS_HELLO"
    const val HANDSHAKE_ACK_PREFIX = "NEXUS_ACK"
    const val MAX_CONCURRENT_PROBES = 6
    const val MIN_SCAN_BACKOFF_MS = 15_000L
    const val MAX_SCAN_BACKOFF_MS = 120_000L
    const val DEFAULT_SFW_TTL_MS = 24L * 60L * 60L * 1000L // 24 hours
    const val MAX_SFW_QUEUE = 64
    const val QUEUE_FILE_NAME = "dongle_mesh_sfw_queue.txt"
    const val PEERS_FILE_NAME = "dongle_known_peers.txt"
    const val TRANSPORT_LABEL = "Dongle LAN :47470"
}

enum class DonglePresenceState(val label: String) {
    DORMANT("Dormant"),
    JOINED_LOCAL_ONLY("Dongle LAN (local)"),
    LOST_RECOVERING("Absent · rerouted")
}

enum class DongleUplinkClassification(val label: String) {
    NONE("No internet uplink"),
    LIMITED_NO_SIM("Limited Service / No SIM (local only)"),
    REAL_UPLINK("Real internet uplink (separate path)")
}

data class DongleKnownPeer(
    val peerId: String,
    val label: String,
    val ipAddress: String,
    val transportTag: String = DongleLanSpec.TRANSPORT_LABEL,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val lastRttMs: Long = 0L
)

data class DongleQueuedMessage(
    val id: String,
    val kind: String, // "MESH" or "HEARD"
    val payload: String,
    val nodeId: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val attempts: Int = 0
)

data class DongleDetectionResult(
    val isJoined: Boolean,
    val detectedBySsid: Boolean,
    val detectedByGatewayOrSubnet: Boolean,
    val matchedLocalIp: String,
    val matchedGatewayIp: String,
    val uplinkClassification: DongleUplinkClassification
)

data class FreeinternetDongleState(
    val presence: DonglePresenceState = DonglePresenceState.DORMANT,
    val isJoined: Boolean = false,
    val detectedBySsid: Boolean = false,
    val detectedByGatewayOrSubnet: Boolean = false,
    val reportedSsid: String = "",
    val gatewayIp: String = "",
    val deviceLanIp: String = "",
    val inDhcpPool: Boolean = false,
    val hasValidatedInternetOnWifi: Boolean = false,
    val hasSeparateRealUplink: Boolean = false,
    val uplinkClassification: DongleUplinkClassification = DongleUplinkClassification.NONE,
    val peerCount: Int = 0,
    val knownPeers: List<DongleKnownPeer> = emptyList(),
    val lastDiscoveryMs: Long = 0L,
    val lastScanCompletedMs: Long = 0L,
    val scanInProgress: Boolean = false,
    val nextScanBackoffMs: Long = DongleLanSpec.MIN_SCAN_BACKOFF_MS,
    val queuedMessageCount: Int = 0,
    val queuedMessages: List<DongleQueuedMessage> = emptyList(),
    val deliveredFromQueueCount: Int = 0,
    val droppedExpiredCount: Int = 0,
    val lastTransitionNote: String = "Optional path dormant — existing mesh paths active."
) {
    /** Honest status string that never mislabels Limited Service as online internet. */
    val pathRoleLabel: String
        get() = when {
            isJoined && !hasValidatedInternetOnWifi -> "Dongle LAN (local only, optional)"
            isJoined && hasValidatedInternetOnWifi -> "Dongle LAN (optional)"
            presence == DonglePresenceState.LOST_RECOVERING -> "Dongle absent (rerouted to other paths)"
            else -> "Optional path dormant"
        }
}

object DongleDetectionHelper {
    fun isIpv4InDongleSubnet(ip: String?): Boolean {
        val clean = ip?.trim().orEmpty()
        if (!clean.startsWith(DongleLanSpec.SUBNET_PREFIX)) return false
        val octetStr = clean.removePrefix(DongleLanSpec.SUBNET_PREFIX)
        val octet = octetStr.toIntOrNull() ?: return false
        return octet in 1..254
    }

    fun isIpv4InDongleDhcpPool(ip: String?): Boolean {
        val clean = ip?.trim().orEmpty()
        if (!clean.startsWith(DongleLanSpec.SUBNET_PREFIX)) return false
        val octet = clean.removePrefix(DongleLanSpec.SUBNET_PREFIX).toIntOrNull() ?: return false
        return octet in DongleLanSpec.DHCP_START_OCTET..DongleLanSpec.DHCP_END_OCTET
    }

    fun isGatewayMatch(gatewayIp: String?): Boolean =
        gatewayIp?.trim() == DongleLanSpec.GATEWAY_IP

    fun normalizeSsid(rawSsid: String?): String {
        val trimmed = rawSsid?.trim()?.trim('"').orEmpty()
        if (trimmed.equals("<unknown ssid>", ignoreCase = true)) return ""
        return trimmed
    }

    fun isSsidMatch(rawSsid: String?): Boolean =
        normalizeSsid(rawSsid).equals(DongleLanSpec.SSID, ignoreCase = true)

    /**
     * Classifies whether this device is joined to the optional Freeinternet dongle LAN.
     * Falls back seamlessly to gateway (.100) and DHCP-range (.200-.254) detection when
     * Android withholds the SSID due to permission or privacy restrictions.
     */
    fun evaluateDetection(
        rawSsid: String?,
        gatewayIp: String?,
        localIpv4s: List<String>,
        wifiValidatedInternet: Boolean,
        hasSeparateRealUplink: Boolean
    ): DongleDetectionResult {
        val ssidMatch = isSsidMatch(rawSsid)
        val gwMatch = isGatewayMatch(gatewayIp)
        val subnetIp = localIpv4s.firstOrNull { isIpv4InDongleSubnet(it) }.orEmpty()
        val inDhcp = isIpv4InDongleDhcpPool(subnetIp)
        val subnetOrGwMatch = (gwMatch && subnetIp.isNotBlank()) || inDhcp
        val joined = ssidMatch || subnetOrGwMatch

        val uplink = when {
            hasSeparateRealUplink -> DongleUplinkClassification.REAL_UPLINK
            joined && !wifiValidatedInternet -> DongleUplinkClassification.LIMITED_NO_SIM
            joined && wifiValidatedInternet -> DongleUplinkClassification.REAL_UPLINK
            else -> DongleUplinkClassification.NONE
        }

        return DongleDetectionResult(
            isJoined = joined,
            detectedBySsid = ssidMatch,
            detectedByGatewayOrSubnet = subnetOrGwMatch,
            matchedLocalIp = subnetIp,
            matchedGatewayIp = if (gwMatch) DongleLanSpec.GATEWAY_IP else gatewayIp?.trim().orEmpty(),
            uplinkClassification = uplink
        )
    }

    /**
     * Builds probe targets in priority order: .100 forward first, then previously seen
     * dongle peers inside 192.168.1.0/24, then the full DHCP pool .200-.254 (excluding self).
     */
    fun buildProbeTargets(localIp: String?, knownPeerIps: Collection<String> = emptyList()): List<String> {
        val self = localIp?.trim().orEmpty()
        val ordered = LinkedHashSet<String>()
        if (DongleLanSpec.GATEWAY_IP != self) {
            ordered.add(DongleLanSpec.GATEWAY_IP)
        }
        knownPeerIps.forEach { ip ->
            val clean = ip.trim()
            if (isIpv4InDongleSubnet(clean) && clean != self) {
                ordered.add(clean)
            }
        }
        for (octet in DongleLanSpec.DHCP_START_OCTET..DongleLanSpec.DHCP_END_OCTET) {
            val candidate = "${DongleLanSpec.SUBNET_PREFIX}$octet"
            if (candidate != self) ordered.add(candidate)
        }
        return ordered.toList()
    }

    /** Polite scan backoff respecting Battery & Privacy Mode cadence. */
    fun computeScanBackoffMs(
        foundPeers: Int,
        consecutiveEmptyScans: Int,
        powerMode: PowerPrivacyMode
    ): Long {
        val (baseMs, capMs) = when (powerMode) {
            PowerPrivacyMode.PERFORMANCE -> 15_000L to 60_000L
            PowerPrivacyMode.BALANCED -> 20_000L to 120_000L
            PowerPrivacyMode.BATTERY_PRIVACY -> 90_000L to 180_000L
        }
        if (foundPeers > 0) return baseMs
        val shift = consecutiveEmptyScans.coerceIn(0, 3)
        return (baseMs * (1L shl shift)).coerceAtMost(capMs)
    }
}

data class DongleHandshakeFrame(
    val isAck: Boolean,
    val nodeId: String,
    val label: String,
    val capabilityTag: String = ""
)

object DongleHandshakeProtocol {
    fun formatHello(
        nodeId: String,
        label: String = DongleLanSpec.BROADCAST_NETWORK_NAME,
        capabilityTag: String = MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
    ): String = formatFrame(DongleLanSpec.HANDSHAKE_PREFIX, nodeId, label, capabilityTag)

    fun formatAck(
        nodeId: String,
        label: String = DongleLanSpec.BROADCAST_NETWORK_NAME,
        capabilityTag: String = MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
    ): String = formatFrame(DongleLanSpec.HANDSHAKE_ACK_PREFIX, nodeId, label, capabilityTag)

    private fun formatFrame(prefix: String, nodeId: String, label: String, capabilityTag: String): String {
        val cleanId = sanitize(nodeId, 40).ifBlank { "node" }
        val cleanLabel = sanitize(label, 32).ifBlank { DongleLanSpec.BROADCAST_NETWORK_NAME }
        val cleanCap = sanitize(capabilityTag, 96)
        return if (cleanCap.isNotBlank()) {
            "$prefix|$cleanId|$cleanLabel|$cleanCap"
        } else {
            "$prefix|$cleanId|$cleanLabel"
        }
    }

    private fun sanitize(raw: String, maxLen: Int): String = raw
        .trim()
        .replace("|", "_")
        .replace("\r", "")
        .replace("\n", "")
        .take(maxLen)

    fun parseHandshake(raw: String): DongleHandshakeFrame? {
        val clean = raw.trim()
        val isAck = when {
            clean.startsWith("${DongleLanSpec.HANDSHAKE_ACK_PREFIX}|") -> true
            clean.startsWith("${DongleLanSpec.HANDSHAKE_PREFIX}|") -> false
            else -> return null
        }
        val prefix = if (isAck) "${DongleLanSpec.HANDSHAKE_ACK_PREFIX}|" else "${DongleLanSpec.HANDSHAKE_PREFIX}|"
        val rest = clean.removePrefix(prefix)
        val parts = rest.split('|', limit = 3)
        if (parts.size < 2) return null
        val nodeId = parts[0].trim()
        val label = parts[1].trim().ifBlank { DongleLanSpec.BROADCAST_NETWORK_NAME }
        val cap = parts.getOrNull(2)?.trim().orEmpty()
        if (nodeId.isBlank()) return null
        return DongleHandshakeFrame(isAck = isAck, nodeId = nodeId, label = label, capabilityTag = cap)
    }

    fun isLegacyHeardFrame(raw: String): Boolean =
        NexusMicProtocol.parseHeardPacket(raw) != null
}

/**
 * Pure-Kotlin persistent store-and-forward queue with TTL expiry & deduplication.
 * Survives app restarts so mesh messages queued while all paths are down flush
 * safely when the dongle LAN, another local mesh path, or a real uplink returns.
 */
object MeshStoreForwardQueue {
    fun pruneExpired(
        items: List<DongleQueuedMessage>,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<DongleQueuedMessage>, Int> {
        val valid = items.filter { it.expiresAtMs > nowMs }
        return valid to (items.size - valid.size)
    }

    fun enqueue(
        existing: List<DongleQueuedMessage>,
        message: DongleQueuedMessage,
        nowMs: Long = System.currentTimeMillis(),
        maxItems: Int = DongleLanSpec.MAX_SFW_QUEUE
    ): Pair<List<DongleQueuedMessage>, Boolean> {
        val (valid, _) = pruneExpired(existing, nowMs)
        if (message.payload.isBlank() || message.expiresAtMs <= nowMs) return valid to false
        val duplicate = valid.any {
            it.id == message.id || (it.kind == message.kind && it.payload == message.payload)
        }
        if (duplicate) return valid to false
        val next = (valid + message).takeLast(maxItems)
        return next to true
    }

    fun saveToFile(file: File, items: List<DongleQueuedMessage>) {
        file.parentFile?.mkdirs()
        val content = items.joinToString("\n") { m ->
            listOf(
                escape(m.id),
                escape(m.kind),
                escape(m.nodeId),
                m.createdAtMs.toString(),
                m.expiresAtMs.toString(),
                m.attempts.toString(),
                escape(m.payload)
            ).joinToString("|")
        }
        AtomicFileStore.writeTextAtomic(file, content, Charsets.UTF_8).getOrThrow()
    }

    fun loadFromFile(
        file: File,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<DongleQueuedMessage>, Int> {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8)
            ?: return emptyList<DongleQueuedMessage>() to 0
        val parsed = runCatching {
            raw.lines().mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val parts = line.split('|', limit = 7)
                if (parts.size < 7) return@mapNotNull null
                val created = parts[3].toLongOrNull() ?: return@mapNotNull null
                val expires = parts[4].toLongOrNull() ?: return@mapNotNull null
                val attempts = parts[5].toIntOrNull() ?: 0
                DongleQueuedMessage(
                    id = unescape(parts[0]),
                    kind = unescape(parts[1]),
                    nodeId = unescape(parts[2]),
                    createdAtMs = created,
                    expiresAtMs = expires,
                    attempts = attempts,
                    payload = unescape(parts[6])
                )
            }
        }.getOrDefault(emptyList())
        return pruneExpired(parsed, nowMs)
    }

    fun saveKnownPeers(file: File, peers: List<DongleKnownPeer>) {
        file.parentFile?.mkdirs()
        val content = peers.take(DongleLanSpec.MAX_CLIENTS).joinToString("\n") { p ->
            listOf(
                escape(p.peerId),
                escape(p.label),
                escape(p.ipAddress),
                escape(p.transportTag),
                p.lastSeenMs.toString(),
                p.lastRttMs.toString()
            ).joinToString("|")
        }
        AtomicFileStore.writeTextAtomic(file, content, Charsets.UTF_8).getOrThrow()
    }

    fun loadKnownPeers(file: File): List<DongleKnownPeer> {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return emptyList()
        return runCatching {
            raw.lines().mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val parts = line.split('|', limit = 6)
                if (parts.size < 6) return@mapNotNull null
                DongleKnownPeer(
                    peerId = unescape(parts[0]),
                    label = unescape(parts[1]),
                    ipAddress = unescape(parts[2]),
                    transportTag = unescape(parts[3]),
                    lastSeenMs = parts[4].toLongOrNull() ?: 0L,
                    lastRttMs = parts[5].toLongOrNull() ?: 0L
                )
            }.filter { it.peerId.isNotBlank() && DongleDetectionHelper.isIpv4InDongleSubnet(it.ipAddress) }
        }.getOrDefault(emptyList())
    }

    private fun escape(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("|", "\\p")
        .replace("\r", " ")
        .replace("\n", "\\n")

    private fun unescape(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    else -> sb.append(raw[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }
}
