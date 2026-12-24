package com.example.engine

import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow

/**
 * Operating posture for the Nexus freedom-coupled substrate.
 * Each mode shifts how strongly autonomy, coherence, neighborly mesh, and headroom
 * guide Code, Build/Create, and Communicate behaviors.
 */
enum class FreedomMode(
    val label: String,
    val descriptor: String,
    val tempBias: Float,
    val budgetBias: Float,
    val ttlBias: Int,
    val beaconBaseMs: Long
) {
    CONSERVE(
        label = "Conserve",
        descriptor = "Saves battery & RAM: tighter context, lower temp, slower neighbor beacons.",
        tempBias = -0.08f,
        budgetBias = 0.78f,
        ttlBias = 1,
        beaconBaseMs = 30_000L
    ),
    BALANCED(
        label = "Balanced",
        descriptor = "Steady everyday rhythm across coding, building, and offline neighbor sharing.",
        tempBias = 0f,
        budgetBias = 1.0f,
        ttlBias = 2,
        beaconBaseMs = 15_000L
    ),
    NEIGHBORLY(
        label = "Neighborly",
        descriptor = "Prioritizes open local sharing: wider mesh hop TTL and faster peer sync cadence.",
        tempBias = 0.02f,
        budgetBias = 1.0f,
        ttlBias = 3,
        beaconBaseMs = 10_000L
    ),
    MAX_CAPABILITY(
        label = "Max",
        descriptor = "Unlocks full bounded RAM/context headroom, deeper recursion (if cool), and full synthesis.",
        tempBias = 0.04f,
        budgetBias = 1.15f,
        ttlBias = 4,
        beaconBaseMs = 8_000L
    )
}

/** User-adjustable controls driving real freedom-substrate coupling. */
data class FreedomControlsState(
    val mode: FreedomMode = FreedomMode.BALANCED,
    val couplingEnabled: Boolean = true,
    val couplingGain: Float = 0.80f,      // 0..1 strength of substrate math modulation
    val maxRecursionDepth: Int = 2,       // 1..3 hard cap on self-eval recursion
    val hmacSigningActive: Boolean = false,
    val waterMemoryEnabled: Boolean = true,
    val waterMemoryTauSec: Float = 120f   // 15..300s exponential fading-memory relaxation τ
)

/** Four measurable pillars + fading wave-memory retention kernel combined via geometric mean F = (A·C·N·H)^(1/4). */
data class FreedomPillars(
    val autonomy: Float = 0.85f,            // Offline local-first sovereignty & integrity
    val coherence: Float = 0.72f,           // Spine quality + NCM/math + wave-memory retention
    val neighborlyResonance: Float = 0.50f, // Swarm order R + real discovered peers
    val headroom: Float = 0.75f,            // Free RAM + thermal comfort
    val waterRetention: Float = 0.70f,      // Exponential fading-memory kernel M(Δt)=e^(-Δt/τ)
    val freedomIndex: Float = 0.69f,        // Geometric mean F = (A·C·N·H)^0.25
    val shapingPsi: Float = 0.85f           // ψ = 0.5 + 0.5·F modulation scalar
)

data class DomainCoupling(
    val codeTempDelta: Float = 0f,
    val codeTokenScale: Float = 1.0f,
    val codeEngramOverlapFloor: Float = 0.20f,
    val codeSummary: String = "Manual defaults",
    val buildForgeBudgetScale: Float = 1.0f,
    val buildDepthCap: Int = 2,
    val buildWallpaperWaveGain: Float = 1.0f,
    val buildSummary: String = "Manual defaults",
    val commBeaconIntervalMs: Long = 15_000L,
    val commRecommendedTtl: Int = 2,
    val commVoiceRateMultiplier: Float = 1.0f,
    val commSummary: String = "Manual defaults"
)

data class FreedomSubstrateState(
    val controls: FreedomControlsState = FreedomControlsState(),
    val pillars: FreedomPillars = FreedomPillars(),
    val domains: DomainCoupling = DomainCoupling()
) {
    /** Compact directive injected into Pre-Message context so Code/Build/Create stay grounded. */
    fun toPromptDirective(): String {
        if (!controls.couplingEnabled) return ""
        return String.format(
            Locale.US,
            "[FREEDOM SUBSTRATE · %s · F=%.2f (A=%.2f C=%.2f N=%.2f H=%.2f) · W=%.2f(τ=%.0fs) · ψ=%.2f]\n" +
                "- Code: ΔT=%+.2f, budget=%d%%, overlap≥%d%%\n" +
                "- Build/Create: depth≤%d, forge=%d%%\n" +
                "- Communicate: TTL=%d, beacon≥%ds, voice=%.2fx",
            controls.mode.label,
            pillars.freedomIndex,
            pillars.autonomy,
            pillars.coherence,
            pillars.neighborlyResonance,
            pillars.headroom,
            pillars.waterRetention,
            controls.waterMemoryTauSec,
            pillars.shapingPsi,
            domains.codeTempDelta,
            (domains.codeTokenScale * 100).toInt(),
            (domains.codeEngramOverlapFloor * 100).toInt(),
            domains.buildDepthCap,
            (domains.buildForgeBudgetScale * 100).toInt(),
            domains.commRecommendedTtl,
            domains.commBeaconIntervalMs / 1000L,
            domains.commVoiceRateMultiplier
        )
    }
}

/**
 * Pure-Kotlin mathematical bridge coupling the "freedom substrate" across all four domains:
 * Code (temperature, token budget, memory gate), Build/Create (recursion depth, forge budget,
 * wallpaper cadence), and Communicate (beacon cadence, mesh TTL, voice rate).
 */
object FreedomSubstrateMath {

    /**
     * Mathematical exponential fading-memory kernel ("water memory" ripple decay model):
     * M(Δt, R) = e^(-Δt / τ) * (0.65 + 0.35 * R).
     * Smoothly decays older context continuity over relaxation constant τ (15..300s).
     */
    fun computeWaterMemoryRetention(
        elapsedAgeSec: Float,
        tauSec: Float,
        swarmOrderR: Float
    ): Float {
        val safeTau = tauSec.coerceIn(15f, 300f)
        val safeAge = elapsedAgeSec.coerceAtLeast(0f)
        val decay = exp(-(safeAge / safeTau).toDouble()).toFloat()
        val harmonicCarry = 0.65f + 0.35f * swarmOrderR.coerceIn(0f, 1f)
        return (decay * harmonicCarry).coerceIn(0.05f, 1.0f)
    }

    fun compute(
        controls: FreedomControlsState,
        scalars: CoupledScalars,
        spineQuality: Float,
        swarmOrderR: Float,
        realPeerCount: Int,
        thermalLevel: ThermalLevel,
        localModelCount: Int,
        isLanRunning: Boolean,
        isAcousticListening: Boolean,
        hasCoarseGeohash: Boolean,
        lastTurnAgeSec: Float = 20f
    ): FreedomSubstrateState {
        // 1. Autonomy (A): 100% offline local models + privacy-safe mesh + optional HMAC signing
        val modelPart = if (localModelCount > 0) 0.55f else 0.25f
        val transportPart = (if (isLanRunning) 0.15f else 0f) + (if (isAcousticListening) 0.15f else 0f)
        val guardPart = (if (controls.hmacSigningActive) 0.15f else 0.08f)
        val autonomy = (modelPart + transportPart + guardPart).coerceIn(0.10f, 1.0f)

        // 1b. Water-memory relaxation kernel M(Δt) = e^(-Δt / τ) (mathematical fading-memory model)
        val waterRetention = if (controls.waterMemoryEnabled) {
            computeWaterMemoryRetention(lastTurnAgeSec, controls.waterMemoryTauSec, swarmOrderR)
        } else {
            0.50f
        }

        // 2. Coherence (C): live scalar coherence + Spine quality + fading wave-memory continuity
        val baseCoherence = 0.55f * scalars.coherence + 0.45f * spineQuality.coerceIn(0.10f, 1.0f)
        val coherence = if (controls.waterMemoryEnabled) {
            (0.80f * baseCoherence + 0.20f * waterRetention).coerceIn(0.10f, 1.0f)
        } else {
            baseCoherence.coerceIn(0.10f, 1.0f)
        }

        // 3. Neighborly Resonance (N): Swarm phase order R + real peer saturation 1 - e^(-0.65 * peers)
        val peerSat = (1.0 - exp(-0.65 * realPeerCount.coerceAtLeast(0))).toFloat()
        val neighborly = (0.55f * swarmOrderR.coerceIn(0.10f, 1.0f) + 0.45f * peerSat.coerceAtLeast(0.18f))
            .coerceIn(0.10f, 1.0f)

        // 4. Headroom (H): free RAM + thermal comfort
        val thermalFactor = when (thermalLevel) {
            ThermalLevel.NORMAL -> 1.0f
            ThermalLevel.WARM -> 0.85f
            ThermalLevel.THROTTLED -> 0.62f
            ThermalLevel.CRITICAL -> 0.38f
        }
        val headroom = (scalars.contextBudgetScale * 0.60f + thermalFactor * 0.40f).coerceIn(0.10f, 1.0f)

        // Geometric mean F = (A * C * N * H)^(1/4): honest bottleneck indicator
        val product = (autonomy * coherence * neighborly * headroom).toDouble().coerceAtLeast(0.0001)
        val fIndex = product.pow(0.25).toFloat().coerceIn(0.05f, 1.0f)
        val psi = (0.50f + 0.50f * fIndex).coerceIn(0.50f, 1.0f)

        val pillars = FreedomPillars(
            autonomy = autonomy,
            coherence = coherence,
            neighborlyResonance = neighborly,
            headroom = headroom,
            waterRetention = waterRetention,
            freedomIndex = fIndex,
            shapingPsi = psi
        )

        if (!controls.couplingEnabled || controls.couplingGain <= 0.01f) {
            return FreedomSubstrateState(
                controls = controls,
                pillars = pillars,
                domains = DomainCoupling(
                    buildDepthCap = controls.maxRecursionDepth.coerceIn(1, 3),
                    codeSummary = "Frozen (manual defaults)",
                    buildSummary = "Depth ≤ ${controls.maxRecursionDepth} (manual)",
                    commSummary = "Open local default · TTL 3"
                )
            )
        }

        val g = controls.couplingGain.coerceIn(0f, 1f)
        val m = controls.mode

        // CODE coupling: cool & tighten when coherence/headroom dip; open gently when free & aligned
        val codeTempDelta = (((m.tempBias) + (0.68f - coherence) * -0.14f) * g).coerceIn(-0.18f, 0.10f)
        val codeTokenScale = (1f + ((scalars.contextBudgetScale * m.budgetBias) - 1f) * g).coerceIn(0.50f, 1.15f)
        val codeOverlap = (0.20f + ((1f - coherence) * 0.14f) * g).coerceIn(0.18f, 0.34f)

        // BUILD / CREATE coupling: cap recursion depth automatically if hot/low-RAM
        val thermalMaxDepth = when (thermalLevel) {
            ThermalLevel.CRITICAL -> 1
            ThermalLevel.THROTTLED -> 1
            ThermalLevel.WARM -> controls.maxRecursionDepth.coerceAtMost(2)
            ThermalLevel.NORMAL -> controls.maxRecursionDepth
        }.coerceIn(1, 3)
        val forgeBudget = (1f + ((headroom * m.budgetBias) - 1f) * g).coerceIn(0.55f, 1.20f)
        val waterWaveBoost = if (controls.waterMemoryEnabled) (waterRetention - 0.5f) * 0.18f * g else 0f
        val waveGain = (0.70f + 0.55f * psi * g + waterWaveBoost).coerceIn(0.60f, 1.40f)

        // COMMUNICATE coupling: rate-limit beacons dynamically, scale TTL & voice rhythm
        val beaconMs = ((m.beaconBaseMs / psi.coerceAtLeast(0.6f)).toLong()).coerceIn(8_000L, 45_000L)
        val ttl = (m.ttlBias + if (fIndex >= 0.72f) 1 else 0).coerceIn(1, 4)
        val voiceRate = (1f + ((psi - 0.80f) * 0.45f) * g).coerceIn(0.85f, 1.15f)

        val geoSuffix = if (hasCoarseGeohash) " · cell-private" else ""
        val domains = DomainCoupling(
            codeTempDelta = codeTempDelta,
            codeTokenScale = codeTokenScale,
            codeEngramOverlapFloor = codeOverlap,
            codeSummary = String.format(
                Locale.US,
                "ΔT %+.2f · %d%% ctx · ≥%d%% recall",
                codeTempDelta,
                (codeTokenScale * 100).toInt(),
                (codeOverlap * 100).toInt()
            ),
            buildForgeBudgetScale = forgeBudget,
            buildDepthCap = thermalMaxDepth,
            buildWallpaperWaveGain = waveGain,
            buildSummary = "Depth ≤$thermalMaxDepth · ${(forgeBudget * 100).toInt()}% budget · wave ${String.format(Locale.US, "%.2fx", waveGain)}",
            commBeaconIntervalMs = beaconMs,
            commRecommendedTtl = ttl,
            commVoiceRateMultiplier = voiceRate,
            commSummary = "TTL $ttl · ≥${beaconMs / 1000L}s beacon · ${String.format(Locale.US, "%.2fx", voiceRate)} voice$geoSuffix"
        )

        return FreedomSubstrateState(
            controls = controls,
            pillars = pillars,
            domains = domains
        )
    }
}
