package com.example.forge

import kotlin.math.roundToInt

enum class RepoQuantLevel(
    val label: String,
    val subtitle: String,
    val activeFileBudget: Int,
    val repoMapBudget: Int
) {
    Q8_FULL("Q8 Full", "High-fidelity target + shell", 3200, 1200),
    Q4_CYLINDER("Q4 Cylinder", "Core shell + matched ring", 2000, 900),
    Q2_SKELETON("Q2 Skeleton", "Dense symbol quant only", 1100, 650)
}

data class ToroidalSliceConfig(
    val quantLevel: RepoQuantLevel = RepoQuantLevel.Q4_CYLINDER,
    val chopAppleTops: Boolean = true,
    val toroidRepostEnabled: Boolean = true,
    val maxRingSlots: Int = 4
)

data class ToroidalRingEntry(
    val passNumber: Int,
    val promptDigest: String,
    val quantizedPlan: String,
    val touchedFiles: List<String>,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ToroidalRingState(
    val entries: List<ToroidalRingEntry> = emptyList(),
    val lapCount: Int = 0,
    val repostAnchor: String = "",
    val lastRawChars: Int = 0,
    val lastPackedChars: Int = 0,
    val lastChoppedTopChars: Int = 0,
    val lastQuantizedReasonChars: Int = 0
) {
    val savingsPercent: Int
        get() = if (lastRawChars > 0) {
            (((lastRawChars - lastPackedChars).coerceAtLeast(0).toFloat() / lastRawChars.toFloat()) * 100f).roundToInt()
        } else 0
}

data class PackedRepoContext(
    val activeFileSlice: String,
    val quantizedRepoMap: String,
    val toroidRepostBlock: String,
    val rawChars: Int,
    val packedChars: Int,
    val choppedTopChars: Int,
    val estimatedTokens: Int
)

/**
 * Pure-Kotlin Repo Quantizer, Verbal Cylinder Slicer, Apple-Top Chopper, and Toroidal Context Ring.
 *
 * - Apple-Top Chopper: prunes noisy attention-sink preambles (import blocks, license caps, verbal filler).
 * - Cylinder Slicer: keeps the outer API shell (package/classes/signatures) while coring unrelated function
 *   bodies and preserving only the high-relevance inner ring for the active request.
 * - Toroidal Ring & Repost: wraps prior Forge passes around a circular ring buffer and re-injects folded
 *   invariants into the front of the next GGUF pass when the ring completes a lap.
 */
object ToroidalRepoSlicer {

    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "into", "your", "have", "make",
        "add", "fix", "update", "change", "edit", "file", "code", "app", "please", "want", "need"
    )

    private val verbalTopFiller = listOf(
        Regex("^(?i)(sure|certainly|absolutely|great|okay|ok|here is|here's|let's|let us|i will|i'll)[^\\n]*\\n+"),
        Regex("^(?i)(step-by-step|first,? let's|to accomplish this|in order to)[^\\n]*\\n+")
    )

    fun extractKeywords(prompt: String): Set<String> =
        prompt.lowercase()
            .split(Regex("[^a-z0-9_]+"))
            .filter { it.length >= 3 && it !in stopWords }
            .toSet()

    /**
     * Chops noisy top/bottom caps: license headers, massive import stanzas, and trailing boilerplate.
     */
    fun chopAppleTop(code: String, filePath: String): Pair<String, Int> {
        if (code.isBlank()) return "" to 0
        val rawLen = code.length
        val lines = code.lines()
        val out = mutableListOf<String>()

        var idx = 0
        // 1. Chop leading license / header comment block
        while (idx < lines.size && lines[idx].trim().isEmpty()) idx++
        if (idx < lines.size && lines[idx].trim().startsWith("/*")) {
            val start = idx
            while (idx < lines.size && !lines[idx].contains("*/")) idx++
            if (idx < lines.size) idx++
            if (idx - start >= 3) {
                out.add("// [TOP-CAP CHOPPED: ${idx - start} header lines]")
            }
        }

        // 2. Preserve package declaration if Kotlin/Java, then collapse import stanza
        var importCount = 0
        var importsFlushed = false
        while (idx < lines.size) {
            val trimmed = lines[idx].trim()
            when {
                trimmed.startsWith("package ") -> {
                    out.add(lines[idx])
                    idx++
                }
                trimmed.startsWith("import ") -> {
                    importCount++
                    idx++
                }
                trimmed.isEmpty() && importCount > 0 && !importsFlushed -> {
                    idx++
                }
                else -> {
                    if (importCount > 0 && !importsFlushed) {
                        out.add("// [TOP-CAP CHOPPED: $importCount imports in ${filePath.substringAfterLast('/')}]")
                        importsFlushed = true
                    }
                    out.add(lines[idx])
                    idx++
                }
            }
        }
        if (importCount > 0 && !importsFlushed) {
            out.add("// [TOP-CAP CHOPPED: $importCount imports]")
        }

        // 3. Chop trailing blank/comment tail cap
        while (out.isNotEmpty() && (out.last().isBlank() || out.last().trim().startsWith("//"))) {
            out.removeAt(out.lastIndex)
        }

        val result = out.joinToString("\n").trim()
        val saved = (rawLen - result.length).coerceAtLeast(0)
        return result to saved
    }

    /**
     * Slices a source file cylindrically: retains outer API shell (declarations/signatures)
     * and expands only the high-relevance inner ring matching the prompt keywords.
     */
    fun sliceCylinder(
        code: String,
        filePath: String,
        promptKeywords: Set<String>,
        config: ToroidalSliceConfig
    ): Pair<String, Int> {
        val (baseCode, topSaved) = if (config.chopAppleTops) {
            chopAppleTop(code, filePath)
        } else {
            code to 0
        }

        val budget = config.quantLevel.activeFileBudget
        if (config.quantLevel == RepoQuantLevel.Q8_FULL && baseCode.length <= budget) {
            return baseCode to topSaved
        }

        val lines = baseCode.lines()
        if (config.quantLevel == RepoQuantLevel.Q2_SKELETON) {
            val skeleton = extractSymbolSkeleton(lines, promptKeywords, budget)
            return skeleton to topSaved
        }

        // Split into top-level brace blocks to form cylindrical rings
        val blocks = splitIntoBlocks(lines)
        if (blocks.size <= 1) {
            return baseCode.take(budget) to topSaved
        }

        // Score every block by keyword density
        val scored = blocks.mapIndexed { i, block ->
            val lower = block.lowercase()
            val hits = promptKeywords.count { kw -> lower.contains(kw) }
            Triple(i, block, hits)
        }

        val topBlockIndices = scored
            .sortedByDescending { it.third }
            .take(3)
            .filter { it.third > 0 }
            .map { it.first }
            .toSet()
            .ifEmpty { setOf(0, blocks.lastIndex) }

        val sb = StringBuilder()
        for ((index, block, _) in scored) {
            if (sb.length >= budget) break
            if (index in topBlockIndices) {
                val remaining = (budget - sb.length).coerceAtLeast(180)
                sb.appendLine(block.take(remaining))
            } else {
                // Core out unrelated block body -> keep outer shell signature only
                val headerLine = block.lines().firstOrNull { it.trim().isNotEmpty() }?.trim().orEmpty()
                if (headerLine.isNotEmpty()) {
                    sb.appendLine("$headerLine { /* [CORED RING] */ }")
                }
            }
        }

        return sb.toString().trim().take(budget) to topSaved
    }

    /**
     * Quantizes an entire workspace's files into a compact symbol map weighted by prompt relevance.
     */
    fun quantizeRepoIndex(
        workspaceFiles: List<Pair<String, String>>,
        promptKeywords: Set<String>,
        maxChars: Int
    ): String {
        if (workspaceFiles.isEmpty()) return ""
        val ranked = workspaceFiles.map { (path, content) ->
            val lowerPath = path.lowercase()
            val pathScore = promptKeywords.count { lowerPath.contains(it) } * 3
            val bodyScore = promptKeywords.count { content.lowercase().contains(it) }
            Triple(path, content, pathScore + bodyScore)
        }.sortedByDescending { it.third }

        val sb = StringBuilder()
        for ((path, content, score) in ranked) {
            if (sb.length >= maxChars) break
            val symbols = extractQuickSymbols(content)
            val marker = if (score > 0) "*" else "-"
            val entry = if (symbols.isNotEmpty()) {
                "$marker $path :: ${symbols.joinToString(", ")}"
            } else {
                "$marker $path (${content.length}c)"
            }
            if (sb.length + entry.length + 1 > maxChars) break
            sb.appendLine(entry)
        }
        return sb.toString().trim()
    }

    /**
     * Quantizes verbose reasoning output (chopping verbal apple-tops and <think> sprawl)
     * into dense actionable directives for the Coder GGUF.
     */
    fun quantizeReasoningForCoder(rawReasoning: String, maxChars: Int = 950): String {
        if (rawReasoning.isBlank()) return ""
        var cleaned = rawReasoning
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isBlank()) {
            // If model only emitted inside <think>, distill lines from it
            cleaned = rawReasoning.replace(Regex("</?think>", RegexOption.IGNORE_CASE), "").trim()
        }
        verbalTopFiller.forEach { rx -> cleaned = cleaned.replace(rx, "") }

        val highSignal = cleaned.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() && (
                    line.startsWith("-") ||
                        line.startsWith("*") ||
                        line.matches(Regex("^\\d+[.)].*")) ||
                        line.contains(".kt") ||
                        line.contains(".xml") ||
                        line.contains(".html") ||
                        line.contains(".js") ||
                        line.contains("fun ") ||
                        line.contains("class ") ||
                        line.contains("State") ||
                        line.contains("->")
                    )
            }

        val source = if (highSignal.size >= 2) highSignal else cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val sb = StringBuilder()
        for (line in source) {
            if (sb.length + line.length + 1 > maxChars) break
            sb.appendLine(line)
        }
        return sb.toString().trim()
    }

    /**
     * Builds the full Toroidal + Cylindrical packed context for a Forge pass.
     */
    fun packForForge(
        prompt: String,
        activeFilePath: String?,
        activeFileContent: String,
        repoFiles: List<Pair<String, String>>,
        archMap: String,
        ringState: ToroidalRingState,
        config: ToroidalSliceConfig
    ): PackedRepoContext {
        val keywords = extractKeywords(prompt)
        val rawChars = activeFileContent.length + archMap.length + repoFiles.sumOf { it.second.length.coerceAtMost(4000) }

        val (activeSlice, topSaved) = if (!activeFilePath.isNullOrBlank() && activeFileContent.isNotBlank()) {
            sliceCylinder(activeFileContent, activeFilePath, keywords, config)
        } else {
            "" to 0
        }

        val repoMap = quantizeRepoIndex(
            workspaceFiles = repoFiles.filter { it.first != activeFilePath },
            promptKeywords = keywords,
            maxChars = config.quantLevel.repoMapBudget
        )

        val toroidBlock = if (config.toroidRepostEnabled) {
            formatToroidRepostBlock(ringState)
        } else {
            ""
        }

        val archSlice = if (config.chopAppleTops) {
            archMap.lines().filter { it.isNotBlank() && !it.startsWith("---") }.joinToString("\n").take(1400)
        } else {
            archMap.take(2000)
        }

        val packedChars = activeSlice.length + repoMap.length + toroidBlock.length + archSlice.length
        return PackedRepoContext(
            activeFileSlice = activeSlice,
            quantizedRepoMap = if (archSlice.isNotBlank()) "$archSlice\n\n[REPO SYMBOL QUANT]\n$repoMap" else repoMap,
            toroidRepostBlock = toroidBlock,
            rawChars = rawChars.coerceAtLeast(packedChars),
            packedChars = packedChars,
            choppedTopChars = topSaved,
            estimatedTokens = (packedChars / 3.8f).roundToInt().coerceAtLeast(1)
        )
    }

    /**
     * Advances the circular toroidal ring after a Forge pass.
     * When the ring exceeds maxSlots, the oldest slot wraps into the persistent repost anchor (lap + 1).
     */
    fun advanceToroidRing(
        current: ToroidalRingState,
        prompt: String,
        quantizedPlan: String,
        touchedFiles: List<String>,
        packed: PackedRepoContext,
        maxSlots: Int = 4
    ): ToroidalRingState {
        val nextPass = (current.entries.maxOfOrNull { it.passNumber } ?: 0) + 1
        val entry = ToroidalRingEntry(
            passNumber = nextPass,
            promptDigest = prompt.trim().take(110),
            quantizedPlan = quantizedPlan.lines().take(3).joinToString(" | ").take(180),
            touchedFiles = touchedFiles.take(4)
        )

        val updated = current.entries + entry
        val (kept, newLap, newAnchor) = if (updated.size > maxSlots) {
            val evicted = updated.first()
            val folded = buildString {
                if (current.repostAnchor.isNotBlank()) {
                    append(current.repostAnchor.take(240))
                    append(" -> ")
                }
                append("#${evicted.passNumber}[${evicted.touchedFiles.joinToString(",") { it.substringAfterLast('/') }}]: ${evicted.promptDigest.take(70)}")
            }.take(420)
            Triple(updated.drop(1), current.lapCount + 1, folded)
        } else {
            Triple(updated, current.lapCount, current.repostAnchor)
        }

        return current.copy(
            entries = kept,
            lapCount = newLap,
            repostAnchor = newAnchor,
            lastRawChars = packed.rawChars,
            lastPackedChars = packed.packedChars,
            lastChoppedTopChars = packed.choppedTopChars,
            lastQuantizedReasonChars = quantizedPlan.length
        )
    }

    private fun formatToroidRepostBlock(state: ToroidalRingState): String {
        if (state.entries.isEmpty() && state.repostAnchor.isBlank()) return ""
        return buildString {
            appendLine("[TOROIDAL CONTEXT RING · LAP ${state.lapCount} · REPOST ANCHOR]")
            if (state.repostAnchor.isNotBlank()) {
                appendLine("Wrapped invariant: ${state.repostAnchor}")
            }
            state.entries.takeLast(3).forEach { e ->
                val files = e.touchedFiles.joinToString(",") { it.substringAfterLast('/') }
                appendLine("Ring#${e.passNumber} ($files): ${e.promptDigest}")
                if (e.quantizedPlan.isNotBlank()) {
                    appendLine("  => ${e.quantizedPlan}")
                }
            }
        }.trim()
    }

    private fun extractSymbolSkeleton(lines: List<String>, keywords: Set<String>, maxChars: Int): String {
        val sb = StringBuilder()
        val declRegex = Regex("^\\s*(package |@Composable|class |data class |sealed |object |interface |enum class |fun |private fun |suspend fun |val |function |export |const )")
        for (line in lines) {
            if (sb.length >= maxChars) break
            val t = line.trim()
            if (declRegex.containsMatchIn(line) || keywords.any { t.lowercase().contains(it) }) {
                sb.appendLine(line.take(120))
            }
        }
        return sb.toString().trim().take(maxChars)
    }

    private fun extractQuickSymbols(content: String): List<String> {
        val rx = Regex("(?:class|object|interface|enum class|fun|function)\\s+([A-Za-z0-9_]+)")
        return rx.findAll(content)
            .map { it.groupValues[1] }
            .distinct()
            .take(6)
            .toList()
    }

    private fun splitIntoBlocks(lines: List<String>): List<String> {
        val blocks = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        for (line in lines) {
            val trimmed = line.trim()
            if (depth == 0 && current.isNotEmpty() && (
                    trimmed.startsWith("fun ") ||
                        trimmed.startsWith("private fun ") ||
                        trimmed.startsWith("suspend fun ") ||
                        trimmed.startsWith("@Composable") ||
                        trimmed.startsWith("class ") ||
                        trimmed.startsWith("data class ") ||
                        trimmed.startsWith("object ") ||
                        trimmed.startsWith("function ")
                    )
            ) {
                blocks.add(current.toString().trimEnd())
                current.clear()
            }
            current.appendLine(line)
            depth += line.count { it == '{' } - line.count { it == '}' }
            if (depth < 0) depth = 0
        }
        if (current.isNotEmpty()) blocks.add(current.toString().trimEnd())
        return blocks
    }
}
