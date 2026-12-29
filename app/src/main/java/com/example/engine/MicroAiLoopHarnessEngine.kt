package com.example.engine

import kotlin.math.pow

enum class LoopAction(val label: String) {
    REDRAFT("REDRAFT"),
    ESCALATE_TO_HUMAN("ESCALATE")
}

data class LoopMathReport(
    val p1: Double,
    val p2: Double,
    val maxCycles: Int,
    val successProbabilityWithinN: Double,
    val expectedCycles: Double,
    val loopDelta: Double,
    val contextTokensAtN: Int
)

data class DistilledFailure(
    val cycle: Int,
    val signature: String,
    val minimalRepro: String,
    val distilledLesson: String
)

data class LoopPredicateDecision(
    val action: LoopAction,
    val reason: String,
    val math: LoopMathReport,
    val keptFailures: List<DistilledFailure>
)

data class ConstrainedSlotCheck(
    val valid: Boolean,
    val missingKeys: List<String>,
    val note: String
)

data class BinaryReceiptCheck(
    val passed: Boolean,
    val exitCode: Int,
    val conciseError: String
)

data class LargeModelChunkPlan(
    val modelSizeGb: Double,
    val availableRamMb: Long,
    val availableDiskGb: Double,
    val route: String,
    val streamingWindowMb: Int,
    val chunkCount: Int,
    val recursivePassesRecommended: Int,
    val preRecursiveContextSummary: String,
    val honestNote: String
)

/**
 * Pure-Kotlin Micro-AI Bulletproofing & Formal Loop Predicate Engine.
 *
 * Implements the exact geometric rising-probability loop model:
 *   P(success within N) = 1 - (1 - p1) * (1 - p2)^(N - 1)
 *   E[cycles] = sum_{k=1..N} k * P(pass on k) + N * P(all N fail)
 *   context(n) = c0 + n * f
 *   Loop value (delta) = p2 - p1
 *
 * Plus the 5-part armor kit for 1.5B-class models:
 *   1. Constrained decoding / required-key slot validator
 *   2. Deterministic scaffolding injector
 *   3. Test-first binary receipt verifier
 *   4. Engram 1-line signature-card retrieval injector
 *   5. Failure ledger hygiene (last 2 failures, 1 failure = 1 distilled lesson, minimal frame, hard N=3)
 */
object MicroAiLoopHarnessEngine {

    const val HARD_MAX_CYCLES: Int = 3
    const val MAX_KEPT_FAILURES: Int = 2
    const val MAX_FRAME_CHARS: Int = 240

    fun pSuccessWithinN(p1: Double, p2: Double, n: Int): Double {
        val cp1 = p1.coerceIn(0.0, 1.0)
        val cp2 = p2.coerceIn(0.0, 1.0)
        val cycles = n.coerceAtLeast(1)
        return (1.0 - (1.0 - cp1) * (1.0 - cp2).pow((cycles - 1).toDouble())).coerceIn(0.0, 1.0)
    }

    fun expectedCycles(p1: Double, p2: Double, n: Int): Double {
        val cp1 = p1.coerceIn(0.0, 1.0)
        val cp2 = p2.coerceIn(0.0, 1.0)
        val cycles = n.coerceAtLeast(1)
        var total = 1.0 * cp1
        var probStillFailing = 1.0 - cp1
        for (k in 2..cycles) {
            total += k * probStillFailing * cp2
            probStillFailing *= (1.0 - cp2)
        }
        total += cycles * probStillFailing
        return total
    }

    fun linearContextTokens(baseTokens: Int, cycle: Int, failureTokens: Int): Int {
        return baseTokens.coerceAtLeast(0) + cycle.coerceAtLeast(0) * failureTokens.coerceAtLeast(0)
    }

    fun computeMath(
        p1: Double,
        p2: Double,
        maxCycles: Int = HARD_MAX_CYCLES,
        baseTokens: Int = 600,
        failureTokens: Int = 120
    ): LoopMathReport {
        val clampedN = maxCycles.coerceAtLeast(1)
        return LoopMathReport(
            p1 = p1.coerceIn(0.0, 1.0),
            p2 = p2.coerceIn(0.0, 1.0),
            maxCycles = clampedN,
            successProbabilityWithinN = pSuccessWithinN(p1, p2, clampedN),
            expectedCycles = expectedCycles(p1, p2, clampedN),
            loopDelta = p2.coerceIn(0.0, 1.0) - p1.coerceIn(0.0, 1.0),
            contextTokensAtN = linearContextTokens(baseTokens, clampedN, failureTokens)
        )
    }

    /**
     * Formal Loop Predicate deciding whether to REDRAFT or ESCALATE_TO_HUMAN.
     * Enforces hard N=3 cap, correlated-failure exit when delta <= 0, and repeated-signature guard.
     */
    fun evaluatePredicate(
        currentCycle: Int,
        p1: Double,
        p2: Double,
        ledger: List<DistilledFailure>,
        maxCycles: Int = HARD_MAX_CYCLES,
        baseTokens: Int = 600,
        failureTokens: Int = 120
    ): LoopPredicateDecision {
        val effectiveMax = maxCycles.coerceIn(1, HARD_MAX_CYCLES)
        val math = computeMath(p1, p2, effectiveMax, baseTokens, failureTokens)
        val kept = ledger.takeLast(MAX_KEPT_FAILURES)
        val repeatedSameError = kept.size >= 2 && kept[0].signature == kept[1].signature && kept[0].signature.isNotBlank()

        return when {
            currentCycle >= effectiveMax -> LoopPredicateDecision(
                action = LoopAction.ESCALATE_TO_HUMAN,
                reason = "Hard cap N=$effectiveMax reached — hand back to human to prevent prompt pollution.",
                math = math,
                keptFailures = kept
            )
            math.loopDelta <= 0.0 -> LoopPredicateDecision(
                action = LoopAction.ESCALATE_TO_HUMAN,
                reason = "Loop delta Δ=${"%.2f".format(math.loopDelta)} ≤ 0 — correlated failures; fix teaching/Engram card instead of rerolling.",
                math = math,
                keptFailures = kept
            )
            repeatedSameError -> LoopPredicateDecision(
                action = LoopAction.ESCALATE_TO_HUMAN,
                reason = "Repeated identical error signature ('${kept.last().signature.take(40)}') — escalating instead of echoing failure.",
                math = math,
                keptFailures = kept
            )
            else -> LoopPredicateDecision(
                action = LoopAction.REDRAFT,
                reason = "Positive feedback Δ=+${"%.2f".format(math.loopDelta)} (P(N=$effectiveMax)=${"%.0f".format(math.successProbabilityWithinN * 100)}%, E[cycles]=${"%.1f".format(math.expectedCycles)}). Redraft with last ${kept.size} distilled lesson(s).",
                math = math,
                keptFailures = kept
            )
        }
    }

    /**
     * Horizon-enhanced N=3 predicate incorporating multiplicative inverse mirror stability
     * (1*(1/x)=1) and Var(ω)>0 multilarity check, treating remainder Ex(P) as next food.
     */
    fun evaluateHorizonAwarePredicate(
        currentCycle: Int,
        p1: Double,
        p2: Double,
        ledger: List<DistilledFailure>,
        mirrorX: Double,
        varOmega: Double,
        maxCycles: Int = HARD_MAX_CYCLES
    ): LoopPredicateDecision {
        val base = evaluatePredicate(currentCycle, p1, p2, ledger, maxCycles)
        val mirrorErr = CalienBeaconMatrixEngine.multiplicativeInverseResidual(mirrorX)
        if (mirrorErr > 1e-6) {
            return base.copy(
                action = LoopAction.ESCALATE_TO_HUMAN,
                reason = "Mirror inverse instability (|x·(1/x)-1|=${"%.2e".format(mirrorErr)}) — check source≠copy before redrafting."
            )
        }
        val omegaNote = if (varOmega > 0.0) "Var(ω)=${"%.3f".format(varOmega)} distinct" else "Var(ω)=0 (re-seed diversity)"
        return base.copy(reason = "${base.reason} · [$omegaNote · Ex(P)→next seed]")
    }

    /** Armor 1: Constrained decoding / slot check ensuring required keys are present. */
    fun validateConstrainedSlot(output: String, requiredKeys: List<String>): ConstrainedSlotCheck {
        if (requiredKeys.isEmpty()) return ConstrainedSlotCheck(true, emptyList(), "No required keys.")
        val missing = requiredKeys.filter { key -> !output.contains(key, ignoreCase = false) }
        return if (missing.isEmpty()) {
            ConstrainedSlotCheck(true, emptyList(), "All ${requiredKeys.size} required slot key(s) present.")
        } else {
            ConstrainedSlotCheck(false, missing, "Missing required slot key(s): ${missing.joinToString(", ")}")
        }
    }

    /** Armor 2: Deterministic scaffolding wrapper keeping micro models inside safe structure. */
    fun wrapWithScaffold(task: String, signatureCards: List<String>, ledger: List<DistilledFailure>): String = buildString {
        appendLine("[TASK]")
        appendLine(task.trim())
        if (signatureCards.isNotEmpty()) {
            appendLine("[ENGRAM SIGNATURE CARDS]")
            signatureCards.take(8).forEach { appendLine("- $it") }
        }
        val kept = ledger.takeLast(MAX_KEPT_FAILURES)
        if (kept.isNotEmpty()) {
            appendLine("[FAILURE LEDGER — LAST ${kept.size} DISTILLED LESSON(S)]")
            kept.forEach { f ->
                appendLine("cycle#${f.cycle} | ${f.distilledLesson} (repro: ${f.minimalRepro})")
            }
        }
        append("[OUTPUT RULE] Fill only the requested patch/slot. Keep minimal diff. Return concrete receipt.")
    }

    /** Armor 3: Test-first binary receipt verifier. */
    fun verifyBinaryReceipt(exitCode: Int, output: String): BinaryReceiptCheck {
        val passed = exitCode == 0
        val concise = if (passed) {
            ""
        } else {
            val lines = output.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
            (lines.firstOrNull { line ->
                line.contains("error", ignoreCase = true) ||
                    line.contains("exception", ignoreCase = true) ||
                    line.contains("fail", ignoreCase = true)
            } ?: lines.firstOrNull().orEmpty()).take(MAX_FRAME_CHARS)
        }
        return BinaryReceiptCheck(passed = passed, exitCode = exitCode, conciseError = concise)
    }

    /** Armor 4: Engram 1-line signature-card retrieval injector. */
    fun formatEngramSignatureCards(rawFacts: List<String>, maxCards: Int = 6): List<String> {
        return rawFacts
            .map { it.replace(Regex("\\s+"), " ").trim().take(120) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(maxCards.coerceAtLeast(1))
    }

    /** Armor 5: Failure ledger hygiene — keep last 2 failures, 1 failure = 1 distilled lesson, truncate stack frame. */
    fun recordDistilledFailure(
        existing: List<DistilledFailure>,
        cycle: Int,
        rawError: String,
        lesson: String
    ): List<DistilledFailure> {
        val minimal = rawError.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .take(MAX_FRAME_CHARS)
        val sig = minimal.lowercase()
            .replace(Regex("\\d+"), "#")
            .take(64)
        val oneLineLesson = lesson.replace(Regex("\\s+"), " ").trim().take(140)
            .ifBlank { "Fix: $minimal".take(140) }
        return (existing + DistilledFailure(cycle, sig, minimal, oneLineLesson)).takeLast(MAX_KEPT_FAILURES)
    }

    /**
     * 100+ GB LLM Data Handler: honest RAM/disk preflight + streaming chunk plan for recursive
     * and pre-recursive inference & contextualization without crashing mobile phones.
     */
    fun planLargeModelData(
        modelSizeGb: Double,
        availableRamMb: Long,
        availableDiskGb: Double,
        chunkSizeMb: Int = 256
    ): LargeModelChunkPlan {
        val safeGb = modelSizeGb.coerceAtLeast(0.01)
        val safeChunkMb = chunkSizeMb.coerceIn(64, 1024)
        val totalMb = (safeGb * 1024.0).toLong().coerceAtLeast(1L)
        val chunkCount = ((totalMb + safeChunkMb - 1) / safeChunkMb).toInt().coerceAtLeast(1)
        val neededRamMb = (safeGb * 1024.0 * 0.75).toLong()
        val route = when {
            safeGb >= 20.0 || availableRamMb < neededRamMb ->
                "STREAM_CHUNKS_AND_OFFLOAD_BIG_RIG"
            availableRamMb >= neededRamMb ->
                "LOCAL_MMAP_DIRECT"
            else ->
                "STREAM_CHUNKS_LOCAL"
        }
        val passes = when {
            safeGb >= 100.0 -> 3
            safeGb >= 14.0 -> 2
            else -> 1
        }
        val honestNote = when {
            availableDiskGb < safeGb ->
                "Honest preflight: ${"%.1f".format(safeGb)} GB exceeds free disk (${"%.1f".format(availableDiskGb)} GB). Use streaming chunk relay or remote big-rig compute peer."
            safeGb >= 100.0 ->
                "100+ GB tier detected (${"%.1f".format(safeGb)} GB): phones cannot pin full weights in RAM. Pre-recursive context packs + ${safeChunkMb} MB streaming chunks route seamlessly across mesh/big-rig peers."
            route == "STREAM_CHUNKS_AND_OFFLOAD_BIG_RIG" ->
                "Streaming ${safeChunkMb} MB chunks ($chunkCount total) + big-rig offload keeps phone cool while running recursive contextualization."
            else ->
                "Fits locally in mmap (${availableRamMb} MB free RAM) with zero truncation."
        }
        return LargeModelChunkPlan(
            modelSizeGb = safeGb,
            availableRamMb = availableRamMb,
            availableDiskGb = availableDiskGb,
            route = route,
            streamingWindowMb = safeChunkMb,
            chunkCount = chunkCount,
            recursivePassesRecommended = passes,
            preRecursiveContextSummary = "Pre-recursive pack: $passes pass(es) · $chunkCount × ${safeChunkMb} MB chunks · route=$route",
            honestNote = honestNote
        )
    }
}
