package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Compact ring-buffer scratchpad entry shared across Main, Coder, Reasoning, Mirror,
 * Universal Ingest, Photo Lab, and Offline Math Engine without re-reading raw chat logs.
 * Stored as a tiny JSON file (`filesDir/shared_blackboard.json`) so Room stays safely at v2.
 */
data class BlackboardEntry(
    val id: String = UUID.randomUUID().toString(),
    val source: String,       // "ingest", "vision", "math", "main", "coder", "reasoning", "mirror", "feedback"
    val quantTag: String,     // "Q2", "Q4", etc.
    val summary: String,      // compressed single-shot payload
    val salience: Float = 0.65f,
    val timestampMs: Long = System.currentTimeMillis()
)

object SharedBlackboard {
    private const val FILE_NAME = "shared_blackboard.json"
    const val MAX_SLOTS = 16
    private const val MAX_SUMMARY_CHARS = 220

    private fun storeFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun load(context: Context): List<BlackboardEntry> = runCatching {
        parseJson(storeFile(context).takeIf { it.exists() }?.readText(Charsets.UTF_8) ?: "[]")
    }.getOrDefault(emptyList())

    fun save(context: Context, entries: List<BlackboardEntry>) {
        runCatching {
            storeFile(context).writeText(toJson(entries.takeLast(MAX_SLOTS)), Charsets.UTF_8)
        }
    }

    /** Appends a compressed ring-buffer entry and evicts oldest entries past [maxSlots]. */
    fun append(
        current: List<BlackboardEntry>,
        source: String,
        rawText: String,
        quantTag: String = "Q4",
        salience: Float = 0.68f,
        maxSlots: Int = MAX_SLOTS
    ): List<BlackboardEntry> {
        val compressed = compress(rawText, MAX_SUMMARY_CHARS)
        if (compressed.isBlank()) return current
        val next = BlackboardEntry(
            source = source.lowercase().trim(),
            quantTag = quantTag,
            summary = compressed,
            salience = salience.coerceIn(0.1f, 1.0f)
        )
        return (current + next).takeLast(maxSlots)
    }

    fun appendAndPersist(
        context: Context,
        current: List<BlackboardEntry>,
        source: String,
        rawText: String,
        quantTag: String = "Q4",
        salience: Float = 0.68f
    ): List<BlackboardEntry> {
        val updated = append(current, source, rawText, quantTag, salience)
        save(context, updated)
        return updated
    }

    fun clear(context: Context) {
        runCatching { storeFile(context).delete() }
    }

    /** Deterministic zero-allocation-friendly compressor for ring-buffer scratchpad entries. */
    fun compress(raw: String, maxChars: Int = MAX_SUMMARY_CHARS): String {
        val cleaned = raw
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("```[\\s\\S]*?```"), " [code] ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "…"
    }

    /** Builds a tight prompt block budgeted by [ScalarCouplingBus.contextBudgetScale]. */
    fun formatForPrompt(
        entries: List<BlackboardEntry>,
        maxEntries: Int = 5,
        budgetChars: Int = 680
    ): String {
        if (entries.isEmpty()) return ""
        val selected = entries
            .takeLast(maxEntries * 2)
            .sortedWith(compareByDescending<BlackboardEntry> { it.salience }.thenByDescending { it.timestampMs })
            .take(maxEntries)
            .sortedBy { it.timestampMs }

        val sb = StringBuilder("[SHARED BLACKBOARD RING · ${selected.size}/${MAX_SLOTS}]\n")
        for (e in selected) {
            val line = "• [${e.source.uppercase()}/${e.quantTag}] ${e.summary}\n"
            if (sb.length + line.length > budgetChars) break
            sb.append(line)
        }
        return sb.toString().trimEnd()
    }

    fun toJson(entries: List<BlackboardEntry>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("source", e.source)
                    put("quantTag", e.quantTag)
                    put("summary", e.summary)
                    put("salience", e.salience.toDouble())
                    put("timestampMs", e.timestampMs)
                }
            )
        }
        return arr.toString()
    }

    fun parseJson(json: String): List<BlackboardEntry> {
        val arr = JSONArray(json)
        val out = ArrayList<BlackboardEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val summary = o.optString("summary")
            if (summary.isBlank()) continue
            out += BlackboardEntry(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                source = o.optString("source", "main"),
                quantTag = o.optString("quantTag", "Q4"),
                summary = summary,
                salience = o.optDouble("salience", 0.65).toFloat().coerceIn(0.1f, 1f),
                timestampMs = o.optLong("timestampMs", 0L)
            )
        }
        return out
    }
}
