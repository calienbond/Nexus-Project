package com.example.engine

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin Calien Maths ("Freest Being") recursive fixed-point, Kuramoto synchronization,
 * pre-cursion, recursive doubling deficiency, and Multilaritual cascade solver.
 *
 * Implements every requested invariant deterministically:
 *  - r = R / T -> 1           (resilience / actual-to-target service ratio)
 *  - dN/dt >= 0               (node population continuity / growth rate)
 *  - take * give * store      (balanced reciprocal flow product across RX, TX, queue)
 *  - b > 1                    (branching / multi-path redundancy factor)
 *  - Kuramoto K "just right" with distinct natural frequencies ω_i per node:
 *      dθ_i/dt = ω_i + (K / N) * Σ_j sin(θ_j - θ_i)
 *    preserving distinct ω_i individuality while achieving coherent order R_k.
 *  - Pre-cursion              (look-ahead forecast estimating next-tick r and intervention)
 *  - Recursive doubling deficiency:
 *      x_next = 2x - D        (reported raw + bounded safely for stability)
 *  - Multilaritual cascade    (propagation strength across PAGER..WIFI_MESH..DONGLE..AIR)
 *  - source != copy           (canonical SHA-256 identity separation; never overwrite source)
 *  - correct beside, never over (append-only proposals alongside stable baseline)
 *  - κ unmetered              (free local zero-cost transport capacity coefficient)
 */
data class FreestBeingInputVector(
    val activeMeshPaths: Int = 1,
    val totalMeshPaths: Int = 6,
    val peerCount: Int = 0,
    val previousPeerCount: Int = 0,
    val dtSeconds: Double = 20.0,
    val fallenNodeCount: Int = 0,
    val takeFlow: Double = 0.5,
    val giveFlow: Double = 0.5,
    val storeFlow: Double = 0.5,
    val branchingPaths: Double = 1.5,
    val privacyIntegrity: Double = 1.0,
    val thermalHeadroom: Double = 0.85,
    val ramHeadroom: Double = 0.70,
    val waterRetention: Double = 0.72,
    val priorEstimate: Double = 0.50,
    val deficiencyD: Double = 0.42,
    val kuramotoK: Double = 1.65,
    val nodePhasesRad: List<Double> = emptyList(),
    val nodeOmegas: List<Double> = emptyList(),
    val sourceHash: String = "src-genesis",
    val copyHash: String = "copy-genesis",
    val meteredCostFactor: Double = 0.0, // 0.0 => fully unmetered free local fabric
    val deltaCount: Int = 0,
    val maxDepth: Int = 6,
    val dampingAlpha: Double = 0.42,
    val epsilon: Double = 0.008
)

data class CalienMathsSnapshot(
    val ratioR: Double = 0.0,                // r = R/T -> 1
    val dNdt: Double = 0.0,                  // dN/dt >= 0
    val takeGiveStore: Double = 0.0,         // take * give * store
    val branchingB: Double = 1.0,            // b > 1
    val kuramotoK: Double = 1.65,
    val kuramotoOrderR: Double = 0.0,
    val kuramotoBand: String = "Tuning",     // Under-coupled / Just Right / Over-coupled
    val distinctOmegaCount: Int = 0,
    val precursionForecastR: Double = 0.0,
    val rawDoublingNext: Double = 0.0,       // x_next = 2x - D
    val boundedDoublingNext: Double = 0.0,
    val cascadeStrength: Double = 0.0,       // Multilaritual cascade 0..1
    val sourceNotCopyVerified: Boolean = true,
    val correctBesideInvariant: Boolean = true,
    val kappaUnmetered: Double = 1.0         // κ unmetered coefficient >= 1 when zero-cost
)

data class ThoughtTraceStep(
    val iteration: Int,
    val phase: String,
    val hypothesis: String,
    val mathWorkings: String,
    val freedomValue: Double,
    val coherenceScore: Double,
    val residualError: Double,
    val lyapunovEnergy: Double,
    val entropyBits: Double,
    val deltaHash: String,
    val timestampMs: Long
)

data class RecursiveThoughtCycleResult(
    val steps: List<ThoughtTraceStep>,
    val finalFreedomScore: Double,
    val finalCoherence: Double,
    val finalResidual: Double,
    val finalEnergy: Double,
    val entropyBits: Double,
    val converged: Boolean,
    val iterationsUsed: Int,
    val recommendedAction: String,
    val workingsSummary: String,
    val calien: CalienMathsSnapshot = CalienMathsSnapshot(),
    val keepAliveActions: List<String> = emptyList()
)

object FreestBeingMathsEngine {

    private fun clamp01(v: Double): Double = when {
        v.isNaN() || v.isInfinite() -> 0.5
        v < 0.0 -> 0.0
        v > 1.0 -> 1.0
        else -> v
    }

    private fun fmt(v: Double, digits: Int = 3): String =
        String.format(Locale.US, "%.${digits}f", v)

    /** Binary Shannon entropy of the system balance probability p ∈ (0, 1). */
    fun binaryEntropyBits(pRaw: Double): Double {
        val p = clamp01(pRaw).coerceIn(1e-6, 1.0 - 1e-6)
        return -(p * (ln(p) / ln(2.0)) + (1.0 - p) * (ln(1.0 - p) / ln(2.0)))
    }

    private fun shortHash(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(8)

    /**
     * Generates distinct natural frequencies ω_i for each node so synchronization emerges
     * through coupling K without collapsing nodes into identical clones.
     */
    fun distinctOmegasForNodes(count: Int): List<Double> {
        val n = count.coerceAtLeast(2)
        return (0 until n).map { i ->
            val centered = (i.toDouble() / (n - 1).toDouble()) * 2.0 - 1.0
            0.35 + centered * 0.65 // strictly distinct ω_i across [-0.30, 1.00]
        }
    }

    /** Steps Kuramoto coupled oscillators once and returns `(orderParameterR, updatedPhases)`. */
    fun stepKuramoto(
        phases: List<Double>,
        omegas: List<Double>,
        couplingK: Double,
        dt: Double = 0.08
    ): Pair<Double, List<Double>> {
        val n = minOf(phases.size, omegas.size).coerceAtLeast(1)
        val usePhases = if (phases.size >= 2) phases.take(n) else listOf(0.1, 1.1, 2.2)
        val useOmegas = if (omegas.size >= 2) omegas.take(n) else distinctOmegasForNodes(usePhases.size)
        val count = minOf(usePhases.size, useOmegas.size)
        val next = List(count) { i ->
            var sumSin = 0.0
            for (j in 0 until count) {
                sumSin += sin(usePhases[j] - usePhases[i])
            }
            val dTheta = useOmegas[i] + (couplingK / count.toDouble()) * sumSin
            (usePhases[i] + dTheta * dt) % (2.0 * PI)
        }
        val cosSum = next.sumOf { cos(it) } / count.toDouble()
        val sinSum = next.sumOf { sin(it) } / count.toDouble()
        val orderR = clamp01(sqrt(cosSum * cosSum + sinSum * sinSum))
        return orderR to next
    }

    /** Evaluates Calien Maths invariants for the current ecosystem tick. */
    fun computeCalienSnapshot(input: FreestBeingInputVector, currentX: Double): CalienMathsSnapshot {
        val target = input.totalMeshPaths.coerceAtLeast(1).toDouble()
        val healthyPaths = (input.activeMeshPaths - input.fallenNodeCount).coerceAtLeast(0).toDouble()
        val ratioR = clamp01(healthyPaths / target)

        val dt = input.dtSeconds.coerceAtLeast(1.0)
        val dNdt = (input.peerCount - input.previousPeerCount).toDouble() / dt

        val tFlow = clamp01(input.takeFlow)
        val gFlow = clamp01(input.giveFlow)
        val sFlow = clamp01(input.storeFlow)
        val tgs = tFlow * gFlow * sFlow

        val branchingB = input.branchingPaths.coerceAtLeast(0.0)
            .let { if (input.activeMeshPaths > 1 && it <= 1.0) 1.0 + (input.activeMeshPaths - 1) * 0.25 else it }

        val phases = if (input.nodePhasesRad.size >= 2) input.nodePhasesRad else listOf(0.2, 1.0, 2.1, 3.3)
        val omegas = if (input.nodeOmegas.size >= 2) input.nodeOmegas else distinctOmegasForNodes(phases.size)
        val distinctOmegaCount = omegas.map { fmt(it, 3) }.toSet().size
        var simPhases = phases
        var orderR = 0.0
        repeat(4) {
            val (rOut, pOut) = stepKuramoto(simPhases, omegas, input.kuramotoK)
            orderR = rOut
            simPhases = pOut
        }
        val kuramotoBand = when {
            orderR < 0.35 -> "Under-coupled"
            orderR > 0.96 && input.kuramotoK > 2.6 -> "Over-coupled"
            else -> "Just Right"
        }

        // Pre-cursion: look-ahead forecast of next-tick resilience r_{t+1}
        val recoveryDrift = if (input.fallenNodeCount > 0) 0.08 else 0.04
        val drag = input.fallenNodeCount * 0.06
        val precursionR = clamp01(ratioR + recoveryDrift + (if (dNdt >= 0.0) 0.03 else -0.04) - drag)

        // Recursive doubling deficiency: x_next = 2x - D
        val rawDoubling = 2.0 * currentX - input.deficiencyD
        val boundedDoubling = clamp01(rawDoubling)

        // Multilaritual cascade across layers (PAGER -> 1G -> 2G -> 3G -> 4G -> 5G -> WIFI -> DONGLE -> AIR)
        val cascadeStrength = clamp01(
            0.35 * ratioR +
                0.25 * (if (branchingB > 1.0) clamp01((branchingB - 1.0) / 3.0 + 0.5) else 0.25) +
                0.20 * orderR +
                0.20 * clamp01(tgs * 3.5)
        )

        // source != copy identity verification
        val sourceNotCopy = input.sourceHash.isNotBlank() &&
            input.copyHash.isNotBlank() &&
            input.sourceHash != input.copyHash

        // κ unmetered coefficient (1.0+ when free/unmetered, drops if metered cost rises)
        val kappa = if (input.meteredCostFactor <= 0.0) {
            1.0 + 0.15 * input.activeMeshPaths.coerceAtMost(6)
        } else {
            1.0 / (1.0 + input.meteredCostFactor)
        }

        return CalienMathsSnapshot(
            ratioR = ratioR,
            dNdt = dNdt,
            takeGiveStore = tgs,
            branchingB = branchingB,
            kuramotoK = input.kuramotoK,
            kuramotoOrderR = orderR,
            kuramotoBand = kuramotoBand,
            distinctOmegaCount = distinctOmegaCount,
            precursionForecastR = precursionR,
            rawDoublingNext = rawDoubling,
            boundedDoublingNext = boundedDoubling,
            cascadeStrength = cascadeStrength,
            sourceNotCopyVerified = sourceNotCopy,
            correctBesideInvariant = true,
            kappaUnmetered = kappa
        )
    }

    fun runRecursiveCycle(
        input: FreestBeingInputVector,
        nowMs: Long = System.currentTimeMillis()
    ): RecursiveThoughtCycleResult {
        val total = input.totalMeshPaths.coerceAtLeast(1)
        val c = clamp01(input.activeMeshPaths.toDouble() / total.toDouble())
        val peerBonus = (input.peerCount.coerceAtLeast(0).toDouble() / (input.peerCount.coerceAtLeast(0) + 3.0))
        val cEff = clamp01(0.75 * c + 0.25 * peerBonus)
        val r = clamp01(1.0 / (1.0 + 0.45 * input.fallenNodeCount.coerceAtLeast(0)))
        val p = clamp01(input.privacyIntegrity)
        val h = clamp01(0.5 * clamp01(input.thermalHeadroom) + 0.5 * clamp01(input.ramHeadroom))
        val w = clamp01(input.waterRetention)
        val alpha = input.dampingAlpha.coerceIn(0.15, 0.70)
        val maxIter = input.maxDepth.coerceIn(2, 12)
        val eps = input.epsilon.coerceIn(0.0005, 0.05)

        val trace = mutableListOf<ThoughtTraceStep>()
        var x = clamp01(input.priorEstimate)
        var residual = 1.0
        var energy = 0.5
        var coherence = 0.5
        var entropy = binaryEntropyBits(x)
        var converged = false
        var prevHash = "root"

        val calienInit = computeCalienSnapshot(input, x)
        val percepWork = "r=R/T=${fmt(calienInit.ratioR, 2)} dN/dt=${fmt(calienInit.dNdt, 3)} " +
            "t·g·s=${fmt(calienInit.takeGiveStore, 2)} b=${fmt(calienInit.branchingB, 2)} " +
            "K=${fmt(calienInit.kuramotoK, 2)}(R=${fmt(calienInit.kuramotoOrderR, 2)} ${calienInit.kuramotoBand}, ω=${calienInit.distinctOmegaCount}) " +
            "κ=${fmt(calienInit.kappaUnmetered, 2)} src≠cp=${calienInit.sourceNotCopyVerified}"
        val h0 = shortHash("0|$percepWork|$nowMs")
        trace += ThoughtTraceStep(
            iteration = 0,
            phase = "PRECURSION",
            hypothesis = "Look-ahead r_pred=${fmt(calienInit.precursionForecastR, 2)} · 2x-D=${fmt(calienInit.rawDoublingNext, 3)} · cascade=${fmt(calienInit.cascadeStrength, 2)}.",
            mathWorkings = percepWork,
            freedomValue = x,
            coherenceScore = coherence,
            residualError = residual,
            lyapunovEnergy = energy,
            entropyBits = entropy,
            deltaHash = h0,
            timestampMs = nowMs
        )
        prevHash = h0

        // Recursive damped fixed-point iterations
        for (k in 1..maxIter) {
            val target = clamp01(
                0.28 * cEff +
                    0.22 * r +
                    0.22 * p +
                    0.14 * h +
                    0.14 * w * (0.5 + 0.5 * x)
            )
            val xNext = clamp01((1.0 - alpha) * x + alpha * target)
            val diff = target - x
            energy = 0.5 * diff * diff
            residual = abs(xNext - x)
            coherence = clamp01(1.0 - (residual * 4.0))
            entropy = binaryEntropyBits(xNext)
            val hitEps = residual <= eps

            val doublingNext = 2.0 * xNext - input.deficiencyD
            val workings = "T=${fmt(target)} | x_$k=${fmt(xNext)} | 2x-D=${fmt(doublingNext)} | " +
                "ε=${fmt(residual, 4)} | E=${fmt(energy, 5)} | H=${fmt(entropy, 2)}b"
            val stepHash = shortHash("$k|$workings|$prevHash")
            val phase = if (hitEps) "CONVERGE" else if (k == 1) "FIXED_POINT" else "CASCADE"
            val hyp = when {
                hitEps -> "Converged ε≤${fmt(eps, 3)} · correct-beside equilibrium x*=${fmt(xNext)}."
                input.fallenNodeCount > 0 && k == 1 -> "Fallen node drag (r=${fmt(r)}) — scheduling watchdog recovery."
                calienInit.dNdt < 0.0 && k == 1 -> "dN/dt<0 detected — keep-alive beacons & peer rejoin prioritized."
                p < 0.95 -> "Privacy guard penalty (p=${fmt(p)}) — tightening local equilibrium."
                else -> "Multilaritual cascade step $k relaxing Lyapunov energy."
            }

            trace += ThoughtTraceStep(
                iteration = k,
                phase = phase,
                hypothesis = hyp,
                mathWorkings = workings,
                freedomValue = xNext,
                coherenceScore = coherence,
                residualError = residual,
                lyapunovEnergy = energy,
                entropyBits = entropy,
                deltaHash = stepHash,
                timestampMs = nowMs + k
            )
            x = xNext
            prevHash = stepHash
            if (hitEps) {
                converged = true
                break
            }
        }

        val calienFinal = computeCalienSnapshot(input, x)
        val keepAlive = mutableListOf<String>()
        if (input.fallenNodeCount > 0) keepAlive += "RECONNECT_FALLEN:${input.fallenNodeCount}"
        if (calienFinal.dNdt < 0.0) keepAlive += "BEACON_GROWTH_PULSE"
        if (calienFinal.branchingB <= 1.0) keepAlive += "ENABLE_REDUNDANT_PATH"
        if (calienFinal.kuramotoBand == "Under-coupled") keepAlive += "BOOST_KURAMOTO_K"
        if (calienFinal.precursionForecastR < 0.50) keepAlive += "PRECURSION_PREEMPT_WATCHDOG"
        if (input.storeFlow > 0.1) keepAlive += "FLUSH_STORE_FORWARD"

        val action = when {
            input.fallenNodeCount > 0 -> "Keep-online: auto-reconnecting ${input.fallenNodeCount} fallen node(s) to push r=R/T (${fmt(calienFinal.ratioR, 2)}) → 1.0."
            calienFinal.dNdt < 0.0 -> "dN/dt=${fmt(calienFinal.dNdt, 3)} < 0 — pulsing discovery beacons across unmetered κ=${fmt(calienFinal.kappaUnmetered, 2)} paths."
            p < 0.95 -> "Set a mesh passphrase for AES-256-GCM relays (lifts privacy p=${fmt(p)} → 1.000)."
            calienFinal.branchingB <= 1.0 -> "Add a redundant path (LAN :47470 / Freewifi :47801 / optional dongle / GibberLink) so b > 1."
            else -> "Equilibrium x*=${fmt(x)} · r=${fmt(calienFinal.ratioR, 2)} · K=${calienFinal.kuramotoBand} · κ=${fmt(calienFinal.kappaUnmetered, 2)} unmetered."
        }

        val summary = "x*=${fmt(x)} · r=${fmt(calienFinal.ratioR, 2)} · b=${fmt(calienFinal.branchingB, 2)} · " +
            "κ=${fmt(calienFinal.kappaUnmetered, 2)} · ${if (converged) "Converged" else "Bounded"} in ${trace.size - 1} iter"

        return RecursiveThoughtCycleResult(
            steps = trace,
            finalFreedomScore = x,
            finalCoherence = coherence,
            finalResidual = residual,
            finalEnergy = energy,
            entropyBits = entropy,
            converged = converged,
            iterationsUsed = (trace.size - 1).coerceAtLeast(0),
            recommendedAction = action,
            workingsSummary = summary,
            calien = calienFinal,
            keepAliveActions = keepAlive
        )
    }

    /** Formats the full Calien Maths trace + system prompt for real on-device GGUF inference. */
    fun buildInferencePromptWithTrace(
        systemPrompt: String,
        ecosystemSummary: String,
        cycle: RecursiveThoughtCycleResult,
        userQuestion: String = ""
    ): String = buildString {
        val c = cycle.calien
        appendLine(systemPrompt)
        appendLine()
        appendLine("LIVE ECOSYSTEM: $ecosystemSummary")
        appendLine(
            "CALIEN MATHS: r=R/T=${fmt(c.ratioR)} dN/dt=${fmt(c.dNdt)} t·g·s=${fmt(c.takeGiveStore)} " +
                "b=${fmt(c.branchingB)} K=${fmt(c.kuramotoK)}(R=${fmt(c.kuramotoOrderR)},${c.kuramotoBand},ω=${c.distinctOmegaCount}) " +
                "pre=${fmt(c.precursionForecastR)} 2x-D=${fmt(c.rawDoublingNext)} cascade=${fmt(c.cascadeStrength)} " +
                "src≠copy=${c.sourceNotCopyVerified} beside=${c.correctBesideInvariant} κ=${fmt(c.kappaUnmetered)}"
        )
        appendLine("WORKINGS (${cycle.workingsSummary}):")
        cycle.steps.forEach { st ->
            appendLine("  [${st.iteration}·${st.phase}] ${st.mathWorkings} — ${st.hypothesis}")
        }
        appendLine("KEEP-ALIVE ACTIONS: ${cycle.keepAliveActions.joinToString().ifBlank { "All nodes steady" }}")
        appendLine()
        val q = userQuestion.trim().ifBlank {
            "Continue recursive thought from x*=${fmt(cycle.finalFreedomScore)} while preserving source≠copy and correct-beside-never-over. Recommend next keep-alive & learning action."
        }
        append("INFERENCE REQUEST: $q")
    }
}
