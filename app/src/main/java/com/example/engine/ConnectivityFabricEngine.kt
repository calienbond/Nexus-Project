package com.example.engine

/**
 * Pure-Kotlin unified multi-path connectivity fabric snapshot & optimizer.
 *
 * Strictly honest: every score, count, and route reflects REAL runtime state
 * across Nexus's independent mesh layers — zero faked servers, zero paid APIs,
 * and zero dependence on the optional Freeinternet dongle.
 */
enum class FabricPathStatus(val label: String) {
    ACTIVE("Active"),
    LOCAL_ONLY("Local Only"),
    STANDBY("Standby"),
    DORMANT("Dormant"),
    MUTED("Muted")
}

data class FabricPathSummary(
    val id: String,
    val label: String,
    val status: FabricPathStatus,
    val detail: String,
    val isOptional: Boolean = false
)

data class ConnectivityFabricInput(
    val lan47470Running: Boolean = false,
    val lanPeerCount: Int = 0,
    val udp47801Running: Boolean = false,
    val neighborPeerCount: Int = 0,
    val dongleJoined: Boolean = false,
    val dongleHasRealUplink: Boolean = false,
    val donglePeerCount: Int = 0,
    val dongleQueuedCount: Int = 0,
    val neighborQueuedCount: Int = 0,
    val acousticListening: Boolean = false,
    val gibberPhase: GibberLinkSessionPhase = GibberLinkSessionPhase.OFF,
    val micMuted: Boolean = false,
    val federationNodeCount: Int = 0,
    val federationReachableCount: Int = 0,
    val watchdogEnabled: Boolean = true,
    val fallenNodeCount: Int = 0,
    val powerMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED,
    // Expanded unified 13-fabric independent signals (zero passwords, zero single-node reliance)
    val portal47880Running: Boolean = false,
    val daughterTunnelLinked: Boolean = false,
    val shellSyncReady: Boolean = false,
    val homePowerHostActive: Boolean = false,
    val pairedBtCount: Int = 0,
    val computeShareEnabled: Boolean = false,
    val inferenceCacheEntries: Int = 0,
    val pirateRadioActive: Boolean = false,
    val airGapped: Boolean = false
)

data class ConnectivityFabricSnapshot(
    val resilienceScore: Int, // 0..100
    val activePathCount: Int,
    val totalPathCount: Int = 13,
    val bestRouteLabel: String,
    val totalQueuedRelays: Int,
    val linkChainLabel: String = MeshPrivacyGuard.ANONYMOUS_LINK_CHAIN.joinToString(" → "),
    val paths: List<FabricPathSummary>,
    val note: String
)

data class MaximizeConnectionsPlan(
    val startLan47470: Boolean,
    val startUdp47801: Boolean,
    val scanDongleIfJoined: Boolean,
    val enableGibberLinkAudio: Boolean,
    val pingAllOpenAiNodes: Boolean,
    val flushQueues: Boolean,
    val runWatchdogReconnect: Boolean,
    val sendCapabilityPulse: Boolean
)

object ConnectivityFabricEngine {

    fun evaluate(input: ConnectivityFabricInput): ConnectivityFabricSnapshot {
        val gapped = input.airGapped
        val lanStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.lan47470Running -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val wifiStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.udp47801Running -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val dongleStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.dongleJoined && input.dongleHasRealUplink -> FabricPathStatus.ACTIVE
            input.dongleJoined -> FabricPathStatus.LOCAL_ONLY
            else -> FabricPathStatus.DORMANT
        }
        val acousticStatus = when {
            gapped || input.micMuted -> FabricPathStatus.MUTED
            input.gibberPhase == GibberLinkSessionPhase.GIBBERLINK_MODE -> FabricPathStatus.ACTIVE
            input.acousticListening -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val totalQueued = input.dongleQueuedCount + input.neighborQueuedCount
        val queueStatus = if (totalQueued > 0) FabricPathStatus.LOCAL_ONLY else FabricPathStatus.STANDBY
        val aiStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.federationReachableCount > 0 -> FabricPathStatus.ACTIVE
            input.federationNodeCount > 0 -> FabricPathStatus.STANDBY
            else -> FabricPathStatus.DORMANT
        }
        val portalStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.portal47880Running -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val daughterStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.daughterTunnelLinked -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val shellStatus = if (input.shellSyncReady) FabricPathStatus.LOCAL_ONLY else FabricPathStatus.STANDBY
        val homePowerStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.homePowerHostActive || input.pairedBtCount > 0 -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val computeStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.computeShareEnabled -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }
        val cacheStatus = if (input.inferenceCacheEntries > 0) FabricPathStatus.LOCAL_ONLY else FabricPathStatus.STANDBY
        val pirateRadioStatus = when {
            gapped -> FabricPathStatus.MUTED
            input.pirateRadioActive -> FabricPathStatus.ACTIVE
            else -> FabricPathStatus.STANDBY
        }

        val paths = listOf(
            FabricPathSummary(
                id = "lan_47470",
                label = "LAN UDP :47470",
                status = lanStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.lan47470Running -> "${input.lanPeerCount} peer(s)"
                    else -> "Ready"
                }
            ),
            FabricPathSummary(
                id = "wifi_47801",
                label = "Freewifi :47801",
                status = wifiStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.udp47801Running -> "${input.neighborPeerCount} peer(s)"
                    else -> "Ready"
                }
            ),
            FabricPathSummary(
                id = "dongle_lan",
                label = "Dongle LAN",
                status = dongleStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.dongleJoined && input.dongleHasRealUplink -> "${input.donglePeerCount} peer(s) · uplink"
                    input.dongleJoined -> "${input.donglePeerCount} peer(s) · no SIM/WAN"
                    else -> "Absent (optional)"
                },
                isOptional = true
            ),
            FabricPathSummary(
                id = "acoustic_gl",
                label = "Air-Link / Gibber",
                status = acousticStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.micMuted -> "Mic hard-muted"
                    input.gibberPhase != GibberLinkSessionPhase.OFF -> input.gibberPhase.label
                    input.acousticListening -> "BFSK RX on"
                    else -> "Standby"
                }
            ),
            FabricPathSummary(
                id = "store_forward",
                label = "Store-Forward",
                status = queueStatus,
                detail = if (totalQueued > 0) "$totalQueued queued" else "Local clear"
            ),
            FabricPathSummary(
                id = "open_ai_fed",
                label = "Open AI Nodes",
                status = aiStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.federationNodeCount > 0 -> "${input.federationReachableCount}/${input.federationNodeCount} up"
                    else -> "None added"
                },
                isOptional = true
            ),
            FabricPathSummary(
                id = "portal_47880",
                label = "Portal :47880",
                status = portalStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.portal47880Running -> "Guidestones & UI live"
                    else -> "Standby"
                },
                isOptional = true
            ),
            FabricPathSummary(
                id = "daughter_tunnel",
                label = "Daughter PC Tunnel",
                status = daughterStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.daughterTunnelLinked -> "Dual-consent linked"
                    else -> "Standby"
                },
                isOptional = true
            ),
            FabricPathSummary(
                id = "shell_sync",
                label = "Snail Shell Sync",
                status = shellStatus,
                detail = if (input.shellSyncReady) "Local deltas ready" else "Standby"
            ),
            FabricPathSummary(
                id = "home_power_bt",
                label = "Home Power / BT",
                status = homePowerStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.homePowerHostActive -> "Charger host · ${input.pairedBtCount} BT"
                    input.pairedBtCount > 0 -> "${input.pairedBtCount} paired BT"
                    else -> "Battery / idle"
                },
                isOptional = true
            ),
            FabricPathSummary(
                id = "compute_share",
                label = "FBCMP1 Compute",
                status = computeStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.computeShareEnabled -> "Sharing opt-in"
                    else -> "Off (local only)"
                },
                isOptional = true
            ),
            FabricPathSummary(
                id = "inference_cache",
                label = "Inference Cache",
                status = cacheStatus,
                detail = if (input.inferenceCacheEntries > 0) "${input.inferenceCacheEntries} cached" else "Empty"
            ),
            FabricPathSummary(
                id = "pirate_radio",
                label = "Pirate Radio",
                status = pirateRadioStatus,
                detail = when {
                    gapped -> "Air-gapped"
                    input.pirateRadioActive -> "FBRADIO| open relay"
                    else -> "Standby"
                },
                isOptional = true
            )
        )

        val finalScore = if (gapped) {
            // In Air-Gap mode local standalone integrity stays healthy without scoring dead sockets as failures.
            val localScore = 50 +
                (if (input.shellSyncReady) 20 else 0) +
                (if (input.inferenceCacheEntries > 0) 15 else 0) +
                (if (totalQueued >= 0) 15 else 0)
            localScore.coerceIn(0, 100)
        } else {
            var score = 0
            if (input.lan47470Running) score += 16
            if (input.udp47801Running) score += 14
            if (input.dongleJoined) score += 8
            if (input.acousticListening && !input.micMuted) score += 10
            if (input.watchdogEnabled) score += 10
            if (input.federationReachableCount > 0) score += 6
            if (input.portal47880Running) score += 8
            if (input.daughterTunnelLinked) score += 8
            if (input.shellSyncReady) score += 6
            if (input.homePowerHostActive) score += 4
            if (input.computeShareEnabled) score += 4
            if (input.inferenceCacheEntries > 0) score += 3
            if (input.pirateRadioActive) score += 3
            if (input.fallenNodeCount > 0) score -= (input.fallenNodeCount * 4).coerceAtMost(12)
            score.coerceIn(0, 100)
        }

        val activeCount = paths.count {
            it.status == FabricPathStatus.ACTIVE ||
                (it.status == FabricPathStatus.LOCAL_ONLY && (it.id == "dongle_lan" || it.id == "shell_sync" || it.id == "inference_cache"))
        }

        val bestRoute = when {
            gapped -> "Air-Gapped (Local Only)"
            input.daughterTunnelLinked -> "Daughter PC Tunnel"
            input.dongleJoined && input.donglePeerCount > 0 -> "Dongle LAN (:47470)"
            input.lan47470Running && input.lanPeerCount > 0 -> "LAN UDP (:47470)"
            input.udp47801Running && input.neighborPeerCount > 0 -> "Freewifi (:47801)"
            input.pirateRadioActive -> "Pirate Radio (FBRADIO|)"
            input.gibberPhase == GibberLinkSessionPhase.GIBBERLINK_MODE && !input.micMuted -> "GibberLink BFSK"
            input.portal47880Running -> "Browser Portal (:47880)"
            input.lan47470Running -> "LAN UDP (:47470)"
            input.udp47801Running -> "Freewifi (:47801)"
            input.acousticListening && !input.micMuted -> "Acoustic BFSK"
            else -> "Store-Forward Queue"
        }

        val note = when {
            gapped -> "Air-Gap active — all sockets, radios, and pulses muted. Local GGUFs & chat stay open."
            finalScore >= 85 -> "Multi-path resilience maximized across all 13 independent fabrics."
            finalScore >= 55 -> "Strong passwordless mesh — tap Maximize to arm remaining paths."
            finalScore >= 25 -> "Partial connectivity — store-forward & local shell bridge any gaps."
            else -> "Standalone ready — zero single-node reliance. Tap Maximize to add live paths."
        }

        return ConnectivityFabricSnapshot(
            resilienceScore = finalScore,
            activePathCount = activeCount,
            totalPathCount = paths.size,
            bestRouteLabel = bestRoute,
            totalQueuedRelays = totalQueued,
            paths = paths,
            note = note
        )
    }

    /** Produces a safe, zero-cost plan to bring every idle local path online immediately. */
    fun buildMaximizePlan(input: ConnectivityFabricInput): MaximizeConnectionsPlan {
        if (input.airGapped) {
            return MaximizeConnectionsPlan(
                startLan47470 = false,
                startUdp47801 = false,
                scanDongleIfJoined = false,
                enableGibberLinkAudio = false,
                pingAllOpenAiNodes = false,
                flushQueues = false,
                runWatchdogReconnect = false,
                sendCapabilityPulse = false
            )
        }
        return MaximizeConnectionsPlan(
            startLan47470 = !input.lan47470Running,
            startUdp47801 = !input.udp47801Running,
            scanDongleIfJoined = input.dongleJoined,
            enableGibberLinkAudio = !input.micMuted && !input.acousticListening && input.powerMode != PowerPrivacyMode.BATTERY_PRIVACY,
            pingAllOpenAiNodes = input.federationNodeCount > 0,
            flushQueues = (input.dongleQueuedCount + input.neighborQueuedCount) > 0,
            runWatchdogReconnect = true,
            sendCapabilityPulse = true
        )
    }
}
