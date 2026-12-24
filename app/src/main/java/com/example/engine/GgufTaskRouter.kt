package com.example.engine

import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.data.model.RoutingMode

data class RouteDecision(
    val cleanedPrompt: String,
    val primaryModel: GgufModelEntity?,
    val secondaryCoderModel: GgufModelEntity? = null,
    val isPipeline: Boolean = false,
    val isNcmRecursive: Boolean = false,
    val targetRole: ModelRole,
    val reasonNote: String
)

/**
 * Routes user prompts to the right local GGUF specialist (Main, Coder, Reasoning, Custom, or Reason -> Code pipeline).
 */
object GgufTaskRouter {

    private val coderKeywords = listOf(
        "code", "kotlin", "compose", "android", "html", "css", "javascript", "python",
        "build an app", "create an app", "make an app", "refactor", "bug", "compile",
        "function", "class ", "gradle", "apk", "sql", "regex", "json", "api", "script",
        "component", "screen", "button", "game", "calculator", "todo app", "implement"
    )

    private val reasoningKeywords = listOf(
        "reason", "prove", "proof", "analyze", "architecture", "plan", "tradeoff",
        "compare", "why does", "math", "algorithm", "complexity", "step by step",
        "design a system", "logic", "puzzle", "optimize", "evaluate", "deduce", "recursion"
    )

    fun resolve(
        rawPrompt: String,
        selectedMode: RoutingMode,
        models: List<GgufModelEntity>
    ): RouteDecision {
        val trimmed = rawPrompt.trim()
        val lower = trimmed.lowercase()

        // 1. Check explicit @command overrides first
        when {
            lower.startsWith("@ncm ") || lower.startsWith("@recurse ") -> {
                val cleaned = trimmed.substringAfter(' ').trim()
                return buildNcmRecursiveDecision(cleaned, models, "Explicit @ncm recursive coupling loop")
            }
            lower.startsWith("@pipeline ") || lower.startsWith("@chain ") -> {
                val cleaned = trimmed.substringAfter(' ').trim()
                return buildPipelineDecision(cleaned, models, "Explicit @pipeline command")
            }
            lower.startsWith("@coder ") || lower.startsWith("@code ") -> {
                val cleaned = trimmed.substringAfter(' ').trim()
                return pickForRole(cleaned, ModelRole.CODER, models, "Explicit @coder command")
            }
            lower.startsWith("@reason ") || lower.startsWith("@think ") -> {
                val cleaned = trimmed.substringAfter(' ').trim()
                return pickForRole(cleaned, ModelRole.REASONING, models, "Explicit @reason command")
            }
            lower.startsWith("@main ") -> {
                val cleaned = trimmed.substringAfter(' ').trim()
                return pickForRole(cleaned, ModelRole.MAIN, models, "Explicit @main command")
            }
            trimmed.startsWith("@") -> {
                val tag = trimmed.substringBefore(' ').removePrefix("@").trim()
                val customMatch = models.firstOrNull {
                    it.role == ModelRole.CUSTOM.key && it.customRoleTag.equals(tag, ignoreCase = true)
                }
                if (customMatch != null) {
                    val cleaned = trimmed.substringAfter(' ', missingDelimiterValue = trimmed).trim()
                    return RouteDecision(
                        cleanedPrompt = cleaned,
                        primaryModel = customMatch,
                        targetRole = ModelRole.CUSTOM,
                        reasonNote = "Matched custom slot @$tag"
                    )
                }
            }
        }

        // 2. Follow explicit UI mode selector
        return when (selectedMode) {
            RoutingMode.NCM_LOOP -> buildNcmRecursiveDecision(trimmed, models, "NCM Recursive Coupling Loop")
            RoutingMode.MAIN -> pickForRole(trimmed, ModelRole.MAIN, models, "Selected Main slot")
            RoutingMode.CODER -> pickForRole(trimmed, ModelRole.CODER, models, "Selected Coder slot")
            RoutingMode.REASONING -> pickForRole(trimmed, ModelRole.REASONING, models, "Selected Reasoning slot")
            RoutingMode.PIPELINE -> buildPipelineDecision(trimmed, models, "Reason → Code multi-GGUF chain")
            RoutingMode.AUTO -> {
                val coderScore = coderKeywords.count { lower.contains(it) } + if (trimmed.contains("```")) 2 else 0
                val reasonScore = reasoningKeywords.count { lower.contains(it) }
                when {
                    coderScore > 0 && coderScore >= reasonScore ->
                        pickForRole(trimmed, ModelRole.CODER, models, "Auto-routed to Coder GGUF")
                    reasonScore > 0 ->
                        pickForRole(trimmed, ModelRole.REASONING, models, "Auto-routed to Reasoning GGUF")
                    else ->
                        pickForRole(trimmed, ModelRole.MAIN, models, "Auto-routed to Main GGUF")
                }
            }
        }
    }

    private fun buildNcmRecursiveDecision(
        prompt: String,
        models: List<GgufModelEntity>,
        note: String
    ): RouteDecision {
        val explorer = findModelForRole(ModelRole.MAIN, models)
            ?: findModelForRole(ModelRole.REASONING, models)
            ?: models.firstOrNull()
        val auditor = findModelForRole(ModelRole.REASONING, models)
            ?: findModelForRole(ModelRole.CODER, models)
            ?: explorer
        return RouteDecision(
            cleanedPrompt = prompt,
            primaryModel = explorer,
            secondaryCoderModel = auditor,
            isNcmRecursive = explorer != null,
            targetRole = ModelRole.REASONING,
            reasonNote = note
        )
    }

    private fun buildPipelineDecision(
        prompt: String,
        models: List<GgufModelEntity>,
        note: String
    ): RouteDecision {
        val reasoner = findModelForRole(ModelRole.REASONING, models)
            ?: findModelForRole(ModelRole.MAIN, models)
            ?: models.firstOrNull()
        val coder = findModelForRole(ModelRole.CODER, models)
            ?: findModelForRole(ModelRole.MAIN, models)
            ?: models.firstOrNull()
        return RouteDecision(
            cleanedPrompt = prompt,
            primaryModel = reasoner,
            secondaryCoderModel = coder,
            isPipeline = reasoner != null && coder != null,
            targetRole = ModelRole.REASONING,
            reasonNote = note
        )
    }

    private fun pickForRole(
        prompt: String,
        role: ModelRole,
        models: List<GgufModelEntity>,
        note: String
    ): RouteDecision {
        val exact = findModelForRole(role, models)
        if (exact != null) {
            return RouteDecision(
                cleanedPrompt = prompt,
                primaryModel = exact,
                targetRole = role,
                reasonNote = note
            )
        }
        val fallback = findModelForRole(ModelRole.MAIN, models) ?: models.firstOrNull()
        val fallbackNote = if (fallback != null) {
            "${role.label} slot empty — fell back to ${fallback.displayName}"
        } else {
            "No GGUF models installed"
        }
        return RouteDecision(
            cleanedPrompt = prompt,
            primaryModel = fallback,
            targetRole = role,
            reasonNote = fallbackNote
        )
    }

    fun findModelForRole(role: ModelRole, models: List<GgufModelEntity>): GgufModelEntity? =
        models.firstOrNull { it.role.equals(role.key, ignoreCase = true) }

    /**
     * Extracts optional <think>...</think> reasoning traces from DeepSeek-R1 / QwQ outputs.
     */
    fun splitThinking(raw: String): Pair<String, String> {
        val startIdx = raw.indexOf("<think>")
        if (startIdx == -1) return "" to raw
        val endIdx = raw.indexOf("</think>", startIdx + 7)
        return if (endIdx == -1) {
            val thinking = raw.substring(startIdx + 7).trim()
            thinking to ""
        } else {
            val thinking = raw.substring(startIdx + 7, endIdx).trim()
            val answer = (raw.substring(0, startIdx) + raw.substring(endIdx + 8)).trim()
            thinking to answer
        }
    }
}
