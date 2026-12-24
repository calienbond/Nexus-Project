package com.example.engine

import android.content.Context
import com.example.data.model.EngramEntity
import com.example.data.model.GgufModelEntity

/**
 * Packages a bounded, truthful snapshot of the entire local Nexus ecosystem —
 * network state, watchdog health, Overseer baseline, pinned memories, equations,
 * and exact self-coding pathways from `assets/self_source/manifest.txt` — so every
 * GGUF slot (Main, Coder, Reasoning, Custom/Thinker) can reason over and edit
 * local apps & configs safely.
 */
object EcosystemContextPackager {

    fun loadSelfSourcePaths(context: Context, maxPaths: Int = 28): List<String> = runCatching {
        context.assets.open("self_source/manifest.txt").bufferedReader().useLines { seq ->
            seq.map { it.trim() }
                .filter { it.isNotBlank() && (it.endsWith(".kt") || it.endsWith(".md") || it.endsWith(".kts")) }
                .take(maxPaths)
                .toList()
        }
    }.getOrDefault(emptyList())

    fun buildContextBrief(
        meshState: OfflineMeshState,
        neighborWifiState: NeighborWifiState,
        watchdogState: MeshWatchdogState,
        overseerState: UpgradeOverseerState,
        rtcState: MeshRtcCallState,
        models: List<GgufModelEntity>,
        engrams: List<EngramEntity>,
        customEquations: CustomTuningEquations,
        ramTelemetry: RamTelemetry,
        thermalProfile: ThermalThrottleProfile,
        selfSourcePaths: List<String> = emptyList(),
        includeNetworkState: Boolean = true
    ): String = buildString {
        appendLine("=== NEXUS FULL ECOSYSTEM CONTEXT & CODING PATHWAYS ===")
        appendLine("DEVICE: freeRAM=${ramTelemetry.availableMb}/${ramTelemetry.totalMb} MB | thermal=${thermalProfile.level.label} | battery=${thermalProfile.batteryPercent}%")
        appendLine("MODELS (${models.size}): " + models.joinToString(", ") { "${it.role}:${it.displayName}" }.ifBlank { "none loaded" })
        appendLine("BASELINE: ${overseerState.baseline.versionLabel} | staged=${overseerState.stagedCandidate?.bundle?.versionLabel ?: "none"} | last=${overseerState.lastVerdictNote}")
        appendLine("EQUATIONS: temp=${customEquations.temperatureExpr} | maxTokens=${customEquations.maxTokensExpr} | repeat=${customEquations.repeatPenaltyExpr}")

        if (includeNetworkState) {
            appendLine(
                "NETWORK: :47470=${if (meshState.isLanMeshRunning) "ON" else "OFF"}(${meshState.peers.size}p) | " +
                    ":47801=${if (neighborWifiState.udp47801Running) "ON" else "OFF"}(${neighborWifiState.peers.size}p, queue=${neighborWifiState.storeForwardQueue.size}, gw4G=${neighborWifiState.cellular4gGatewayActive}) | " +
                    "WebRTC=${rtcState.phase.name} (${rtcState.negotiation.speculationGrade.badge})"
            )
            appendLine(
                "WATCHDOG: enabled=${watchdogState.enabled} | health=${watchdogState.health.label} | " +
                    "recoveries=${watchdogState.totalRecoveries} | autoApplyUpdates=${watchdogState.autoApplyApprovedConfigUpdates}"
            )
        }

        val topMemories = engrams.sortedWith(compareByDescending<EngramEntity> { it.isPinned }.thenByDescending { it.salience }).take(10)
        if (topMemories.isNotEmpty()) {
            appendLine("ACTIVE ENGRAMS (${engrams.size} total, top ${topMemories.size}):")
            topMemories.forEach { e ->
                appendLine("- ${if (e.isPinned) "[PIN] " else ""}${e.title}: ${e.summary.take(100)}")
            }
        }

        appendLine("CODING & SELF-UPDATE PATHWAYS:")
        appendLine("- Local apps & self-source patches: App Forge -> fenced ```kotlin:app/src/... or ```html:index.html -> PatchRollbackManager 1-tap Undo -> Export ZIP -> GitHub Actions APK build.")
        appendLine("- Config/equation self-updates: .nexus-update.json -> UpgradeOverseerEngine (side-by-side diff, SHA-256, safe math probes, 1-tap Rollback). Never download/run .dex/.jar/.so dynamically.")
        appendLine("- Radio/mesh stack: OfflineMeshEngine (:47470), NexusNeighborWifiEngine (:47801 + WireGuard/Yggdrasil), MeshWebRtcEngine (P2P video/DataChannel), AcousticModemEngine (BFSK airlink), QuantumTransportLayer (fallback classical).")
        if (selfSourcePaths.isNotEmpty()) {
            appendLine("KEY SOURCE FILES (${selfSourcePaths.size}): " + selfSourcePaths.take(18).joinToString(", "))
        }
        appendLine("=== END ECOSYSTEM CONTEXT ===")
    }
}
