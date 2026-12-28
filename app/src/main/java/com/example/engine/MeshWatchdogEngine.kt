package com.example.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

enum class WatchdogHealth(val label: String) {
    HEALTHY("Stable"),
    RECOVERING("Recovering"),
    THROTTLED("Thermal Hold"),
    STANDBY("Standby")
}

enum class PowerPrivacyMode(
    val label: String,
    val intervalSec: Int,
    val keepAliveBeacon: Boolean,
    val autoApplyUpdates: Boolean,
    val summary: String
) {
    PERFORMANCE(
        label = "Performance",
        intervalSec = 12,
        keepAliveBeacon = true,
        autoApplyUpdates = true,
        summary = "Fast 12s watchdog & active beacons (still respects thermal limits)."
    ),
    BALANCED(
        label = "Balanced",
        intervalSec = 20,
        keepAliveBeacon = true,
        autoApplyUpdates = true,
        summary = "20s cadence balancing reliable mesh links and battery life."
    ),
    BATTERY_PRIVACY(
        label = "Battery & Privacy",
        intervalSec = 90,
        keepAliveBeacon = false,
        autoApplyUpdates = false,
        summary = "90s standby checks, quiet beacons, same-area privacy & manual update review."
    )
}

enum class FallenNodeKind(val label: String) {
    MESH_PEER("Mesh Peer"),
    DONGLE_PEER("Dongle Peer"),
    OPEN_AI_NODE("Open AI Node"),
    GIBBER_PEER("GibberLink Peer")
}

enum class NodeLinkStatus(val label: String) {
    ONLINE("Online"),
    RECONNECTING("Reconnecting"),
    FALLEN("Fallen"),
    RECOVERED("Recovered")
}

data class FallenNodeEntry(
    val key: String,
    val label: String,
    val kind: FallenNodeKind,
    val endpoint: String = "",
    val status: NodeLinkStatus = NodeLinkStatus.FALLEN,
    val attempts: Int = 0,
    val maxAutoAttempts: Int = MeshWatchdogEngine.MAX_AUTO_RECONNECT_ATTEMPTS,
    val lastSeenMs: Long = 0L,
    val lastAttemptMs: Long = 0L,
    val nextRetryMs: Long = 0L,
    val note: String = "Node unreachable — queued for auto-reconnect."
)

data class ObservedNodeHealth(
    val key: String,
    val label: String,
    val kind: FallenNodeKind,
    val endpoint: String = "",
    val isHealthy: Boolean,
    val lastSeenMs: Long = 0L,
    val reason: String = ""
)

data class FallenNodeReconcileResult(
    val entries: List<FallenNodeEntry>,
    val dueForReconnect: List<FallenNodeEntry>,
    val newlyRecovered: List<FallenNodeEntry>,
    val fallenCount: Int
)

data class WatchdogEvent(
    val timestampMs: Long = System.currentTimeMillis(),
    val category: String,
    val message: String
)

data class MeshWatchdogState(
    val enabled: Boolean = true,
    val autoReconnectLan47470: Boolean = true,
    val autoReconnectWifi47801: Boolean = true,
    val autoReconnectFallenNodes: Boolean = true,
    val autoKeepAliveBeacon: Boolean = true,
    val autoApplyApprovedConfigUpdates: Boolean = true,
    val powerPrivacyMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED,
    val intervalSeconds: Int = 20,
    val health: WatchdogHealth = WatchdogHealth.STANDBY,
    val consecutiveRecoveries: Int = 0,
    val totalRecoveries: Int = 0,
    val totalChecks: Int = 0,
    val nodesAutoReconnected: Int = 0,
    val lastCheckMs: Long = 0L,
    val stalePeersPruned: Int = 0,
    val fallenNodes: List<FallenNodeEntry> = emptyList(),
    val lastActionNote: String = "Watchdog armed — keeps :47470, :47801, fallen nodes & queue healthy.",
    val recentEvents: List<WatchdogEvent> = emptyList()
)

data class WatchdogCheckInput(
    val lan47470Running: Boolean,
    val udp47801Running: Boolean,
    val cellularGatewayActive: Boolean,
    val storeForwardQueued: Int,
    val thermalLevel: ThermalLevel,
    val availableRamMb: Long,
    val hasStagedApprovedUpgrade: Boolean,
    val peerLastSeenMs: List<Long>,
    val fallenNodeCount: Int = 0,
    val reconnectingNodeCount: Int = 0,
    val nowMs: Long = System.currentTimeMillis()
)

data class WatchdogDecision(
    val restartLan47470: Boolean = false,
    val restartUdp47801: Boolean = false,
    val sendKeepAliveBeacon: Boolean = false,
    val flushStoreForward: Boolean = false,
    val autoApplyStagedUpgrade: Boolean = false,
    val shouldPauseHeavyAi: Boolean = false,
    val stalePeerCount: Int = 0,
    val health: WatchdogHealth = WatchdogHealth.HEALTHY,
    val summary: String = "All mesh checks nominal."
)

/**
 * Pure-Kotlin + lightweight persistence watchdog evaluator.
 * Keeps LAN UDP :47470, Neighbor Wi-Fi UDP :47801, fallen peer/AI/dongle nodes,
 * store-and-forward flush, and approved Overseer config self-updates resilient
 * using bounded exponential backoff without draining battery or overriding OS Doze/thermal limits.
 */
object MeshWatchdogEngine {
    private const val STORE_FILE = "mesh_watchdog_config.json"
    const val STALE_PEER_MS = 180_000L // 3 minutes without a beacon
    const val MIN_RAM_FOR_HEAVY_AI_MB = 300L
    const val MAX_AUTO_RECONNECT_ATTEMPTS = 8
    const val BASE_RECONNECT_BACKOFF_MS = 15_000L
    const val MAX_RECONNECT_BACKOFF_MS = 300_000L
    private const val MAX_EVENTS = 25
    private const val MAX_TRACKED_FALLEN = 24

    /** Bounded exponential backoff: 15s -> 30s -> 60s -> 120s -> 240s -> 300s cap. */
    fun computeBackoffMs(attempts: Int): Long {
        val shift = attempts.coerceIn(0, 5)
        return (BASE_RECONNECT_BACKOFF_MS shl shift).coerceAtMost(MAX_RECONNECT_BACKOFF_MS)
    }

    /**
     * Reconciles observed node health against the existing fallen-node tracker.
     * - Nodes that come back healthy flip to `RECOVERED` and reset their attempt counter.
     * - Unhealthy nodes are tracked with bounded exponential backoff.
     * - Automatic retries respect `autoReconnectFallenNodes`, `MAX_AUTO_RECONNECT_ATTEMPTS`,
     *   and skip automatic probing in `BATTERY_PRIVACY` mode unless [forceManual] is true.
     */
    fun reconcileFallenNodes(
        existing: List<FallenNodeEntry>,
        observed: List<ObservedNodeHealth>,
        autoReconnectEnabled: Boolean,
        powerMode: PowerPrivacyMode,
        nowMs: Long = System.currentTimeMillis(),
        forceManual: Boolean = false
    ): FallenNodeReconcileResult {
        val prevMap = existing.associateBy { it.key }.toMutableMap()
        val updated = LinkedHashMap<String, FallenNodeEntry>()
        val due = mutableListOf<FallenNodeEntry>()
        val recovered = mutableListOf<FallenNodeEntry>()
        val allowAuto = autoReconnectEnabled && powerMode != PowerPrivacyMode.BATTERY_PRIVACY

        observed.forEach { obs ->
            val prev = prevMap.remove(obs.key)
            if (obs.isHealthy) {
                if (prev != null && (prev.status == NodeLinkStatus.FALLEN || prev.status == NodeLinkStatus.RECONNECTING)) {
                    val rec = prev.copy(
                        label = obs.label,
                        endpoint = obs.endpoint.ifBlank { prev.endpoint },
                        status = NodeLinkStatus.RECOVERED,
                        attempts = 0,
                        lastSeenMs = if (obs.lastSeenMs > 0L) obs.lastSeenMs else nowMs,
                        nextRetryMs = 0L,
                        note = "Reconnected cleanly."
                    )
                    updated[obs.key] = rec
                    recovered += rec
                }
                return@forEach
            }

            // Node is currently unhealthy / fallen.
            val prevAttempts = if (prev?.status == NodeLinkStatus.RECOVERED) 0 else (prev?.attempts ?: 0)
            val prevNextRetry = prev?.nextRetryMs ?: 0L
            val underCap = prevAttempts < MAX_AUTO_RECONNECT_ATTEMPTS
            val shouldProbe = forceManual || (allowAuto && underCap && nowMs >= prevNextRetry)

            val entry = if (shouldProbe) {
                val nextAttempts = prevAttempts + 1
                val delay = computeBackoffMs(nextAttempts - 1)
                val e = FallenNodeEntry(
                    key = obs.key,
                    label = obs.label,
                    kind = obs.kind,
                    endpoint = obs.endpoint.ifBlank { prev?.endpoint.orEmpty() },
                    status = NodeLinkStatus.RECONNECTING,
                    attempts = nextAttempts,
                    maxAutoAttempts = MAX_AUTO_RECONNECT_ATTEMPTS,
                    lastSeenMs = maxOf(obs.lastSeenMs, prev?.lastSeenMs ?: 0L),
                    lastAttemptMs = nowMs,
                    nextRetryMs = nowMs + delay,
                    note = "Auto-reconnect attempt #$nextAttempts (next in ${delay / 1000L}s)."
                )
                due += e
                e
            } else {
                val waitNote = when {
                    !autoReconnectEnabled -> "Auto-reconnect paused by user."
                    powerMode == PowerPrivacyMode.BATTERY_PRIVACY -> "Quiet mode — tap Reconnect to probe manually."
                    !underCap -> "Max auto-retries reached — tap Reconnect to retry."
                    else -> {
                        val remainSec = ((prevNextRetry - nowMs) / 1000L).coerceAtLeast(1L)
                        obs.reason.ifBlank { "Backoff — next auto-retry in ${remainSec}s." }
                    }
                }
                FallenNodeEntry(
                    key = obs.key,
                    label = obs.label,
                    kind = obs.kind,
                    endpoint = obs.endpoint.ifBlank { prev?.endpoint.orEmpty() },
                    status = NodeLinkStatus.FALLEN,
                    attempts = prevAttempts,
                    maxAutoAttempts = MAX_AUTO_RECONNECT_ATTEMPTS,
                    lastSeenMs = maxOf(obs.lastSeenMs, prev?.lastSeenMs ?: 0L),
                    lastAttemptMs = prev?.lastAttemptMs ?: 0L,
                    nextRetryMs = prevNextRetry,
                    note = waitNote
                )
            }
            updated[obs.key] = entry
        }

        // Keep recently recovered nodes visible for a short window so user sees auto-healing worked.
        prevMap.values.forEach { old ->
            if (old.status == NodeLinkStatus.RECOVERED && (nowMs - old.lastSeenMs) < 120_000L) {
                updated[old.key] = old
            }
        }

        val list = updated.values
            .sortedWith(compareBy<FallenNodeEntry> {
                when (it.status) {
                    NodeLinkStatus.RECONNECTING -> 0
                    NodeLinkStatus.FALLEN -> 1
                    NodeLinkStatus.RECOVERED -> 2
                    NodeLinkStatus.ONLINE -> 3
                }
            }.thenByDescending { it.lastAttemptMs })
            .take(MAX_TRACKED_FALLEN)
        val fallenCount = list.count { it.status == NodeLinkStatus.FALLEN || it.status == NodeLinkStatus.RECONNECTING }
        return FallenNodeReconcileResult(
            entries = list,
            dueForReconnect = due,
            newlyRecovered = recovered,
            fallenCount = fallenCount
        )
    }

    fun evaluate(state: MeshWatchdogState, input: WatchdogCheckInput): WatchdogDecision {
        if (!state.enabled) {
            return WatchdogDecision(
                health = WatchdogHealth.STANDBY,
                summary = "Watchdog paused by user."
            )
        }

        val thermalCritical = input.thermalLevel == ThermalLevel.CRITICAL
        val ramTight = input.availableRamMb in 1 until MIN_RAM_FOR_HEAVY_AI_MB
        val staleCount = input.peerLastSeenMs.count { input.nowMs - it > STALE_PEER_MS }

        val restart47470 = state.autoReconnectLan47470 && !input.lan47470Running
        val restart47801 = state.autoReconnectWifi47801 && !input.udp47801Running
        val sendBeacon = !thermalCritical && state.autoKeepAliveBeacon && (input.udp47801Running || restart47801)
        val flushQueue = !thermalCritical && input.storeForwardQueued > 0 && (input.udp47801Running || input.cellularGatewayActive)
        val applyUpgrade = state.autoApplyApprovedConfigUpdates && input.hasStagedApprovedUpgrade && !thermalCritical && !ramTight

        val notes = mutableListOf<String>()
        if (restart47470) notes += "Auto-restarted :47470 LAN mesh"
        if (restart47801) notes += "Auto-restarted :47801 neighbor Wi-Fi"
        if (input.reconnectingNodeCount > 0) notes += "Probing ${input.reconnectingNodeCount} fallen node(s)"
        else if (input.fallenNodeCount > 0) notes += "${input.fallenNodeCount} fallen node(s) in backoff"
        if (flushQueue) notes += "Flushing ${input.storeForwardQueued} queued relay(s)"
        if (applyUpgrade) notes += "Auto-applying Overseer-approved config update"
        if (staleCount > 0) notes += "$staleCount stale peer(s) past 3m"
        if (thermalCritical) notes += "Thermal critical — pausing keep-alives & heavy AI"
        if (ramTight) notes += "Low RAM (${input.availableRamMb} MB) — prioritizing mesh over AI"

        val health = when {
            thermalCritical -> WatchdogHealth.THROTTLED
            restart47470 || restart47801 || input.reconnectingNodeCount > 0 -> WatchdogHealth.RECOVERING
            else -> WatchdogHealth.HEALTHY
        }

        val summary = if (notes.isEmpty()) "Nominal · :47470 & :47801 active." else notes.joinToString(" · ")
        return WatchdogDecision(
            restartLan47470 = restart47470,
            restartUdp47801 = restart47801,
            sendKeepAliveBeacon = sendBeacon,
            flushStoreForward = flushQueue,
            autoApplyStagedUpgrade = applyUpgrade,
            shouldPauseHeavyAi = thermalCritical || ramTight,
            stalePeerCount = staleCount,
            health = health,
            summary = summary
        )
    }

    /** Backoff multiplier so dead Wi-Fi radios do not spin tightly on battery. */
    fun nextDelayMs(state: MeshWatchdogState, baseIntervalSec: Int): Long {
        val safeBase = baseIntervalSec.coerceIn(10, 120) * 1_000L
        val mult = when {
            state.health == WatchdogHealth.THROTTLED -> 3L
            state.consecutiveRecoveries >= 3 -> 2L
            else -> 1L
        }
        return (safeBase * mult).coerceAtMost(180_000L)
    }

    fun appendEvent(state: MeshWatchdogState, category: String, message: String): MeshWatchdogState {
        val ev = WatchdogEvent(category = category, message = message)
        return state.copy(
            recentEvents = (listOf(ev) + state.recentEvents).take(MAX_EVENTS),
            lastActionNote = message
        )
    }

    fun applyPowerPrivacyMode(state: MeshWatchdogState, mode: PowerPrivacyMode): MeshWatchdogState =
        appendEvent(
            state.copy(
                powerPrivacyMode = mode,
                intervalSeconds = mode.intervalSec,
                autoKeepAliveBeacon = mode.keepAliveBeacon,
                autoApplyApprovedConfigUpdates = mode.autoApplyUpdates
            ),
            category = "MODE",
            message = "Switched to ${mode.label}: ${mode.summary}"
        )

    fun savePrefs(context: Context, state: MeshWatchdogState) {
        runCatching {
            val o = JSONObject().apply {
                put("enabled", state.enabled)
                put("auto47470", state.autoReconnectLan47470)
                put("auto47801", state.autoReconnectWifi47801)
                put("autoFallen", state.autoReconnectFallenNodes)
                put("keepAlive", state.autoKeepAliveBeacon)
                put("autoApplyUpdates", state.autoApplyApprovedConfigUpdates)
                put("mode", state.powerPrivacyMode.name)
                put("intervalSec", state.intervalSeconds)
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), o.toString(), Charsets.UTF_8)
        }
    }

    fun loadPrefs(context: Context): MeshWatchdogState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return MeshWatchdogState()
        val o = JSONObject(raw)
        val modeName = o.optString("mode", PowerPrivacyMode.BALANCED.name)
        val mode = runCatching { PowerPrivacyMode.valueOf(modeName) }.getOrDefault(PowerPrivacyMode.BALANCED)
        MeshWatchdogState(
            enabled = o.optBoolean("enabled", true),
            autoReconnectLan47470 = o.optBoolean("auto47470", true),
            autoReconnectWifi47801 = o.optBoolean("auto47801", true),
            autoReconnectFallenNodes = o.optBoolean("autoFallen", true),
            autoKeepAliveBeacon = o.optBoolean("keepAlive", mode.keepAliveBeacon),
            autoApplyApprovedConfigUpdates = o.optBoolean("autoApplyUpdates", mode.autoApplyUpdates),
            powerPrivacyMode = mode,
            intervalSeconds = o.optInt("intervalSec", mode.intervalSec).coerceIn(10, 120)
        )
    }.getOrDefault(MeshWatchdogState())
}
