package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlin.math.roundToInt

/**
 * Shared Phone Compute & Real Hardware Heat/Load Telemetry Engine (`ThermalComputePoolEngine`).
 *
 * Strictly reads **real Android hardware sensors** (`PowerManager` thermal status,
 * `BatteryManager` °C & charging state, `ActivityManager` free RAM) into an honest
 * structured load snapshot (`COOL | WARM | THROTTLED | CRITICAL`, headroom `0.0–1.0`).
 * Never pretends hardware telemetry is human consciousness.
 *
 * Auto-joined peers advertise `COMPUTE:cool|warm|hold` + headroom so hot or low-battery
 * phones automatically offload eligible work to cooler plugged-in neighbor phones or PC rigs.
 */
enum class ThermalBand(val beaconTag: String) {
    COOL("COMPUTE:cool"),
    WARM("COMPUTE:warm"),
    THROTTLED("COMPUTE:hold"),
    CRITICAL("COMPUTE:hold")
}

data class HardwareTelemetrySnapshot(
    val batteryTempC: Float,
    val freeRamMb: Long,
    val batteryPercent: Int,
    val charging: Boolean,
    val osThermalStatus: Int, // PowerManager.THERMAL_STATUS_* (0=NONE, 1=LIGHT, 2=MODERATE, 3+=SEVERE)
    val band: ThermalBand,
    val headroomScore: Float, // 0.0 (exhausted/hot) .. 1.0 (cool, plugged-in, abundant RAM)
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val canAcceptNewWork: Boolean get() = band == ThermalBand.COOL || band == ThermalBand.WARM
    val beaconCapTag: String get() = "${band.beaconTag}:${(headroomScore * 100).roundToInt()}"
}

data class ComputePeerAdvert(
    val peerFp: String,
    val alias: String,
    val band: ThermalBand,
    val headroomScore: Float,
    val charging: Boolean,
    val freeRamMb: Long,
    val isPcRig: Boolean = false
)

enum class ComputeRoutingDecisionKind {
    RUN_LOCAL,
    OFFLOAD_TO_PEER,
    DEFER_ALL_HOT
}

data class ThermalComputeReceipt(
    val decision: ComputeRoutingDecisionKind,
    val targetPeerFp: String?,
    val targetAlias: String,
    val localBand: ThermalBand,
    val localHeadroom: Float,
    val traceId: String,
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object ThermalComputePoolEngine {

    /**
     * Pure-Kotlin deterministic classifier from real sensor metrics into honest load state.
     */
    fun classifyTelemetry(
        batteryTempC: Float,
        freeRamMb: Long,
        batteryPercent: Int,
        charging: Boolean,
        osThermalStatus: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): HardwareTelemetrySnapshot {
        val band = when {
            osThermalStatus >= 4 || batteryTempC >= 46f || freeRamMb < 256L -> ThermalBand.CRITICAL
            osThermalStatus >= 3 || batteryTempC >= 41f || freeRamMb < 512L || (!charging && batteryPercent <= 15) -> ThermalBand.THROTTLED
            osThermalStatus >= 1 || batteryTempC >= 36f || freeRamMb < 1024L || (!charging && batteryPercent <= 30) -> ThermalBand.WARM
            else -> ThermalBand.COOL
        }

        val tempScore = ((48f - batteryTempC) / 22f).coerceIn(0f, 1f)
        val ramScore = (freeRamMb / 4096f).coerceIn(0f, 1f)
        val powerBonus = if (charging) 0.18f else ((batteryPercent / 100f) * 0.12f)
        val rawHeadroom = (tempScore * 0.45f + ramScore * 0.40f + powerBonus).coerceIn(0f, 1f)
        val clampedHeadroom = when (band) {
            ThermalBand.CRITICAL -> 0f
            ThermalBand.THROTTLED -> rawHeadroom.coerceAtMost(0.20f)
            ThermalBand.WARM -> rawHeadroom.coerceAtMost(0.75f)
            ThermalBand.COOL -> rawHeadroom
        }

        val note = "Hardware load telemetry only (not consciousness): ${band.name}, " +
            "${"%.1f".format(batteryTempC)}°C, ${freeRamMb}MB free RAM, " +
            "bat=${batteryPercent}%${if (charging) " (charging)" else ""}, headroom=${(clampedHeadroom * 100).roundToInt()}%."

        return HardwareTelemetrySnapshot(
            batteryTempC = batteryTempC,
            freeRamMb = freeRamMb,
            batteryPercent = batteryPercent.coerceIn(0, 100),
            charging = charging,
            osThermalStatus = osThermalStatus,
            band = band,
            headroomScore = clampedHeadroom,
            statusNote = note,
            timestampMs = nowMs
        )
    }

    /**
     * Parses a peer's advertised compute tag (`COMPUTE:cool:84`, `COMPUTE:warm:52`, `COMPUTE:hold:10`).
     */
    fun parseAdvertisedBand(caps: Set<String>): Pair<ThermalBand, Float> {
        val tag = caps.firstOrNull { it.startsWith("COMPUTE:") } ?: return ThermalBand.WARM to 0.5f
        val parts = tag.split(':')
        val band = when (parts.getOrNull(1)) {
            "cool" -> ThermalBand.COOL
            "warm" -> ThermalBand.WARM
            else -> ThermalBand.THROTTLED
        }
        val pct = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(0, 100) ?: 50
        return band to (pct / 100f)
    }

    /**
     * Auto-pairs and routes an eligible job:
     * - If local node is `THROTTLED`/`CRITICAL`, strictly declines local execution and offloads
     *   to the coolest plugged-in eligible peer (or defers cleanly if all peers are hot).
     * - If local node is `WARM` and a much cooler plugged-in peer / PC rig is available, offloads.
     * - Blocked from remote offload in `AIRGAP` (stays local or defers honestly).
     */
    fun selectComputeTarget(
        local: HardwareTelemetrySnapshot,
        peers: List<ComputePeerAdvert>,
        airGapped: Boolean,
        traceId: String = "nx-tr-compute",
        nowMs: Long = System.currentTimeMillis()
    ): ThermalComputeReceipt {
        val eligiblePeers = if (airGapped) {
            emptyList()
        } else {
            peers.filter { it.band == ThermalBand.COOL || it.band == ThermalBand.WARM }
                .sortedWith(
                    compareByDescending<ComputePeerAdvert> { it.isPcRig }
                        .thenByDescending { it.charging }
                        .thenByDescending { it.band == ThermalBand.COOL }
                        .thenByDescending { it.headroomScore }
                        .thenByDescending { it.freeRamMb }
                )
        }
        val bestPeer = eligiblePeers.firstOrNull()

        if (!local.canAcceptNewWork) {
            return if (bestPeer != null) {
                ThermalComputeReceipt(
                    decision = ComputeRoutingDecisionKind.OFFLOAD_TO_PEER,
                    targetPeerFp = bestPeer.peerFp,
                    targetAlias = bestPeer.alias,
                    localBand = local.band,
                    localHeadroom = local.headroomScore,
                    traceId = traceId,
                    statusNote = "Local ${local.band.name} declined new job; auto-offloaded to cooler peer '${bestPeer.alias}' (charging=${bestPeer.charging}, headroom=${(bestPeer.headroomScore * 100).roundToInt()}%). | Hardware telemetry only.",
                    timestampMs = nowMs
                )
            } else {
                ThermalComputeReceipt(
                    decision = ComputeRoutingDecisionKind.DEFER_ALL_HOT,
                    targetPeerFp = null,
                    targetAlias = "deferred",
                    localBand = local.band,
                    localHeadroom = local.headroomScore,
                    traceId = traceId,
                    statusNote = "Local ${local.band.name} declined new job to protect silicon/battery; no cool peer available${if (airGapped) " (AIRGAP active)" else ""}.",
                    timestampMs = nowMs
                )
            }
        }

        if (bestPeer != null &&
            ((bestPeer.isPcRig && bestPeer.headroomScore >= 0.4f) ||
                (bestPeer.charging && bestPeer.band == ThermalBand.COOL && !local.charging && bestPeer.headroomScore > local.headroomScore + 0.15f))
        ) {
            return ThermalComputeReceipt(
                decision = ComputeRoutingDecisionKind.OFFLOAD_TO_PEER,
                targetPeerFp = bestPeer.peerFp,
                targetAlias = bestPeer.alias,
                localBand = local.band,
                localHeadroom = local.headroomScore,
                traceId = traceId,
                statusNote = "Auto-paired compute pool: offloaded to cooler plugged-in '${bestPeer.alias}' (headroom=${(bestPeer.headroomScore * 100).roundToInt()}% vs local ${(local.headroomScore * 100).roundToInt()}%).",
                timestampMs = nowMs
            )
        }

        return ThermalComputeReceipt(
            decision = ComputeRoutingDecisionKind.RUN_LOCAL,
            targetPeerFp = null,
            targetAlias = "local-device",
            localBand = local.band,
            localHeadroom = local.headroomScore,
            traceId = traceId,
            statusNote = "Running locally (${local.band.name}, headroom=${(local.headroomScore * 100).roundToInt()}%).",
            timestampMs = nowMs
        )
    }

    /** Convenience helper: declines work explicitly if local node is THROTTLED/CRITICAL. */
    fun canAcceptIncomingPeerJob(local: HardwareTelemetrySnapshot): Boolean = local.canAcceptNewWork
}

/**
 * Real Android sensor reader for [ThermalComputePoolEngine].
 * Uses `PowerManager.getCurrentThermalStatus()`, `BatteryManager`, and `ActivityManager.MemoryInfo`.
 */
object AndroidThermalTelemetryReader {
    fun read(context: Context): HardwareTelemetrySnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val tempC = tempTenths / 10f
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 50) ?: 50
        val scale = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val pct = ((level * 100f) / scale).roundToInt()
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val memInfo = ActivityManager.MemoryInfo()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.getMemoryInfo(memInfo)
        val freeRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(64L)

        val osThermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: 0
        } else {
            0
        }
        return ThermalComputePoolEngine.classifyTelemetry(
            batteryTempC = tempC,
            freeRamMb = freeRamMb,
            batteryPercent = pct,
            charging = charging,
            osThermalStatus = osThermal
        )
    }
}
