package com.example.engine

import android.content.Context
import org.json.JSONArray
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

data class WatchdogEvent(
    val timestampMs: Long = System.currentTimeMillis(),
    val category: String,
    val message: String
)

data class MeshWatchdogState(
    val enabled: Boolean = true,
    val autoReconnectLan47470: Boolean = true,
    val autoReconnectWifi47801: Boolean = true,
    val autoKeepAliveBeacon: Boolean = true,
    val autoApplyApprovedConfigUpdates: Boolean = true,
    val powerPrivacyMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED,
    val intervalSeconds: Int = 20,
    val health: WatchdogHealth = WatchdogHealth.STANDBY,
    val consecutiveRecoveries: Int = 0,
    val totalRecoveries: Int = 0,
    val totalChecks: Int = 0,
    val lastCheckMs: Long = 0L,
    val stalePeersPruned: Int = 0,
    val lastActionNote: String = "Watchdog armed — keeps :47470, :47801, and store-forward queue healthy.",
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
 * Keeps LAN UDP :47470, Neighbor Wi-Fi UDP :47801, store-and-forward flush,
 * and approved Overseer config self-updates resilient without draining battery
 * or overriding Android OS thermal/Doze safeguards.
 */
object MeshWatchdogEngine {
    private const val STORE_FILE = "mesh_watchdog_config.json"
    const val STALE_PEER_MS = 180_000L // 3 minutes without a beacon
    const val MIN_RAM_FOR_HEAVY_AI_MB = 300L
    private const val MAX_EVENTS = 25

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
        if (flushQueue) notes += "Flushing ${input.storeForwardQueued} queued relay(s)"
        if (applyUpgrade) notes += "Auto-applying Overseer-approved config update"
        if (staleCount > 0) notes += "$staleCount stale peer(s) past 3m"
        if (thermalCritical) notes += "Thermal critical — pausing keep-alives & heavy AI"
        if (ramTight) notes += "Low RAM (${input.availableRamMb} MB) — prioritizing mesh over AI"

        val health = when {
            thermalCritical -> WatchdogHealth.THROTTLED
            restart47470 || restart47801 -> WatchdogHealth.RECOVERING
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
                put("keepAlive", state.autoKeepAliveBeacon)
                put("autoApplyUpdates", state.autoApplyApprovedConfigUpdates)
                put("mode", state.powerPrivacyMode.name)
                put("intervalSec", state.intervalSeconds)
            }
            File(context.filesDir, STORE_FILE).writeText(o.toString(), Charsets.UTF_8)
        }
    }

    fun loadPrefs(context: Context): MeshWatchdogState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        if (!f.exists()) return MeshWatchdogState()
        val o = JSONObject(f.readText(Charsets.UTF_8))
        val modeName = o.optString("mode", PowerPrivacyMode.BALANCED.name)
        val mode = runCatching { PowerPrivacyMode.valueOf(modeName) }.getOrDefault(PowerPrivacyMode.BALANCED)
        MeshWatchdogState(
            enabled = o.optBoolean("enabled", true),
            autoReconnectLan47470 = o.optBoolean("auto47470", true),
            autoReconnectWifi47801 = o.optBoolean("auto47801", true),
            autoKeepAliveBeacon = o.optBoolean("keepAlive", mode.keepAliveBeacon),
            autoApplyApprovedConfigUpdates = o.optBoolean("autoApplyUpdates", mode.autoApplyUpdates),
            powerPrivacyMode = mode,
            intervalSeconds = o.optInt("intervalSec", mode.intervalSec).coerceIn(10, 120)
        )
    }.getOrDefault(MeshWatchdogState())
}
