package com.example.engine

/**
 * Ranks available free mesh branches so neighbor Wi-Fi sharing, voice/video calls,
 * and store-and-forward messages prefer the healthiest, lowest-latency local path.
 * Never claims free PSTN/cellular termination without a real SIM or self-hosted PBX/SIP gateway.
 */
data class RankedMeshBranch(
    val id: String,
    val label: String,
    val transport: String,
    val score: Int, // 0..100
    val supportsFreeVoice: Boolean,
    val supportsInternetUplink: Boolean,
    val reason: String
)

object MeshBranchRouter {

    fun rankBranches(
        meshState: OfflineMeshState,
        neighborPeers: List<NeighborPeerNode>,
        udp47801Running: Boolean = false,
        hasLocalCellularGateway: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<RankedMeshBranch> {
        val out = mutableListOf<RankedMeshBranch>()

        // 1. Neighbor Wi-Fi :47801 direct / gateway peers
        neighborPeers.forEach { peer ->
            val ageSec = ((nowMs - peer.lastSeenMs).coerceAtLeast(0L) / 1000L)
            val freshness = (30 - (ageSec / 6)).toInt().coerceIn(0, 30)
            val gatewayBonus = if (peer.hasGatewayUplink) 25 else 0
            val ratePenalty = (peer.packetsRateLimited * 2).coerceAtMost(15)
            val base = 42 + freshness + gatewayBonus - ratePenalty
            val reason = buildString {
                append(":47801")
                if (peer.hasGatewayUplink) append(" · Uplink")
                if (peer.guestIsolated) append(" · Isolated")
                append(" · ${ageSec}s ago")
            }
            out += RankedMeshBranch(
                id = "nw_${peer.peerId}",
                label = peer.label,
                transport = peer.ipAddress.ifBlank { "UDP :47801" },
                score = base.coerceIn(5, 100),
                supportsFreeVoice = true,
                supportsInternetUplink = peer.hasGatewayUplink,
                reason = reason
            )
        }

        // 2. LAN UDP :47470 peers
        meshState.peers.forEach { peer ->
            if (out.any { it.id == "nw_${peer.peerId}" }) return@forEach
            val ageSec = ((nowMs - peer.lastSeenMs).coerceAtLeast(0L) / 1000L)
            val freshness = (28 - (ageSec / 8)).toInt().coerceIn(0, 28)
            val macBonus = if (peer.verifiedMac) 12 else 0
            val base = 36 + freshness + macBonus
            out += RankedMeshBranch(
                id = "lan_${peer.peerId}",
                label = peer.label,
                transport = peer.transport.ifBlank { "LAN :47470" },
                score = base.coerceIn(5, 100),
                supportsFreeVoice = udp47801Running,
                supportsInternetUplink = false,
                reason = "${peer.transport} · ${ageSec}s ago${if (peer.verifiedMac) " · Verified" else ""}"
            )
        }

        // 3. Local device 4G gateway (honest uplink branch if toggled ON)
        if (hasLocalCellularGateway) {
            out += RankedMeshBranch(
                id = "local_4g_gw",
                label = "This Device 4G Gateway",
                transport = "Local Hotspot / Mesh Uplink",
                score = 88,
                supportsFreeVoice = true,
                supportsInternetUplink = true,
                reason = "Shared voluntary uplink (owner controls rate limits)"
            )
        }

        // 4. Fallback store-and-forward offline branch
        if (out.isEmpty()) {
            out += RankedMeshBranch(
                id = "store_forward",
                label = "Offline Store-and-Forward",
                transport = if (udp47801Running) "Listening :47801" else "Local Queue",
                score = if (udp47801Running) 35 else 15,
                supportsFreeVoice = false,
                supportsInternetUplink = false,
                reason = "No active peer branches yet — messages queue until a neighbor connects"
            )
        }

        return out.sortedByDescending { it.score }
    }

    /** Formats a dial string into a safe tel: URI body (digits, +, *, # only). */
    fun sanitizeDialDigits(raw: String): String =
        raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.take(24)
}
