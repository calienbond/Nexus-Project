package com.example.engine

import com.example.data.model.GgufModelEntity
import com.example.forge.RepoQuantLevel
import com.example.forge.ToroidalSliceConfig
import kotlin.math.roundToInt

enum class TankTuningProfile(
    val key: String,
    val label: String,
    val subtitle: String,
    val quantLevel: RepoQuantLevel,
    val targetContext: Int,
    val targetMaxTokens: Int,
    val targetTemp: Float,
    val preferredThreads: Int
) {
    SPEED_BURST(
        key = "speed_burst",
        label = "Speed Burst",
        subtitle = "Fastest tok/s · Q2 Skeleton slice · tight caps",
        quantLevel = RepoQuantLevel.Q2_SKELETON,
        targetContext = 1536,
        targetMaxTokens = 320,
        targetTemp = 0.45f,
        preferredThreads = 6
    ),
    BALANCED_TANK(
        key = "balanced_tank",
        label = "Balanced Tank",
        subtitle = "Q4 Cylinder · steady thermals & reasoning",
        quantLevel = RepoQuantLevel.Q4_CYLINDER,
        targetContext = 2048,
        targetMaxTokens = 640,
        targetTemp = 0.65f,
        preferredThreads = 4
    ),
    DEEP_PRECISION(
        key = "deep_precision",
        label = "Deep Precision",
        subtitle = "Q8 Full · wider context · low entropy",
        quantLevel = RepoQuantLevel.Q8_FULL,
        targetContext = 3072,
        targetMaxTokens = 1024,
        targetTemp = 0.30f,
        preferredThreads = 4
    ),
    OFFGRID_ECO(
        key = "offgrid_eco",
        label = "Off-Grid Eco",
        subtitle = "Lowest RAM/battery draw for long sessions",
        quantLevel = RepoQuantLevel.Q2_SKELETON,
        targetContext = 1024,
        targetMaxTokens = 256,
        targetTemp = 0.55f,
        preferredThreads = 3
    )
}

data class SelfTuningState(
    val profile: TankTuningProfile = TankTuningProfile.BALANCED_TANK,
    val autoTuneEnabled: Boolean = true,
    val lastTokensPerSec: Float = 0f,
    val avgTokensPerSec: Float = 0f,
    val tuningCycles: Int = 0,
    val lastActionNote: String = "Ready — pick a profile or run Auto-Tune."
)

/**
 * Recursive Self-Tuning Tank Power Harness.
 * Adapts GGUF threads, context length, output caps, temperature, and Toroidal Repo Slicer
 * aggressiveness from real measured tok/s and available RAM on mid-range devices (Galaxy A16 5G).
 */
object SelfTuningEngine {

    fun recordMeasurement(
        current: SelfTuningState,
        tokensPerSec: Float,
        availableRamMb: Long
    ): SelfTuningState {
        if (tokensPerSec <= 0f) return current
        val nextAvg = if (current.avgTokensPerSec <= 0f) tokensPerSec
        else (current.avgTokensPerSec * 0.65f + tokensPerSec * 0.35f)

        val recommended = when {
            availableRamMb in 1..1400 -> TankTuningProfile.OFFGRID_ECO
            current.autoTuneEnabled && nextAvg < 5.5f -> TankTuningProfile.SPEED_BURST
            current.autoTuneEnabled && nextAvg > 18.0f && availableRamMb > 2600 -> TankTuningProfile.DEEP_PRECISION
            else -> current.profile
        }
        val note = when {
            recommended != current.profile ->
                "Recursive tune shifted ${current.profile.label} → ${recommended.label} (${String.format("%.1f", nextAvg)} avg t/s, ${availableRamMb} MB free)"
            else ->
                "Steady at ${String.format("%.1f", nextAvg)} avg t/s · ${availableRamMb} MB RAM free"
        }
        return current.copy(
            profile = if (current.autoTuneEnabled) recommended else current.profile,
            lastTokensPerSec = tokensPerSec,
            avgTokensPerSec = nextAvg,
            tuningCycles = current.tuningCycles + 1,
            lastActionNote = note
        )
    }

    fun applyProfileToModel(
        model: GgufModelEntity,
        profile: TankTuningProfile,
        availableRamMb: Long
    ): GgufModelEntity {
        val ramSafeCtx = when {
            availableRamMb in 1..1500 -> minOf(profile.targetContext, 1024)
            availableRamMb in 1501..2400 -> minOf(profile.targetContext, 2048)
            else -> profile.targetContext
        }
        val safeThreads = profile.preferredThreads.coerceIn(2, Runtime.getRuntime().availableProcessors().coerceIn(2, 8))
        return model.copy(
            contextLength = ramSafeCtx,
            maxTokens = profile.targetMaxTokens,
            threads = safeThreads,
            temperature = ((profile.targetTemp * 100f).roundToInt() / 100f)
        )
    }

    fun sliceConfigFor(profile: TankTuningProfile, current: ToroidalSliceConfig): ToroidalSliceConfig =
        current.copy(
            quantLevel = profile.quantLevel,
            chopAppleTops = true,
            toroidRepostEnabled = true
        )
}
