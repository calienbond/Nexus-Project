package com.example.engine

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * One-tap pre-tuned configuration presets for every specialist slot in Nexus Project.
 * Updates only sampling/context/thread config in Room (never modifies .gguf binary weights).
 */
data class RoleTuningPreset(
    val id: String,
    val label: String,
    val roleKey: String,
    val descriptor: String,
    val temperature: Float,
    val topP: Float,
    val repeatPenalty: Float,
    val contextLength: Int,
    val maxTokens: Int,
    val threads: Int
)

object RolePresetCatalog {
    val presets: List<RoleTuningPreset> = listOf(
        RoleTuningPreset(
            id = "preset_main",
            label = "Main",
            roleKey = "main",
            descriptor = "Balanced everyday chat & orchestration (T=0.55, ctx 1536, 3t).",
            temperature = 0.55f,
            topP = 0.90f,
            repeatPenalty = 1.10f,
            contextLength = 1536,
            maxTokens = 512,
            threads = 3
        ),
        RoleTuningPreset(
            id = "preset_handler",
            label = "Handler",
            roleKey = "main",
            descriptor = "Ultra-fast routing for 360M–0.5B GGUFs (T=0.35, ctx 768, max 256).",
            temperature = 0.35f,
            topP = 0.85f,
            repeatPenalty = 1.10f,
            contextLength = 768,
            maxTokens = 256,
            threads = 3
        ),
        RoleTuningPreset(
            id = "preset_coder",
            label = "Coder",
            roleKey = "coder",
            descriptor = "Low-drift syntax focus for Kotlin/JS/Swift (T=0.25, rp 1.12, ctx 2048).",
            temperature = 0.25f,
            topP = 0.88f,
            repeatPenalty = 1.12f,
            contextLength = 2048,
            maxTokens = 768,
            threads = 4
        ),
        RoleTuningPreset(
            id = "preset_reasoning",
            label = "Reasoner",
            roleKey = "reasoning",
            descriptor = "Structured multi-step logic & math grounding (T=0.40, ctx 2048, max 768).",
            temperature = 0.40f,
            topP = 0.92f,
            repeatPenalty = 1.11f,
            contextLength = 2048,
            maxTokens = 768,
            threads = 4
        ),
        RoleTuningPreset(
            id = "preset_large_4b",
            label = "Large 3B/4B",
            roleKey = "main",
            descriptor = "Mobile RAM-safe profile for 3B–4B & abliterated GGUFs (ctx 768, max 320, rp 1.14, 3t).",
            temperature = 0.45f,
            topP = 0.88f,
            repeatPenalty = 1.14f,
            contextLength = 768,
            maxTokens = 320,
            threads = 3
        )
    )
}

/**
 * Editable on-device tuning equations evaluated deterministically via OfflineMathEngine.
 * Supported variables:
 *   ramPressure (0..1), thermalScale (0.38..1.0), avgTokPerSec (>=0),
 *   coherence (0..1), loopDetected (0 or 1), modelSizeMb (>=0)
 */
data class CustomTuningEquations(
    val enabled: Boolean = false,
    val temperatureExpr: String = "0.55 - 0.15*ramPressure - 0.10*loopDetected",
    val repeatPenaltyExpr: String = "1.10 + 0.06*loopDetected + 0.04*(1-coherence)",
    val maxTokensExpr: String = "512 * thermalScale * (1 - 0.35*ramPressure)"
)

data class EvaluatedTuningEquations(
    val temperature: Float,
    val repeatPenalty: Float,
    val maxTokens: Int,
    val errorNote: String? = null
)

object CustomEquationTuner {

    private const val STORE_FILE = "custom_tuning_equations.json"

    fun substituteVars(expr: String, vars: Map<String, Float>): String {
        var out = expr
        // Replace longest keys first to avoid partial substring collisions
        vars.entries.sortedByDescending { it.key.length }.forEach { (name, value) ->
            val formatted = String.format(Locale.US, "%.4f", value)
            out = out.replace(Regex("\\b${Regex.escape(name)}\\b"), formatted)
        }
        return out
    }

    fun evaluate(
        eq: CustomTuningEquations,
        ramPressure: Float,
        thermalLevel: ThermalLevel,
        avgTokPerSec: Float,
        coherence: Float,
        loopDetected: Boolean,
        modelSizeMb: Long,
        allowExtendedResponses: Boolean = false,
        rawUncappedStreaming: Boolean = false
    ): EvaluatedTuningEquations {
        val thermalScale = when (thermalLevel) {
            ThermalLevel.NORMAL -> 1.0f
            ThermalLevel.WARM -> 0.85f
            ThermalLevel.THROTTLED -> 0.62f
            ThermalLevel.CRITICAL -> 0.38f
        }
        val vars = mapOf(
            "ramPressure" to ramPressure.coerceIn(0f, 1f),
            "thermalScale" to thermalScale,
            "avgTokPerSec" to avgTokPerSec.coerceAtLeast(0f),
            "coherence" to coherence.coerceIn(0f, 1f),
            "loopDetected" to if (loopDetected) 1f else 0f,
            "modelSizeMb" to modelSizeMb.coerceAtLeast(0L).toFloat()
        )
        val errors = mutableListOf<String>()

        fun evalField(raw: String, fallback: Float, min: Float, max: Float, label: String): Float {
            if (raw.isBlank()) return fallback
            val sub = substituteVars(raw, vars)
            val res = OfflineMathEngine.evaluate(sub)
            if (res.isError) {
                errors += "$label invalid"
                return fallback
            }
            val parsed = res.output.replace(",", "").toFloatOrNull()
            if (parsed == null || parsed.isNaN() || parsed.isInfinite()) {
                errors += "$label NaN"
                return fallback
            }
            return parsed.coerceIn(min, max)
        }

        val temp = evalField(eq.temperatureExpr, 0.55f, 0.10f, 1.35f, "temp")
        val rp = evalField(eq.repeatPenaltyExpr, 1.10f, 1.02f, 1.30f, "repeat_penalty")
        val maxTokCeiling = when {
            rawUncappedStreaming -> Float.MAX_VALUE
            allowExtendedResponses -> 4096f
            else -> 2048f
        }
        val maxTok = if (rawUncappedStreaming && eq.maxTokensExpr.isBlank()) {
            OptInPipelineEngine.RAW_UNCAPPED_OUTPUT_SENTINEL
        } else {
            evalField(eq.maxTokensExpr, 512f, 128f, maxTokCeiling, "max_tokens").toInt()
        }

        return EvaluatedTuningEquations(
            temperature = temp,
            repeatPenalty = rp,
            maxTokens = maxTok,
            errorNote = if (errors.isEmpty()) null else "Check formula: ${errors.joinToString(", ")}"
        )
    }

    fun save(context: Context, eq: CustomTuningEquations) {
        runCatching {
            val json = JSONObject().apply {
                put("enabled", eq.enabled)
                put("temperatureExpr", eq.temperatureExpr)
                put("repeatPenaltyExpr", eq.repeatPenaltyExpr)
                put("maxTokensExpr", eq.maxTokensExpr)
            }.toString()
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), json, Charsets.UTF_8)
        }
    }

    fun load(context: Context): CustomTuningEquations = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return CustomTuningEquations()
        val o = JSONObject(raw)
        CustomTuningEquations(
            enabled = o.optBoolean("enabled", false),
            temperatureExpr = o.optString("temperatureExpr", CustomTuningEquations().temperatureExpr),
            repeatPenaltyExpr = o.optString("repeatPenaltyExpr", CustomTuningEquations().repeatPenaltyExpr),
            maxTokensExpr = o.optString("maxTokensExpr", CustomTuningEquations().maxTokensExpr)
        )
    }.getOrDefault(CustomTuningEquations())
}
