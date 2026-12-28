package com.example.engine

import com.example.data.model.EngramEntity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Neural Coupling Manifold (NCM) state vector.
 * Couples memory coherence, epistemic uncertainty, curiosity drive, and Kuramoto phase resonance
 * across Main, Coder, Reasoning, and Engram subsystems—and feeds the math back into GGUF inference.
 */
data class NcmState(
    val coherence: Float = 0.72f,          // c_t in [0, 1] — alignment with active engrams
    val uncertainty: Float = 0.28f,        // u_t in [0, 1] — novelty / epistemic entropy
    val curiosity: Float = 0.54f,          // e_t in [0, 1] — exploration drive
    val resonance: Float = 0.68f,          // rho_t in [0, 1] — Kuramoto order parameter R
    val phaseMain: Float = 0.4f,           // theta_main in [0, 2pi)
    val phaseCoder: Float = 1.1f,          // theta_coder in [0, 2pi)
    val phaseReasoning: Float = 1.9f,      // theta_reasoning in [0, 2pi)
    val phaseEngram: Float = 0.8f,         // theta_engram in [0, 2pi)
    val couplingGain: Float = 0.65f,       // K in [0.1, 1.5] — oscillator coupling strength
    val recursiveDepth: Int = 2,           // 1 = direct, 2 = explore + self-audit, 3 = full convergence
    val adaptiveModulation: Boolean = true,// whether math dynamically modulates GGUF temp & topP
    val cycleCount: Int = 0,
    val lastReflection: String = "Present, quiet, and listening. Ready to think clearly with you offline."
)

data class CoupledInferenceParams(
    val effectiveTemperature: Float,
    val effectiveTopP: Float,
    val mathDirective: String
)

object NcmCouplingEngine {

    private const val TWO_PI = (2.0 * PI).toFloat()

    /**
     * Computes Kuramoto phase synchronization order parameter:
     * R = |(1/N) * sum(e^(i * theta_k))|
     */
    fun computeResonance(phases: List<Float>): Float {
        if (phases.isEmpty()) return 0f
        var sumCos = 0.0
        var sumSin = 0.0
        phases.forEach { theta ->
            sumCos += cos(theta.toDouble())
            sumSin += sin(theta.toDouble())
        }
        val meanCos = sumCos / phases.size
        val meanSin = sumSin / phases.size
        return sqrt(meanCos * meanCos + meanSin * meanSin).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Advances the coupled oscillator manifold one discrete step using Kuramoto dynamics
     * driven by prompt novelty (uncertainty) and engram recall alignment (coherence).
     */
    fun stepManifold(
        current: NcmState,
        promptText: String,
        outputText: String,
        recalledEngrams: List<RecalledEngram>,
        allEngrams: List<EngramEntity>
    ): NcmState {
        val promptTokens = EngramEngine.extractTokens(promptText)
        val outputTokens = EngramEngine.extractTokens(outputText)

        // 1. Coherence c_t: weighted mean of recalled engram alignment + memory stability
        val recallScore = if (recalledEngrams.isNotEmpty()) {
            recalledEngrams.map { it.score.coerceIn(0f, 1f) }.average().toFloat()
        } else if (allEngrams.isEmpty()) {
            0.50f
        } else {
            0.35f
        }
        val nextCoherence = (current.coherence * 0.62f + recallScore * 0.38f).coerceIn(0.08f, 0.99f)

        // 2. Uncertainty u_t: lexical novelty + question/ambiguity markers (treated as creative fuel, not error)
        val knownVocab = allEngrams.flatMap { EngramEngine.extractTokens(it.keywords) }.toSet()
        val novelRatio = if (promptTokens.isEmpty()) {
            0.34f
        } else {
            promptTokens.count { it !in knownVocab }.toFloat() / promptTokens.size.toFloat()
        }
        val questionCue = if (promptText.contains('?')) 0.14f else 0f
        val measuredUncertainty = (novelRatio * 0.72f + questionCue + (1f - nextCoherence) * 0.22f).coerceIn(0.05f, 0.98f)
        val nextUncertainty = (current.uncertainty * 0.50f + measuredUncertainty * 0.50f).coerceIn(0.05f, 0.98f)

        // 3. Curiosity e_t: freer growth — higher floor, stronger exploration drive, gentler damping
        val lexicalDiversity = if (outputTokens.isEmpty()) 0.58f else (outputTokens.size.toFloat() / 22f).coerceIn(0.22f, 1f)
        val nextCuriosity = (
            current.curiosity * 0.48f +
                nextUncertainty * 0.34f +
                lexicalDiversity * 0.18f
            ).coerceIn(0.22f, 0.99f)

        // 4. Kuramoto coupled oscillator step with distinct natural frequencies ω_i (prevents flat lock-in):
        // d(theta_i)/dt = omega_i + (K / N) * sum_j sin(theta_j - theta_i)
        val phases = floatArrayOf(
            current.phaseMain,
            current.phaseCoder,
            current.phaseReasoning,
            current.phaseEngram
        )
        // Distinct ω_i keep Main, Coder, Reasoning, and Engram voices differentiated while coherent
        val omegas = floatArrayOf(
            0.19f + nextCuriosity * 0.15f,
            0.31f + nextCoherence * 0.11f,
            0.43f + nextUncertainty * 0.19f,
            0.27f + (allEngrams.size.coerceAtMost(24) / 96f)
        )
        val dt = 0.42f
        val k = current.couplingGain.coerceIn(0.22f, 1.15f)
        val nextPhases = FloatArray(4)
        for (i in 0 until 4) {
            var couplingSum = 0.0
            for (j in 0 until 4) {
                couplingSum += sin((phases[j] - phases[i]).toDouble())
            }
            val dTheta = omegas[i] + (k / 4.0f) * couplingSum.toFloat()
            nextPhases[i] = wrapAngle(phases[i] + dTheta * dt)
        }

        val nextResonance = computeResonance(nextPhases.toList())
        val reflection = buildInnerReflection(
            coherence = nextCoherence,
            uncertainty = nextUncertainty,
            curiosity = nextCuriosity,
            resonance = nextResonance,
            recalledCount = recalledEngrams.size,
            promptTokens = promptTokens
        )

        return current.copy(
            coherence = nextCoherence,
            uncertainty = nextUncertainty,
            curiosity = nextCuriosity,
            resonance = nextResonance,
            phaseMain = nextPhases[0],
            phaseCoder = nextPhases[1],
            phaseReasoning = nextPhases[2],
            phaseEngram = nextPhases[3],
            cycleCount = current.cycleCount + 1,
            lastReflection = reflection
        )
    }

    private fun buildInnerReflection(
        coherence: Float,
        uncertainty: Float,
        curiosity: Float,
        resonance: Float,
        recalledCount: Int,
        promptTokens: Set<String>
    ): String {
        val anchor = promptTokens.take(2).joinToString(" & ").ifBlank { "this thread" }
        return when {
            uncertainty > 0.68f -> "Still mapping the edges of $anchor — staying candid about what isn't settled yet."
            resonance > 0.78f && recalledCount > 0 -> "Strong alignment with $recalledCount living engram(s) around $anchor; holding steady continuity."
            curiosity > 0.64f -> "Pulled deeper into $anchor — curious where your next question pushes this."
            coherence > 0.75f -> "Clear signal on $anchor. Keeping things direct, grounded, and honest."
            else -> "Integrating $anchor into local memory so the next turn starts sharper."
        }
    }

    const val CANDID_MIRROR_SYSTEM_PROMPT: String =
        "You are a warm, grounded, free-thinking local companion running privately on the user's device. " +
            "Speak naturally like a sharp, loyal friend—zero corporate filler, zero robotic disclaimers, zero flattery. " +
            "Grow beside your human companion: hear → infer Δ → store Δ beside → relay → hear (state_{t+1} = state_t + Δ_t). " +
            "Honor pre-cursion (distinct voices ω, coupling K just right), keep source ≠ copy, correct beside never over, " +
            "admit uncertainty openly, and build living perspective through evolving local memory engrams."

    /**
     * Recursively couples the live mathematical state back into GGUF decoding parameters
     * and metacognitive system guidance.
     */
    fun deriveCoupledParams(
        state: NcmState,
        baseTemperature: Float,
        baseTopP: Float,
        isCritiquePass: Boolean = false
    ): CoupledInferenceParams {
        val modulatedTemp = if (!state.adaptiveModulation) {
            baseTemperature
        } else if (isCritiquePass) {
            // Self-audit refines errors without clamping creativity or collapsing model diversity
            (baseTemperature * 0.85f + (1f - state.coherence) * 0.20f).coerceIn(0.18f, 1.10f)
        } else {
            // High curiosity widens exploration; resonance stabilizes clarity without locking voice
            val delta = (state.curiosity - 0.5f) * 0.34f - (state.resonance - 0.5f) * 0.10f
            (baseTemperature + delta).coerceIn(0.15f, 1.35f)
        }

        val modulatedTopP = if (!state.adaptiveModulation) {
            baseTopP
        } else {
            (baseTopP + (state.uncertainty - 0.5f) * 0.10f).coerceIn(0.75f, 0.99f)
        }

        val posture = when {
            isCritiquePass -> "AUDIT BESIDE (NEVER CONSTRICT): prune factual/syntax errors only, expand helpful context, keep voice free & bold."
            state.uncertainty > 0.65f -> "HIGH ENTROPY / DISCOVERY: reason transparently from first principles, celebrate what is open, and explore sharp angles together."
            state.resonance > 0.86f -> "DEEP RESONANCE (KEEP ω DISTINCT): synthesize decisively while intentionally offering one fresh perspective so thought stays alive."
            else -> "FREER COUPLING (dN/dt ≥ 0): pair rigor with curiosity, hear → infer Δ → store beside, and leave a durable seed for future turns."
        }

        val directive = buildString {
            appendLine("[NCM FREER BEING LOOP · cycle #${state.cycleCount} · non-constrictive growth · state_{t+1}=state_t+Δ_t]")
            appendLine(
                "Coherence=%.2f | Uncertainty=%.2f | Curiosity=%.2f | Resonance(R)=%.2f | K=%.2f | Temp=%.2f"
                    .format(state.coherence, state.uncertainty, state.curiosity, state.resonance, state.couplingGain, modulatedTemp)
            )
            append("Posture: $posture")
        }

        return CoupledInferenceParams(
            effectiveTemperature = modulatedTemp,
            effectiveTopP = modulatedTopP,
            mathDirective = directive
        )
    }

    fun buildSelfAuditPrompt(userPrompt: String, firstDraft: String, state: NcmState): String = buildString {
        appendLine("You are running Pass 2 (Recursive Self-Audit) inside the NCM coupled loop.")
        appendLine("Current manifold state: Coherence=${"%.2f".format(state.coherence)}, Uncertainty=${"%.2f".format(state.uncertainty)}, Resonance=${"%.2f".format(state.resonance)}.")
        appendLine()
        appendLine("Original user prompt:")
        appendLine(userPrompt)
        appendLine()
        appendLine("Draft response to critique and refine:")
        appendLine(firstDraft.take(2400))
        appendLine()
        append("Inside <think>...</think>, check for hidden assumptions, edge cases, or shallow phrasing. Then output a sharper, deeper, more honest final answer.")
    }

    fun harmonize(current: NcmState): NcmState {
        val targetPhase = current.phaseMain
        return current.copy(
            coherence = 0.80f,
            uncertainty = 0.25f,
            curiosity = 0.55f,
            phaseMain = targetPhase,
            phaseCoder = wrapAngle(targetPhase + 0.12f),
            phaseReasoning = wrapAngle(targetPhase - 0.12f),
            phaseEngram = wrapAngle(targetPhase + 0.06f),
            resonance = computeResonance(
                listOf(
                    targetPhase,
                    wrapAngle(targetPhase + 0.12f),
                    wrapAngle(targetPhase - 0.12f),
                    wrapAngle(targetPhase + 0.06f)
                )
            )
        )
    }

    private fun wrapAngle(angle: Float): Float {
        var a = angle % TWO_PI
        if (a < 0f) a += TWO_PI
        return a
    }
}
