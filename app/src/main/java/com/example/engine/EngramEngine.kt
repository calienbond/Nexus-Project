package com.example.engine

import com.example.data.model.EngramDomain
import com.example.data.model.EngramEntity
import com.example.data.model.ModelRole
import java.util.UUID
import kotlin.math.exp

data class RecalledEngram(
    val engram: EngramEntity,
    val score: Float
)

data class EngramEvolutionUpdate(
    val updatedEngram: EngramEntity,
    val isNew: Boolean
)

/**
 * 100% Offline Evolving Contextual Awareness Engine ("Engrams").
 *
 * - Recalls the most relevant living engrams using token overlap, domain cues, recency decay, and synaptic salience.
 * - Reinforces recalled engrams (Hebbian strengthening) and gently decays dormant ones.
 * - Automatically evolves existing engrams or mints new ones from user preferences, project mutations,
 *   and multi-GGUF interactions, preserving a full evolution timeline per engram.
 */
object EngramEngine {

    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "have", "what", "when",
        "where", "your", "about", "into", "make", "want", "need", "please", "could",
        "would", "should", "build", "create", "just", "like", "some", "more", "then",
        "than", "also", "been", "being", "will", "here", "there", "them", "they"
    )

    private val preferenceSignals = listOf(
        "always ", "prefer ", "i like ", "never use ", "default to ", "my style ",
        "remember that ", "keep in mind ", "offline", "dark mode", "minimalist"
    )

    private val architectureSignals = listOf(
        "architecture", "mvvm", "clean architecture", "room", "jetpack compose",
        "stateflow", "navigation", "webview", "gguf", "pipeline", "recursion", "algorithm"
    )

    fun extractTokens(text: String): Set<String> =
        text.lowercase()
            .replace(Regex("[^a-z0-9_+#.-]+"), " ")
            .split(' ')
            .asSequence()
            .map { it.trim('.', '-', '_') }
            .filter { it.length >= 3 && it !in stopWords }
            .take(24)
            .toSet()

    fun recallRelevant(
        query: String,
        activeProjectName: String?,
        allEngrams: List<EngramEntity>,
        maxCount: Int = 4,
        minOverlap: Float = 0.20f,
        nowMs: Long = System.currentTimeMillis()
    ): List<RecalledEngram> {
        if (allEngrams.isEmpty()) return emptyList()
        val queryTokens = extractTokens(query + " " + (activeProjectName ?: ""))

        return allEngrams
            .filter { !it.summary.contains("(No tokens returned)", ignoreCase = true) && it.summary.isNotBlank() }
            .mapNotNull { engram ->
                val engramTokens = extractTokens("${engram.title} ${engram.summary} ${engram.keywords}")
                val overlap = if (queryTokens.isEmpty() || engramTokens.isEmpty()) {
                    0f
                } else {
                    val hits = queryTokens.count { q ->
                        engramTokens.any { e -> e == q || (q.length >= 4 && (e.contains(q) || q.contains(e))) }
                    }
                    (hits.toFloat() / queryTokens.size.coerceAtLeast(1).toFloat()).coerceAtMost(1f)
                }

                // Non-pinned engrams MUST actually overlap the current prompt — prevents unrelated memory leak (e.g. cosmology in photo chat)
                if (!engram.isPinned && overlap < minOverlap) return@mapNotNull null

                val hoursSinceActive = ((nowMs - engram.lastActivatedAt).coerceAtLeast(0L)) / 3_600_000f
                val recencyBoost = exp(-hoursSinceActive / 72f) // smooth 3-day half-life
                val pinnedBoost = if (engram.isPinned) 0.45f else 0f
                val totalScore = (overlap * 0.55f) + (engram.salience * 0.25f) + (recencyBoost * 0.15f) + pinnedBoost

                RecalledEngram(engram = engram, score = totalScore)
            }
            .sortedByDescending { it.score }
            .take(maxCount)
    }

    fun buildContextBlock(
        baseSystemPrompt: String,
        recalled: List<RecalledEngram>,
        activeProjectSummary: String?
    ): String {
        if (recalled.isEmpty() && activeProjectSummary.isNullOrBlank()) return baseSystemPrompt
        return buildString {
            appendLine(baseSystemPrompt.trim())
            appendLine()
            appendLine("[EVOLVING LOCAL CONTEXT ENGRAMS — ACTIVE MEMORY STATE]")
            if (!activeProjectSummary.isNullOrBlank()) {
                appendLine("- Active Workspace: $activeProjectSummary")
            }
            recalled.forEach { (engram, _) ->
                val dom = EngramDomain.fromKey(engram.domain).label
                appendLine("- [$dom · v${engram.evolutionCount}] ${engram.title}: ${engram.summary}")
            }
            append("Use these evolving memory states naturally to stay context-aware across turns and models.")
        }
    }

    fun reinforceOnRecall(engram: EngramEntity, nowMs: Long = System.currentTimeMillis()): EngramEntity {
        val boosted = (engram.salience + 0.06f).coerceIn(0.15f, 1.0f)
        return engram.copy(
            salience = if (engram.isPinned) 1.0f else boosted,
            lastActivatedAt = nowMs
        )
    }

    /**
     * Deterministic, zero-latency offline state evolution after every user/GGUF interaction.
     */
    fun evolveFromInteraction(
        userPrompt: String,
        assistantReply: String,
        roleUsed: ModelRole,
        existingEngrams: List<EngramEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): EngramEvolutionUpdate? {
        val cleanPrompt = userPrompt
            .replace(Regex("^@(coder|code|reason|think|main|pipeline|chain)\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleanPrompt.length < 12) return null
        if (RecursiveTurnPipeline.isPoisonedOutput(assistantReply)) return null

        val lower = cleanPrompt.lowercase()
        val domain = when {
            preferenceSignals.any { lower.contains(it) } -> EngramDomain.USER_PREF
            architectureSignals.any { lower.contains(it) } -> EngramDomain.ARCHITECTURE
            roleUsed == ModelRole.CODER -> EngramDomain.CODE_PATTERN
            roleUsed == ModelRole.REASONING -> EngramDomain.REASONING_INSIGHT
            else -> EngramDomain.EVOLVING_GOAL
        }

        val promptTokens = extractTokens(cleanPrompt)
        if (promptTokens.isEmpty()) return null

        // Check if an existing engram in the same domain shares strong conceptual overlap -> EVOLVE it!
        val match = existingEngrams
            .filter { it.domain == domain.key }
            .maxByOrNull { candidate ->
                val candTokens = extractTokens("${candidate.title} ${candidate.keywords}")
                promptTokens.count { it in candTokens }
            }
            ?.takeIf { candidate ->
                val candTokens = extractTokens("${candidate.title} ${candidate.keywords}")
                promptTokens.count { it in candTokens } >= 2
            }

        val distilledSnippet = buildDistilledState(cleanPrompt, assistantReply)
        val mergedKeywords = ((match?.keywords?.split(',')?.map { it.trim() } ?: emptyList()) + promptTokens)
            .filter { it.isNotBlank() }
            .distinct()
            .take(14)
            .joinToString(", ")

        return if (match != null) {
            val prevSnapshot = "v${match.evolutionCount}: ${match.summary}"
            val nextHistory = (match.stateHistory.lines().filter { it.isNotBlank() } + prevSnapshot)
                .takeLast(6)
                .joinToString("\n")
            val evolved = match.copy(
                summary = distilledSnippet,
                keywords = mergedKeywords,
                salience = (match.salience + 0.10f).coerceAtMost(1.0f),
                evolutionCount = match.evolutionCount + 1,
                sourceRole = roleUsed.key,
                stateHistory = nextHistory,
                lastActivatedAt = nowMs,
                updatedAt = nowMs
            )
            EngramEvolutionUpdate(updatedEngram = evolved, isNew = false)
        } else {
            val title = buildEngramTitle(domain, cleanPrompt)
            val created = EngramEntity(
                id = UUID.randomUUID().toString(),
                title = title,
                summary = distilledSnippet,
                domain = domain.key,
                keywords = mergedKeywords,
                salience = if (domain == EngramDomain.USER_PREF) 0.85f else 0.65f,
                evolutionCount = 1,
                sourceRole = roleUsed.key,
                stateHistory = "",
                isPinned = domain == EngramDomain.USER_PREF,
                createdAt = nowMs,
                lastActivatedAt = nowMs,
                updatedAt = nowMs
            )
            EngramEvolutionUpdate(updatedEngram = created, isNew = true)
        }
    }

    /**
     * Evolves or creates an App State engram whenever an App Forge project is forged or mutated.
     */
    fun evolveProjectStateEngram(
        projectName: String,
        targetLabel: String,
        latestChange: String,
        existingEngrams: List<EngramEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): EngramEvolutionUpdate {
        val targetTitle = "App: $projectName"
        val existing = existingEngrams.firstOrNull {
            it.domain == EngramDomain.PROJECT_STATE.key && it.title.equals(targetTitle, ignoreCase = true)
        }
        val summary = "$targetLabel — $latestChange".take(240)
        val keywords = (extractTokens("$projectName $targetLabel $latestChange") + projectName.lowercase())
            .distinct()
            .take(12)
            .joinToString(", ")

        return if (existing != null) {
            val prev = "v${existing.evolutionCount}: ${existing.summary}"
            val history = (existing.stateHistory.lines().filter { it.isNotBlank() } + prev)
                .takeLast(6)
                .joinToString("\n")
            EngramEvolutionUpdate(
                updatedEngram = existing.copy(
                    summary = summary,
                    keywords = keywords,
                    salience = (existing.salience + 0.12f).coerceAtMost(1.0f),
                    evolutionCount = existing.evolutionCount + 1,
                    sourceRole = ModelRole.CODER.key,
                    stateHistory = history,
                    lastActivatedAt = nowMs,
                    updatedAt = nowMs
                ),
                isNew = false
            )
        } else {
            EngramEvolutionUpdate(
                updatedEngram = EngramEntity(
                    id = UUID.randomUUID().toString(),
                    title = targetTitle,
                    summary = summary,
                    domain = EngramDomain.PROJECT_STATE.key,
                    keywords = keywords,
                    salience = 0.80f,
                    evolutionCount = 1,
                    sourceRole = ModelRole.CODER.key,
                    createdAt = nowMs,
                    lastActivatedAt = nowMs,
                    updatedAt = nowMs
                ),
                isNew = true
            )
        }
    }

    /**
     * Builds a consolidation prompt so the user's Reasoning/Main GGUF can synthesize a deeper engram offline.
     */
    fun buildConsolidationPrompt(recentContext: String, existingEngrams: List<EngramEntity>): String = buildString {
        appendLine("You are an offline memory consolidation engine.")
        appendLine("Distill ONE high-signal evolving contextual engram from the recent interaction below.")
        appendLine("Reply strictly in 3 lines:")
        appendLine("TITLE: <short 3-5 word memory title>")
        appendLine("DOMAIN: <USER_PREF|PROJECT_STATE|ARCHITECTURE|CODE_PATTERN|REASONING_INSIGHT|EVOLVING_GOAL>")
        appendLine("STATE: <1-2 crisp sentences capturing the evolved context state, decisions, or preferences>")
        if (existingEngrams.isNotEmpty()) {
            appendLine()
            appendLine("Existing engrams:")
            existingEngrams.take(5).forEach {
                appendLine("- ${it.title}: ${it.summary}")
            }
        }
        appendLine()
        appendLine("Recent activity:")
        append(recentContext.take(1800))
    }

    fun parseConsolidatedEngram(rawOutput: String, sourceRole: ModelRole): EngramEntity? {
        val cleaned = GgufTaskRouter.splitThinking(rawOutput).second.ifBlank { rawOutput }
        val title = Regex("TITLE:\\s*(.+)", RegexOption.IGNORE_CASE).find(cleaned)?.groupValues?.get(1)?.trim()
        val domainKey = Regex("DOMAIN:\\s*([A-Z_]+)", RegexOption.IGNORE_CASE).find(cleaned)?.groupValues?.get(1)?.trim()?.uppercase()
        val state = Regex("STATE:\\s*([\\s\\S]+)", RegexOption.IGNORE_CASE).find(cleaned)?.groupValues?.get(1)?.trim()?.take(280)

        val finalState = state?.takeIf { it.isNotBlank() } ?: cleaned.trim().take(240)
        if (finalState.isBlank()) return null
        val domain = EngramDomain.fromKey(domainKey ?: EngramDomain.REASONING_INSIGHT.key)
        val finalTitle = title?.take(48)?.ifBlank { null } ?: buildEngramTitle(domain, finalState)

        return EngramEntity(
            id = UUID.randomUUID().toString(),
            title = finalTitle,
            summary = finalState,
            domain = domain.key,
            keywords = extractTokens("$finalTitle $finalState").take(12).joinToString(", "),
            salience = 0.88f,
            evolutionCount = 1,
            sourceRole = sourceRole.key
        )
    }

    private fun buildEngramTitle(domain: EngramDomain, prompt: String): String {
        val words = prompt.replace(Regex("[^a-zA-Z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .take(5)
            .joinToString(" ")
        return words.ifBlank { domain.label }
            .replaceFirstChar { it.uppercase() }
    }

    private fun buildDistilledState(prompt: String, reply: String): String {
        val cleanReply = reply
            .replace(Regex("```[\\s\\S]*?```"), "[code]")
            .replace(Regex("\\s+"), " ")
            .trim()
        val p = prompt.replace(Regex("\\s+"), " ").trim().take(120)
        val r = cleanReply.take(110)
        return if (r.isNotBlank()) "Focus: $p → Outcome: $r" else p
    }
}
