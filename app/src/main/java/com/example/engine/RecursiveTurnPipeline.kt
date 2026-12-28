package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Persistent cross-turn & cross-session context spine saved in filesDir.
 * Bridges Router Chat, App Forge, Engrams, Granted Phone Files, Hardware Mesh, and Resonance Lab
 * so every turn inherits the real handoff chain and pre-recursive next-turn forecast.
 */
data class PersistentContextSpine(
    val activeFocus: String = "",
    val lastEquations: List<String> = emptyList(),
    val lastHandoffSummary: String = "",
    val lastRoleUsed: String = "main",
    val nextTurnForecast: String = "Balanced posture — ready for prompt or equation.",
    val recommendedTempDelta: Float = 0f,
    val recommendedMinOverlap: Float = 0.20f,
    val averageQualityScore: Float = 0.72f,
    val evaluatedTurns: Int = 0,
    val rejectedEmptyTurns: Int = 0,
    val stateHash: String = "0000000000000000",
    val parentHash: String = "",
    val recursionDepth: Int = 0,
    val maxDepth: Int = 2,
    val updatedAtMs: Long = 0L
)

data class ContentAddressedDelta(
    val deltaHash: String,
    val parentHash: String,
    val equationStatus: String,
    val engramPatchAllowed: Boolean,
    val handoffSummary: String
)

data class PreMessageEval(
    val detectedEquations: List<String>,
    val precomputedMathLines: List<String>,
    val contextDirective: String,
    val effectiveTempDelta: Float,
    val minEngramOverlap: Float,
    val handoffChainLabel: String,
    val stateHash: String = "",
    val parentHash: String = "",
    val recursionDepth: Int = 0,
    val depthCapped: Boolean = false
)

data class DuringStreamStatus(
    val tokenChars: Int = 0,
    val loopDetected: Boolean = false,
    val detectedMathAnchors: Int = 0,
    val liveNote: String = "Streaming…"
)

data class PostMessageEval(
    val isValidOutput: Boolean,
    val qualityScore: Float,
    val reason: String,
    val nextSpine: PersistentContextSpine,
    val delta: ContentAddressedDelta? = null
)

/**
 * Closed-loop Pre-Message → During-Message → Post-Message Recursive Evaluator.
 * - PRE: Evaluates embedded math equations deterministically before the GGUF runs, injects the
 *   Persistent Context Spine + handoff chain + mesh telemetry, and tunes engram overlap threshold.
 * - DURING: Monitors live token stream for repetition loops & math anchors.
 * - POST: Blocks empty/"(No tokens returned)" replies from poisoning memory, scores response
 *   integrity, and pre-recursively forecasts parameter adjustments for the user's NEXT message.
 */
object RecursiveTurnPipeline {

    private const val STORE_FILE = "persistent_context_spine.json"
    private val INLINE_MATH_REGEX = Regex(
        "\\b(?:solve|diff|integrate|lorentz|ohm|convert|stats|base)\\s+[^\\n,;?.]{2,40}|(?:[\\d(][\\d.+\\-*/^()\\s]{1,40}[\\d)])",
        RegexOption.IGNORE_CASE
    )
    private val MATH_OP_REGEX = Regex("[+\\-*/^]")
    private val MATH_CMD_REGEX = Regex("^(?:solve|diff|integrate|lorentz|ohm|convert|stats|base)\\s+", RegexOption.IGNORE_CASE)

    fun isPoisonedOutput(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 3) return true
        val lower = clean.lowercase()
        return lower == "(no tokens returned)" ||
            lower.startsWith("engine error:") ||
            lower.startsWith("(empty")
    }

    /**
     * Computes a deterministic content-addressed SHA-256 digest of the turn inputs so identical
     * prompts + equations + parent hashes yield identical state hashes on desktop and mobile.
     */
    fun computeDeterministicStateHash(
        userText: String,
        precomputedMathLines: List<String>,
        parentHash: String,
        nexusHash: String
    ): String {
        val canonical = buildString {
            append("v1|")
            append("p=").append(parentHash.trim()).append('|')
            append("n=").append(nexusHash.trim()).append('|')
            append("q=").append(userText.trim().replace(Regex("\\s+"), " ")).append('|')
            append("eq=").append(precomputedMathLines.joinToString(";"))
        }
        return MeshSecurityAndGeo.sha256Hex(canonical, 16)
    }

    /** PRE-MESSAGE evaluation: math pre-solve + handoff context + pre-recursive threshold tuning. */
    fun evaluatePreMessage(
        userText: String,
        spine: PersistentContextSpine,
        nexusHash: String,
        folderSummary: String?,
        meshSummary: String?,
        hardwareTelemetrySummary: String?,
        requestedDepth: Int = 0,
        maxDepth: Int = spine.maxDepth.coerceIn(1, 3)
    ): PreMessageEval {
        val rawMatches = INLINE_MATH_REGEX.findAll(userText)
            .map { it.value.trim() }
            .filter { expr ->
                expr.length >= 3 && (
                    MATH_CMD_REGEX.containsMatchIn(expr) ||
                        (expr.any { it.isDigit() } && MATH_OP_REGEX.containsMatchIn(expr))
                )
            }
            .distinct()
            .take(3)
            .toList()

        val computed = mutableListOf<String>()
        rawMatches.forEach { expr ->
            val res = OfflineMathEngine.evaluate(expr)
            if (!res.isError && res.output.isNotBlank()) {
                computed += "$expr = ${res.output}"
            }
        }

        val boundedDepth = requestedDepth.coerceIn(0, maxDepth)
        val depthCapped = requestedDepth > maxDepth
        val stateHash = computeDeterministicStateHash(
            userText = userText,
            precomputedMathLines = computed,
            parentHash = spine.stateHash,
            nexusHash = nexusHash
        )

        val hasMathCue = computed.isNotEmpty() ||
            Regex("\\b(equation|math|formula|coupling|kuramoto|lorentz|gamma|phase|freq|hz|vector|matrix)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(userText)

        val tempDelta = when {
            computed.isNotEmpty() -> -0.14f
            hasMathCue -> -0.08f
            else -> spine.recommendedTempDelta.coerceIn(-0.18f, 0.12f)
        }
        val minOverlap = when {
            userText.trim().length <= 28 -> 0.25f
            else -> spine.recommendedMinOverlap.coerceIn(0.18f, 0.38f)
        }

        val directive = buildString {
            appendLine("[NEXUS PRE-RECURSIVE HANDOFF CONTEXT]")
            appendLine("- State Hash: #$stateHash (parent=${spine.stateHash.take(8)}, depth=$boundedDepth/$maxDepth)")
            if (computed.isNotEmpty()) {
                appendLine("- Verified Math Truth (DO NOT guess numbers): ${computed.joinToString(" | ")}")
            }
            if (spine.lastHandoffSummary.isNotBlank()) {
                appendLine("- Prior Handoff (${spine.lastRoleUsed}): ${spine.lastHandoffSummary}")
            }
            if (spine.lastEquations.isNotEmpty() && hasMathCue) {
                appendLine("- Active Equations: ${spine.lastEquations.takeLast(3).joinToString(" | ")}")
            }
            appendLine("- Next-Turn Forecast: ${spine.nextTurnForecast}")
            appendLine("- Nexus Hash: #$nexusHash")
            if (!folderSummary.isNullOrBlank()) appendLine("- Authorized Folder: $folderSummary")
            if (!meshSummary.isNullOrBlank()) appendLine("- Mesh State: $meshSummary")
            if (!hardwareTelemetrySummary.isNullOrBlank()) appendLine("- Device Telemetry: $hardwareTelemetrySummary")
            append("Stay grounded in this verified context; do NOT invent unrelated topics or empty replies.")
        }

        val label = buildString {
            append("Pre#${stateHash.take(6)}:")
            if (computed.isNotEmpty()) append("${computed.size}eq") else append("0eq")
            append(" · d$boundedDepth/$maxDepth")
            append(" · ≥${(minOverlap * 100).toInt()}%")
            if (tempDelta != 0f) append(" · ΔT=${String.format("%+.2f", tempDelta)}")
        }

        return PreMessageEval(
            detectedEquations = rawMatches,
            precomputedMathLines = computed,
            contextDirective = directive,
            effectiveTempDelta = tempDelta,
            minEngramOverlap = minOverlap,
            handoffChainLabel = label,
            stateHash = stateHash,
            parentHash = spine.stateHash,
            recursionDepth = boundedDepth,
            depthCapped = depthCapped
        )
    }

    /** DURING-MESSAGE watchdog: detects runaway repetition loops and math anchors mid-stream. */
    fun monitorDuringStream(accumulated: String): DuringStreamStatus {
        val len = accumulated.length
        val anchors = Regex("=|\\b(?:gamma|γ|Hz|sin|cos|sqrt)\\b").findAll(accumulated).count()
        val loop = if (len >= 120) {
            val tail = accumulated.takeLast(40).trim()
            if (tail.length >= 16) {
                val earlier = accumulated.dropLast(40)
                earlier.contains(tail)
            } else false
        } else false

        val note = when {
            loop -> "⚠ Repetition loop detected mid-stream"
            anchors > 0 -> "Live check: $anchors math anchor(s)"
            else -> "Streaming (${len} chars)"
        }
        return DuringStreamStatus(
            tokenChars = len,
            loopDetected = loop,
            detectedMathAnchors = anchors,
            liveNote = note
        )
    }

    /** POST-MESSAGE evaluation: guards persistent memory and forecasts the NEXT turn pre-recursively. */
    fun evaluatePostMessage(
        userText: String,
        assistantText: String,
        roleUsed: String,
        preEval: PreMessageEval,
        duringStatus: DuringStreamStatus,
        prevSpine: PersistentContextSpine,
        nowMs: Long = System.currentTimeMillis()
    ): PostMessageEval {
        if (isPoisonedOutput(assistantText)) {
            val nextSpine = prevSpine.copy(
                rejectedEmptyTurns = prevSpine.rejectedEmptyTurns + 1,
                nextTurnForecast = "Prior reply was empty — retry with lower temp & tighter context.",
                recommendedTempDelta = -0.10f,
                recommendedMinOverlap = 0.28f,
                updatedAtMs = nowMs
            )
            return PostMessageEval(
                isValidOutput = false,
                qualityScore = 0f,
                reason = "Blocked empty/error reply from polluting Engrams & Blackboard",
                nextSpine = nextSpine,
                delta = ContentAddressedDelta(
                    deltaHash = MeshSecurityAndGeo.sha256Hex("reject|${preEval.stateHash}|${prevSpine.rejectedEmptyTurns + 1}", 16),
                    parentHash = prevSpine.stateHash,
                    equationStatus = if (preEval.precomputedMathLines.isNotEmpty()) "pre_verified_no_reply" else "none",
                    engramPatchAllowed = false,
                    handoffSummary = "rejected empty/error reply"
                )
            )
        }

        val uToks = EngramEngine.extractTokens(userText)
        val aToks = EngramEngine.extractTokens(assistantText)
        val overlap = if (uToks.isEmpty() || aToks.isEmpty()) 0.35f else {
            val hits = uToks.count { it in aToks }
            (hits.toFloat() / uToks.size.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        }
        var score = 0.45f + (overlap * 0.35f) + (if (assistantText.length in 24..1800) 0.15f else 0.05f)
        if (duringStatus.loopDetected) score -= 0.35f
        if (preEval.precomputedMathLines.isNotEmpty() && Regex("\\d").containsMatchIn(assistantText)) score += 0.10f
        score = score.coerceIn(0.05f, 1.0f)

        val avgQuality = if (prevSpine.evaluatedTurns == 0) score else {
            (prevSpine.averageQualityScore * 0.72f) + (score * 0.28f)
        }

        val nextEquations = (prevSpine.lastEquations + preEval.precomputedMathLines)
            .distinct()
            .takeLast(6)

        val nextForecast = when {
            duringStatus.loopDetected -> "Loop caught — tighten temp (-0.12) & widen Engram gate (32%)."
            score < 0.45f -> "Low topic alignment — tighten Engram overlap gate to 32%."
            preEval.precomputedMathLines.isNotEmpty() -> "Math chain active (${nextEquations.size} eq) — preserve numeric grounding."
            else -> "Strong alignment (${(score * 100).toInt()}%) — keep handoff chain flowing."
        }
        val nextTempDelta = when {
            duringStatus.loopDetected -> -0.12f
            score < 0.45f -> -0.06f
            abs(prevSpine.recommendedTempDelta) > 0.02f -> prevSpine.recommendedTempDelta * 0.5f
            else -> 0f
        }
        val nextOverlap = when {
            duringStatus.loopDetected || score < 0.45f -> 0.32f
            preEval.precomputedMathLines.isNotEmpty() -> 0.24f
            else -> 0.20f
        }

        val handoffSummary = SharedBlackboard.compress(
            "Q: ${userText.take(64)} → A: ${assistantText.take(96)}",
            160
        )

        val nextStateHash = preEval.stateHash.ifBlank {
            computeDeterministicStateHash(userText, preEval.precomputedMathLines, prevSpine.stateHash, "local")
        }
        val deltaHash = MeshSecurityAndGeo.sha256Hex(
            "commit|$nextStateHash|${prevSpine.stateHash}|$handoffSummary",
            16
        )
        val delta = ContentAddressedDelta(
            deltaHash = deltaHash,
            parentHash = prevSpine.stateHash,
            equationStatus = if (preEval.precomputedMathLines.isNotEmpty()) "${preEval.precomputedMathLines.size} verified" else "none",
            engramPatchAllowed = !duringStatus.loopDetected && score >= 0.45f,
            handoffSummary = handoffSummary
        )

        val nextSpine = prevSpine.copy(
            activeFocus = userText.take(72),
            lastEquations = nextEquations,
            lastHandoffSummary = handoffSummary,
            lastRoleUsed = roleUsed,
            nextTurnForecast = nextForecast,
            recommendedTempDelta = nextTempDelta,
            recommendedMinOverlap = nextOverlap,
            averageQualityScore = avgQuality,
            evaluatedTurns = prevSpine.evaluatedTurns + 1,
            stateHash = nextStateHash,
            parentHash = prevSpine.stateHash,
            recursionDepth = preEval.recursionDepth,
            updatedAtMs = nowMs
        )

        return PostMessageEval(
            isValidOutput = true,
            qualityScore = score,
            reason = "Quality ${(score * 100).toInt()}% · Δ#${deltaHash.take(6)} · $nextForecast",
            nextSpine = nextSpine,
            delta = delta
        )
    }

    fun save(context: Context, spine: PersistentContextSpine) {
        runCatching {
            val eqs = JSONArray().apply { spine.lastEquations.forEach { put(it) } }
            val json = JSONObject().apply {
                put("activeFocus", spine.activeFocus)
                put("lastEquations", eqs)
                put("lastHandoffSummary", spine.lastHandoffSummary)
                put("lastRoleUsed", spine.lastRoleUsed)
                put("nextTurnForecast", spine.nextTurnForecast)
                put("recommendedTempDelta", spine.recommendedTempDelta.toDouble())
                put("recommendedMinOverlap", spine.recommendedMinOverlap.toDouble())
                put("averageQualityScore", spine.averageQualityScore.toDouble())
                put("evaluatedTurns", spine.evaluatedTurns)
                put("rejectedEmptyTurns", spine.rejectedEmptyTurns)
                put("stateHash", spine.stateHash)
                put("parentHash", spine.parentHash)
                put("recursionDepth", spine.recursionDepth)
                put("maxDepth", spine.maxDepth)
                put("updatedAtMs", spine.updatedAtMs)
            }.toString()
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), json, Charsets.UTF_8)
        }
    }

    fun load(context: Context): PersistentContextSpine = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return PersistentContextSpine()
        val o = JSONObject(raw)
        val eqArr = o.optJSONArray("lastEquations") ?: JSONArray()
        val eqs = List(eqArr.length()) { eqArr.optString(it) }.filter { it.isNotBlank() }
        PersistentContextSpine(
            activeFocus = o.optString("activeFocus"),
            lastEquations = eqs,
            lastHandoffSummary = o.optString("lastHandoffSummary"),
            lastRoleUsed = o.optString("lastRoleUsed", "main"),
            nextTurnForecast = o.optString("nextTurnForecast", "Balanced posture — ready."),
            recommendedTempDelta = o.optDouble("recommendedTempDelta", 0.0).toFloat(),
            recommendedMinOverlap = o.optDouble("recommendedMinOverlap", 0.20).toFloat(),
            averageQualityScore = o.optDouble("averageQualityScore", 0.72).toFloat(),
            evaluatedTurns = o.optInt("evaluatedTurns", 0),
            rejectedEmptyTurns = o.optInt("rejectedEmptyTurns", 0),
            stateHash = o.optString("stateHash", "0000000000000000"),
            parentHash = o.optString("parentHash", ""),
            recursionDepth = o.optInt("recursionDepth", 0),
            maxDepth = o.optInt("maxDepth", 2).coerceIn(1, 3),
            updatedAtMs = o.optLong("updatedAtMs", 0L)
        )
    }.getOrDefault(PersistentContextSpine())
}
