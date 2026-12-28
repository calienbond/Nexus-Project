package com.example.engine

import java.io.File
import java.util.Base64

/**
 * Consent-Gated Home Power, Bluetooth & LAN Device Maximizer.
 *
 * - Reacts to real power states (AC/USB/Wireless charging, battery %, thermal level)
 *   to promote cool, plugged-in devices to **Charger Host** automatically.
 * - Catalogs already-paired Bluetooth peripherals/nodes and home-LAN hosts
 *   (`llama.cpp`, Ollama, LM Studio, PC RTX 4060 Ti rigs) when opted in.
 * - **Never** forces disabled radios ON, **never** auto-pairs unknown strangers,
 *   and **never** scrapes credentials behind smart-home logins.
 * - **Learns locally**: records real observed latency, throughput (tok/s), and thermal
 *   rise per device (pure engineering stats, zero currency/scores!) so whole jobs route
 *   to maximize every consenting device's idle headroom.
 */
enum class PowerSourceKind(val label: String) {
    AC("AC Wall"),
    USB("USB Power"),
    WIRELESS("Wireless"),
    BATTERY("Battery");

    val isPluggedIn: Boolean get() = this != BATTERY
}

enum class HostDutyTier(val label: String) {
    CHARGER_HOST("Charger Host (Relay + Jobs)"),
    RELAY_ONLY("Relay Only (Battery >40%)"),
    OWN_AND_EMERGENCY("Own + Emergency Only"),
    COOL_DOWN_STOP_BULK("Hot — Stop Bulk")
}

data class HomeDeviceRecord(
    val deviceId: String,
    val label: String,
    val category: String, // "BT_PAIRED", "LAN_RIG", "PHONE_NODE", "POWER_HOST"
    val endpoint: String = "",
    val isOptedIn: Boolean = false,
    val isPluggedIn: Boolean = false,
    val batteryPercent: Int = 100,
    val avgTokensPerSec: Float = 0f,
    val emaLatencyMs: Float = 0f,
    val thermalWarnings: Int = 0,
    val jobsCompleted: Int = 0,
    val lastSeenMs: Long = 0L
)

data class HomeMaximizerState(
    val autoSyncHomeEnabled: Boolean = false, // OFF by default — explicit consent!
    val powerSource: PowerSourceKind = PowerSourceKind.BATTERY,
    val batteryPercent: Int = 100,
    val thermalLevel: String = "COOL",
    val dutyTier: HostDutyTier = HostDutyTier.RELAY_ONLY,
    val devices: List<HomeDeviceRecord> = emptyList(),
    val lastTip: String = "Plug into AC/USB while cool to unlock Charger Host whole-job relay."
)

object HomeDeviceMaximizerEngine {

    const val STORE_FILE = "nexus_home_maximizer_v11.state"

    fun computeDutyTier(
        powerSource: PowerSourceKind,
        batteryPercent: Int,
        thermalLevel: String
    ): HostDutyTier {
        val t = thermalLevel.uppercase()
        return when {
            t == "HOT" || t == "CRITICAL" -> HostDutyTier.COOL_DOWN_STOP_BULK
            powerSource.isPluggedIn && (t == "COOL" || t == "NORMAL") -> HostDutyTier.CHARGER_HOST
            batteryPercent > 40 && t != "WARM" -> HostDutyTier.RELAY_ONLY
            else -> HostDutyTier.OWN_AND_EMERGENCY
        }
    }

    fun updateLocalPowerAndThermal(
        state: HomeMaximizerState,
        powerSource: PowerSourceKind,
        batteryPercent: Int,
        thermalLevel: String
    ): HomeMaximizerState {
        val tier = computeDutyTier(powerSource, batteryPercent, thermalLevel)
        val tip = when (tier) {
            HostDutyTier.CHARGER_HOST -> "Charger Host active (${powerSource.label}, cool) — ready for relay + whole-job compute."
            HostDutyTier.RELAY_ONLY -> "Battery ${batteryPercent}% — relaying packets cleanly while skipping heavy peer jobs."
            HostDutyTier.OWN_AND_EMERGENCY -> "Conserving power/heat (${batteryPercent}%, $thermalLevel) — own traffic & emergency only."
            HostDutyTier.COOL_DOWN_STOP_BULK -> "Device $thermalLevel — bulk transfers paused until cool."
        }
        return state.copy(
            powerSource = powerSource,
            batteryPercent = batteryPercent.coerceIn(0, 100),
            thermalLevel = thermalLevel.uppercase(),
            dutyTier = tier,
            lastTip = tip
        )
    }

    fun upsertDevice(state: HomeMaximizerState, record: HomeDeviceRecord): HomeMaximizerState {
        val next = state.devices.filterNot { it.deviceId == record.deviceId } + record
        return state.copy(devices = next.sortedByDescending { it.lastSeenMs }.take(32))
    }

    /** Records real observed job performance locally so routing adapts organically. */
    fun recordObservedJob(
        state: HomeMaximizerState,
        deviceId: String,
        tokensPerSec: Float,
        latencyMs: Long,
        thermalRose: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): HomeMaximizerState {
        val updated = state.devices.map { d ->
            if (d.deviceId != deviceId) d
            else d.copy(
                avgTokensPerSec = if (d.avgTokensPerSec <= 0f) tokensPerSec else d.avgTokensPerSec * 0.7f + tokensPerSec * 0.3f,
                emaLatencyMs = if (d.emaLatencyMs <= 0f) latencyMs.toFloat() else d.emaLatencyMs * 0.7f + latencyMs * 0.3f,
                thermalWarnings = d.thermalWarnings + if (thermalRose) 1 else 0,
                jobsCompleted = d.jobsCompleted + 1,
                lastSeenMs = nowMs
            )
        }
        return state.copy(devices = updated)
    }

    /** Chooses the fastest cool, opted-in home device learned so far. */
    fun recommendBestDevice(state: HomeMaximizerState): HomeDeviceRecord? =
        state.devices
            .filter { it.isOptedIn && it.thermalWarnings < 3 }
            .sortedWith(
                compareByDescending<HomeDeviceRecord> { it.isPluggedIn }
                    .thenByDescending { it.avgTokensPerSec }
                    .thenBy { if (it.emaLatencyMs <= 0f) Float.MAX_VALUE else it.emaLatencyMs }
            )
            .firstOrNull()

    private fun enc(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
    }.getOrDefault("")

    fun saveToFile(file: File, state: HomeMaximizerState): Result<Unit> {
        val lines = buildList {
            add("HM|${state.autoSyncHomeEnabled}|${state.powerSource.name}|${state.batteryPercent}|${state.thermalLevel}|${state.dutyTier.name}|${enc(state.lastTip)}")
            state.devices.forEach { d ->
                add(
                    listOf(
                        "DEV", enc(d.deviceId), enc(d.label), d.category, enc(d.endpoint),
                        d.isOptedIn.toString(), d.isPluggedIn.toString(), d.batteryPercent.toString(),
                        d.avgTokensPerSec.toString(), d.emaLatencyMs.toString(), d.thermalWarnings.toString(),
                        d.jobsCompleted.toString(), d.lastSeenMs.toString()
                    ).joinToString("|")
                )
            }
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): HomeMaximizerState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return HomeMaximizerState()
        var st = HomeMaximizerState()
        val devs = ArrayList<HomeDeviceRecord>()
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            when (p.firstOrNull()) {
                "HM" -> if (p.size >= 7) {
                    st = st.copy(
                        autoSyncHomeEnabled = p[1].toBooleanStrictOrNull() ?: false,
                        powerSource = runCatching { PowerSourceKind.valueOf(p[2]) }.getOrDefault(PowerSourceKind.BATTERY),
                        batteryPercent = p[3].toIntOrNull() ?: 100,
                        thermalLevel = p[4].ifBlank { "COOL" },
                        dutyTier = runCatching { HostDutyTier.valueOf(p[5]) }.getOrDefault(HostDutyTier.RELAY_ONLY),
                        lastTip = dec(p[6]).ifBlank { st.lastTip }
                    )
                }
                "DEV" -> if (p.size >= 13) {
                    devs += HomeDeviceRecord(
                        deviceId = dec(p[1]), label = dec(p[2]), category = p[3], endpoint = dec(p[4]),
                        isOptedIn = p[5].toBooleanStrictOrNull() ?: false,
                        isPluggedIn = p[6].toBooleanStrictOrNull() ?: false,
                        batteryPercent = p[7].toIntOrNull() ?: 100,
                        avgTokensPerSec = p[8].toFloatOrNull() ?: 0f,
                        emaLatencyMs = p[9].toFloatOrNull() ?: 0f,
                        thermalWarnings = p[10].toIntOrNull() ?: 0,
                        jobsCompleted = p[11].toIntOrNull() ?: 0,
                        lastSeenMs = p[12].toLongOrNull() ?: 0L
                    )
                }
            }
        }
        return st.copy(devices = devs)
    }
}
