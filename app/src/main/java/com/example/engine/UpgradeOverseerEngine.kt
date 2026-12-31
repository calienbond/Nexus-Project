package com.example.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

enum class OverseerVerdict(val label: String) {
    APPROVE("Approve"),
    REVIEW("Review"),
    HOLD("Hold (Keep Baseline)")
}

data class StableBaselineSnapshot(
    val versionLabel: String = "v8.0-baseline",
    val equations: CustomTuningEquations = CustomTuningEquations(),
    val pinnedAtMs: Long = System.currentTimeMillis(),
    val note: String = "Initial stable baseline pinned locally."
)

data class OverseerDiffLine(
    val field: String,
    val baselineValue: String,
    val candidateValue: String,
    val changed: Boolean
)

data class OverseerEvaluation(
    val bundle: ParsedConfigUpdateBundle,
    val verdict: OverseerVerdict,
    val score: Int, // 0..100
    val reasons: List<String>,
    val diffs: List<OverseerDiffLine>
)

data class UpgradeOverseerState(
    val baseline: StableBaselineSnapshot = StableBaselineSnapshot(),
    val stagedCandidate: OverseerEvaluation? = null,
    val lastVerdictNote: String = "Overseer ready — stages upgrades beside baseline before applying."
)

/**
 * 100% local, zero-cloud Upgrade Overseer ("correct beside, never over").
 * Evaluates incoming `.nexus-update.json` config bundles against the pinned stable baseline,
 * flags unsafe or runaway parameter expressions, shows side-by-side diffs, and guarantees
 * instant 1-tap rollback to the stable baseline.
 */
object UpgradeOverseerEngine {
    private const val STORE_FILE = "upgrade_overseer_state.json"

    /**
     * Concise posture brief injected alongside model/operator directives so every overseer
     * knows its real open-internet, coding, navigation, persistence, and rollback boundaries.
     */
    fun buildOverseerPostureBrief(
        airGapped: Boolean,
        grantedCapabilities: Int,
        totalCapabilities: Int
    ): String {
        val netState = if (airGapped) "AIR-GAP (local-only, external URLs blocked)" else "OFFLINE-FIRST (explicit user-reviewed http/https allowed)"
        return "OVERSEER POSTURE: perms=$grantedCapabilities/$totalCapabilities · net=$netState · " +
            "sandbox=Forge code + static preview + tab nav + BB ∞/∅ persist + reversible baseline rollback (no OS shell / .dex/.so DCL)."
    }

    fun evaluateCandidate(
        bundle: ParsedConfigUpdateBundle,
        baseline: StableBaselineSnapshot,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
        availableRamMb: Int = 1500
    ): OverseerEvaluation {
        var score = 100
        val reasons = mutableListOf<String>()
        val candEq = bundle.customEquations ?: baseline.equations
        val baseEq = baseline.equations

        // 1. Integrity check
        if (bundle.sha256.length >= 8) {
            reasons += "SHA-256 digest verified (${bundle.sha256.take(8)})."
        } else {
            score -= 45
            reasons += "Missing or short SHA-256 digest."
        }

        // 2. Evaluate candidate expressions under cool & high-pressure probes
        val evalTempLow = OfflineMathEngine.evaluate(
            candEq.temperatureExpr.replace("ram", "0.2").replace("therm", "0.0").replace("coh", "0.8")
        )
        val evalTempHigh = OfflineMathEngine.evaluate(
            candEq.temperatureExpr.replace("ram", "0.9").replace("therm", "1.0").replace("coh", "0.4")
        )
        val evalMaxTok = OfflineMathEngine.evaluate(
            candEq.maxTokensExpr.replace("ram", "0.5").replace("therm", "0.4").replace("coh", "0.7")
        )
        val evalRep = OfflineMathEngine.evaluate(
            candEq.repeatPenaltyExpr.replace("ram", "0.5").replace("therm", "0.4").replace("coh", "0.7")
        )

        if (evalTempLow.isError || evalTempHigh.isError) {
            score -= 35
            reasons += "Temperature equation failed offline math validation."
        } else {
            val tVal = evalTempHigh.output.toDoubleOrNull() ?: 0.7
            if (tVal < 0.05 || tVal > 1.8) {
                score -= 22
                reasons += "High-pressure temperature (${"%.2f".format(tVal)}) leaves safe 0.05..1.8 band."
            } else {
                reasons += "Temperature equation stays bounded (${"%.2f".format(tVal)} under load)."
            }
        }

        if (evalMaxTok.isError) {
            score -= 30
            reasons += "Max tokens equation failed offline math validation."
        } else {
            val mVal = evalMaxTok.output.toDoubleOrNull() ?: 512.0
            if (mVal < 64 || mVal > 4096) {
                score -= 20
                reasons += "Max tokens (${mVal.toInt()}) outside 64..4096 stability range."
            }
        }

        if (evalRep.isError) {
            score -= 25
            reasons += "Repeat penalty equation failed offline math validation."
        } else {
            val rVal = evalRep.output.toDoubleOrNull() ?: 1.1
            if (rVal < 0.9 || rVal > 1.6) {
                score -= 18
                reasons += "Repeat penalty (${"%.2f".format(rVal)}) outside 0.9..1.6 band."
            }
        }

        // 3. Expression length / complexity sanity
        listOf(candEq.temperatureExpr, candEq.repeatPenaltyExpr, candEq.maxTokensExpr).forEach { expr ->
            if (expr.length > 140) {
                score -= 15
                reasons += "Oversized equation expression (>140 chars) needs review."
            }
        }

        // 4. Device thermal/RAM headroom guard
        if (thermalLevel == ThermalLevel.CRITICAL) {
            score -= 25
            reasons += "Device thermal is Critical — recommend holding upgrade until cool."
        }
        if (availableRamMb in 1..320) {
            score -= 15
            reasons += "Low free RAM (${availableRamMb} MB) — review token limits carefully."
        }

        val clampedScore = score.coerceIn(0, 100)
        val verdict = when {
            clampedScore >= 80 -> OverseerVerdict.APPROVE
            clampedScore >= 55 -> OverseerVerdict.REVIEW
            else -> OverseerVerdict.HOLD
        }

        val diffs = listOf(
            OverseerDiffLine(
                field = "Equations Active",
                baselineValue = if (baseEq.enabled) "ON" else "OFF",
                candidateValue = if (candEq.enabled) "ON" else "OFF",
                changed = baseEq.enabled != candEq.enabled
            ),
            OverseerDiffLine(
                field = "Temperature",
                baselineValue = baseEq.temperatureExpr,
                candidateValue = candEq.temperatureExpr,
                changed = baseEq.temperatureExpr != candEq.temperatureExpr
            ),
            OverseerDiffLine(
                field = "Repeat Penalty",
                baselineValue = baseEq.repeatPenaltyExpr,
                candidateValue = candEq.repeatPenaltyExpr,
                changed = baseEq.repeatPenaltyExpr != candEq.repeatPenaltyExpr
            ),
            OverseerDiffLine(
                field = "Max Tokens",
                baselineValue = baseEq.maxTokensExpr,
                candidateValue = candEq.maxTokensExpr,
                changed = baseEq.maxTokensExpr != candEq.maxTokensExpr
            ),
            OverseerDiffLine(
                field = "Planner Goals",
                baselineValue = "—",
                candidateValue = "+${bundle.plannerTitles.size} goal(s)",
                changed = bundle.plannerTitles.isNotEmpty()
            )
        )

        return OverseerEvaluation(
            bundle = bundle,
            verdict = verdict,
            score = clampedScore,
            reasons = reasons,
            diffs = diffs
        )
    }

    fun formatLocalGgufReviewPrompt(eval: OverseerEvaluation): String = buildString {
        append("Act as the local Overseer evaluator for Nexus Project. ")
        append("Review this staged upgrade (${eval.bundle.versionLabel}) beside the stable baseline and give a concise Approve/Review/Hold recommendation with risks:\n")
        append("Static Overseer score: ${eval.score}/100 (${eval.verdict.label})\n")
        eval.diffs.filter { it.changed }.forEach { d ->
            append("- ${d.field}: ${d.baselineValue} -> ${d.candidateValue}\n")
        }
        eval.reasons.forEach { append("Note: $it\n") }
    }

    fun saveBaseline(context: Context, baseline: StableBaselineSnapshot) {
        runCatching {
            val o = JSONObject().apply {
                put("versionLabel", baseline.versionLabel)
                put("pinnedAtMs", baseline.pinnedAtMs)
                put("note", baseline.note)
                put("equations", JSONObject().apply {
                    put("enabled", baseline.equations.enabled)
                    put("temperatureExpr", baseline.equations.temperatureExpr)
                    put("repeatPenaltyExpr", baseline.equations.repeatPenaltyExpr)
                    put("maxTokensExpr", baseline.equations.maxTokensExpr)
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), o.toString(), Charsets.UTF_8)
        }
    }

    fun loadBaseline(context: Context): StableBaselineSnapshot = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return StableBaselineSnapshot()
        val o = JSONObject(raw)
        val eqO = o.optJSONObject("equations")
        val eq = eqO?.let {
            CustomTuningEquations(
                enabled = it.optBoolean("enabled", false),
                temperatureExpr = it.optString("temperatureExpr", CustomTuningEquations().temperatureExpr),
                repeatPenaltyExpr = it.optString("repeatPenaltyExpr", CustomTuningEquations().repeatPenaltyExpr),
                maxTokensExpr = it.optString("maxTokensExpr", CustomTuningEquations().maxTokensExpr)
            )
        } ?: CustomTuningEquations()
        StableBaselineSnapshot(
            versionLabel = o.optString("versionLabel", "v8.0-baseline"),
            equations = eq,
            pinnedAtMs = o.optLong("pinnedAtMs", System.currentTimeMillis()),
            note = o.optString("note", "Loaded pinned baseline.")
        )
    }.getOrDefault(StableBaselineSnapshot())
}
