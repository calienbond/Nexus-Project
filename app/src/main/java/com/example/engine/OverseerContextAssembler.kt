package com.example.engine

/**
 * Token-budgeted, opt-in context assembler feeding the local Overseer GGUF with live Nexus
 * state without overflowing tight mobile `n_ctx` windows (512–4096 tokens).
 */
data class OverseerContextToggles(
    val includeMeshWatchdog: Boolean = true,
    val includeRadioWorld: Boolean = true,
    val includeForgeWorkspace: Boolean = true,
    val includeChatEngrams: Boolean = true,
    val includeOptedInFolder: Boolean = false,
    val includeOptedInMic: Boolean = false
)

data class OverseerContextSources(
    val meshWatchdogSummary: String = "",
    val radioWorldSummary: String = "",
    val forgeWorkspaceSummary: String = "",
    val chatEngramsSummary: String = "",
    val optedInFolderSummary: String = "",
    val optedInMicSummary: String = "",
    val extraSystemNotes: String = ""
)

data class OverseerContextBundle(
    val promptBlock: String,
    val estimatedTokens: Int,
    val budgetTokens: Int,
    val includedSections: List<String>,
    val truncated: Boolean
)

object OverseerContextAssembler {

    /** Conservative mobile heuristic: ~4 chars per token. */
    fun estimateTokens(text: String): Int = if (text.isEmpty()) 0 else (text.length + 3) / 4

    fun assemble(
        toggles: OverseerContextToggles,
        sources: OverseerContextSources,
        activeContextLength: Int = 2048,
        role: String = "reasoning",
        compactAtlas: Boolean = activeContextLength <= 1024
    ): OverseerContextBundle {
        // Reserve ~55% of n_ctx for user prompt + generation headroom
        val budgetTokens = (activeContextLength * 0.45f).toInt().coerceIn(180, 1400)
        val budgetChars = budgetTokens * 4

        val included = mutableListOf<String>()
        val chunks = mutableListOf<String>()

        // Always attach the expanded capability map first so the GGUF knows every Nexus control.
        val atlas = ModelCapabilityAtlas.selectMap(role, compact = compactAtlas)
        chunks += atlas
        included += "Capability Atlas"

        if (sources.extraSystemNotes.isNotBlank()) {
            chunks += sources.extraSystemNotes.trim()
        }

        val candidates = buildList {
            if (toggles.includeMeshWatchdog && sources.meshWatchdogSummary.isNotBlank()) {
                add("Mesh & Watchdog" to sources.meshWatchdogSummary.trim())
            }
            if (toggles.includeForgeWorkspace && sources.forgeWorkspaceSummary.isNotBlank()) {
                add("App Forge" to sources.forgeWorkspaceSummary.trim())
            }
            if (toggles.includeChatEngrams && sources.chatEngramsSummary.isNotBlank()) {
                add("Chat & Engrams" to sources.chatEngramsSummary.trim())
            }
            if (toggles.includeRadioWorld && sources.radioWorldSummary.isNotBlank()) {
                add("Radio & World" to sources.radioWorldSummary.trim())
            }
            if (toggles.includeOptedInFolder && sources.optedInFolderSummary.isNotBlank()) {
                add("Opt-in Folder" to sources.optedInFolderSummary.trim())
            }
            if (toggles.includeOptedInMic && sources.optedInMicSummary.isNotBlank()) {
                add("Opt-in Mic" to sources.optedInMicSummary.trim())
            }
        }

        var usedChars = chunks.sumOf { it.length + 2 }
        var truncated = false
        for ((label, body) in candidates) {
            val remaining = budgetChars - usedChars
            if (remaining < 48) {
                truncated = true
                break
            }
            val header = "[$label] "
            val maxBody = (remaining - header.length - 4).coerceAtLeast(16)
            val clipped = if (body.length > maxBody) {
                truncated = true
                body.take(maxBody - 1) + "…"
            } else {
                body
            }
            chunks += header + clipped
            usedChars += header.length + clipped.length + 2
            included += label
        }

        val joined = chunks.joinToString("\n\n")
        return OverseerContextBundle(
            promptBlock = joined,
            estimatedTokens = estimateTokens(joined),
            budgetTokens = budgetTokens,
            includedSections = included,
            truncated = truncated
        )
    }
}
