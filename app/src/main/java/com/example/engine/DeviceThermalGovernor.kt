package com.example.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

enum class ThermalLevel(val label: String) {
    NORMAL("Cool"),
    WARM("Warm"),
    THROTTLED("Throttled"),
    CRITICAL("Critical")
}

/**
 * Lightweight adaptive battery & thermal governor (tuned for mid-range devices like Galaxy A16 5G).
 * Drives Quasicrystal Cortex grid density, Inverse Cymatics wave resolution, and Harmony PCM load.
 */
data class ThermalThrottleProfile(
    val level: ThermalLevel = ThermalLevel.NORMAL,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val gridHalfLines: Int = 3,
    val cymaticsSteps: Int = 18,
    val pcmSkipFactor: Int = 1,       // 1 = full quality, 2 = reduced harmonic complexity
    val animDurationScale: Float = 1f // >1 slows infinite animation cycle to save GPU/battery
) {
    fun hudLabel(): String = "${level.label} · ${batteryPercent}%"
}

object DeviceThermalGovernor {

    fun sample(context: Context): ThermalThrottleProfile {
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
            }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            0
        }

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val levelRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scaleRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (levelRaw >= 0 && scaleRaw > 0) {
            ((levelRaw * 100f) / scaleRaw).toInt().coerceIn(0, 100)
        } else 100

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        return computeProfile(thermalStatus, batteryPct, isCharging)
    }

    fun computeProfile(
        androidThermalStatus: Int,
        batteryPercent: Int,
        isCharging: Boolean
    ): ThermalThrottleProfile {
        val level = when {
            androidThermalStatus >= 4 || (batteryPercent in 1..8 && !isCharging) -> ThermalLevel.CRITICAL
            androidThermalStatus >= 3 || (batteryPercent in 9..18 && !isCharging) -> ThermalLevel.THROTTLED
            androidThermalStatus >= 1 || (batteryPercent in 19..30 && !isCharging) -> ThermalLevel.WARM
            else -> ThermalLevel.NORMAL
        }
        return when (level) {
            ThermalLevel.NORMAL -> ThermalThrottleProfile(
                level = level,
                batteryPercent = batteryPercent,
                isCharging = isCharging,
                gridHalfLines = 3,
                cymaticsSteps = 20,
                pcmSkipFactor = 1,
                animDurationScale = 1.0f
            )
            ThermalLevel.WARM -> ThermalThrottleProfile(
                level = level,
                batteryPercent = batteryPercent,
                isCharging = isCharging,
                gridHalfLines = 2,
                cymaticsSteps = 14,
                pcmSkipFactor = 1,
                animDurationScale = 1.25f
            )
            ThermalLevel.THROTTLED -> ThermalThrottleProfile(
                level = level,
                batteryPercent = batteryPercent,
                isCharging = isCharging,
                gridHalfLines = 2,
                cymaticsSteps = 10,
                pcmSkipFactor = 2,
                animDurationScale = 1.7f
            )
            ThermalLevel.CRITICAL -> ThermalThrottleProfile(
                level = level,
                batteryPercent = batteryPercent,
                isCharging = isCharging,
                gridHalfLines = 1,
                cymaticsSteps = 6,
                pcmSkipFactor = 2,
                animDurationScale = 2.4f
            )
        }
    }
}
