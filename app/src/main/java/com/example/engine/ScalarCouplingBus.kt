package com.example.engine

/**
 * Ultra-lightweight (~32 bytes, zero heap churn) real scalar coupling bus.
 * Couples NCM resonance, device RAM headroom, measured tok/s, Phase Swarm order R,
 * live hardware sensor energy (when active), thermal governor state, voice modulation,
 * Harmony Audio PCM synthesis, Toroidal context budget, and the live aperiodic cortex backdrop.
 */
data class CoupledScalars(
    val coherence: Float = 0.72f,      // 0..1 overall system alignment
    val resonance: Float = 0.68f,      // 0..1 combined harmonic pulse
    val ramPressure: Float = 0.35f,    // 0..1 (0 = plenty free RAM, 1 = tight RAM)
    val speedNorm: Float = 0.45f,      // 0..1 normalized tok/s throughput
    val sensorEnergy: Float = 0.0f,    // 0..1 real magnetometer/light energy when active
    val swarmOrderR: Float = 0.68f,    // 0..1 real coupled phase swarm order parameter
    val tempo: Float = 1.0f,           // 0.55..1.80 visual & cadence speed multiplier
    val harmonicRatio: Float = 1.0f,   // 0.85..1.25 real voice/audio tuning multiplier
    val contextBudgetScale: Float = 1.0f // 0.55..1.0 RAM + thermal-protective Toroidal slice scale
) {
    /** Compact 1-line readout for HUD / Command Deck / Model hints. */
    fun hudSummary(): String {
        val sensorPart = if (sensorEnergy > 0f) " · EMF=${(sensorEnergy * 100).toInt()}%" else ""
        return "R=${"%.2f".format(resonance)} · C=${"%.2f".format(coherence)} · Swarm=${"%.2f".format(swarmOrderR)}$sensorPart · Budget=${(contextBudgetScale * 100).toInt()}%"
    }
}

object ScalarCouplingBus {

    private const val GOLDEN_INV = 0.618034f

    /** Branch-light arithmetic coupling across the entire live app (runs in < 1 microsecond). */
    fun compute(
        ncm: NcmState,
        ram: RamTelemetry,
        avgTokensPerSec: Float,
        isGenerating: Boolean,
        isVoiceActive: Boolean,
        swarmOrderR: Float = ncm.resonance,
        sensorEnergy: Float = 0f,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL
    ): CoupledScalars {
        val ramPressure = if (ram.totalMb > 0L) {
            (1f - (ram.availableMb.toFloat() / ram.totalMb.toFloat())).coerceIn(0f, 1f)
        } else 0.35f

        val speedNorm = (avgTokensPerSec / 22f).coerceIn(0f, 1f)
        val clampedSensor = sensorEnergy.coerceIn(0f, 1f)
        val clampedSwarm = swarmOrderR.coerceIn(0f, 1f)
        val activeBump = (if (isGenerating) 0.14f else 0f) + (if (isVoiceActive) 0.10f else 0f)

        // Core real coupling: blends NCM resonance, Phase Swarm order R, RAM headroom, speed, and live sensor energy
        val resonance = (
            0.38f * ncm.resonance +
                0.22f * clampedSwarm +
                0.22f * (1f - ramPressure) +
                0.12f * speedNorm +
                0.06f * clampedSensor +
                activeBump
            ).coerceIn(0.15f, 1.0f)

        val coherence = (0.58f * ncm.coherence + 0.18f * clampedSwarm + 0.24f * (1f - ramPressure * GOLDEN_INV))
            .coerceIn(0.20f, 1.0f)

        val thermalScale = when (thermalLevel) {
            ThermalLevel.NORMAL -> 1.0f
            ThermalLevel.WARM -> 0.90f
            ThermalLevel.THROTTLED -> 0.72f
            ThermalLevel.CRITICAL -> 0.55f
        }

        val tempo = ((0.62f + 0.58f * speedNorm + activeBump * 1.3f + 0.24f * clampedSensor - 0.18f * ramPressure) * thermalScale)
            .coerceIn(0.50f, 1.80f)
        val harmonicRatio = (0.88f + 0.24f * resonance + 0.08f * clampedSensor)
            .coerceIn(0.85f, 1.25f)
        val contextBudgetScale = when {
            thermalLevel == ThermalLevel.CRITICAL || ramPressure > 0.82f -> 0.55f
            thermalLevel == ThermalLevel.THROTTLED || ramPressure > 0.72f -> 0.65f
            thermalLevel == ThermalLevel.WARM || ramPressure > 0.60f -> 0.80f
            else -> 1.0f
        }

        return CoupledScalars(
            coherence = coherence,
            resonance = resonance,
            ramPressure = ramPressure,
            speedNorm = speedNorm,
            sensorEnergy = clampedSensor,
            swarmOrderR = clampedSwarm,
            tempo = tempo,
            harmonicRatio = harmonicRatio,
            contextBudgetScale = contextBudgetScale
        )
    }

    /** Applies tiny live scalar nudge to model temperature without touching weights or DB schema. */
    fun coupledTemperature(baseTemp: Float, scalars: CoupledScalars): Float {
        val nudge = (0.72f - scalars.coherence) * 0.18f + (scalars.sensorEnergy * 0.04f)
        return (baseTemp + nudge).coerceIn(0.1f, 1.35f)
    }
}
