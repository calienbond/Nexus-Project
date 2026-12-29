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
    val source: String,       // "ingest", "vision", "math", "main", "coder", "reasoning", "mirror", "feedback", "bfsk_rx"
    val quantTag: String,     // "Q2", "Q4", "RX", etc.
    val summary: String,      // compressed single-shot payload
    val salience: Float = 0.65f,
    val timestampMs: Long = System.currentTimeMillis(),
    val tombstoned: Boolean = false,
    val parentId: String = ""
)

object SharedBlackboard {
    private const val FILE_NAME = "shared_blackboard.json"
    private const val ARCHIVE_NAME = "shared_blackboard_overflow.jsonl"
    const val MAX_SLOTS = 10_000
    private const val MAX_SUMMARY_CHARS = 480
    private const val SHORT_BFSK_CHARS = 64

    private fun storeFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun load(context: Context): List<BlackboardEntry> = runCatching {
        val raw = AtomicFileStore.readTextValidated(storeFile(context), Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: "[]"
        parseJson(raw)
    }.getOrDefault(emptyList())

    fun save(context: Context, entries: List<BlackboardEntry>) {
        runCatching {
            AtomicFileStore.writeTextAtomic(storeFile(context), toJson(entries), Charsets.UTF_8)
        }
    }

    /**
     * Automatically pulls the most relevant blackboard entries for any prompt/query
     * (salience + keyword overlap + recency) so models always inherit full shared context.
     */
    fun autoPullContext(
        entries: List<BlackboardEntry>,
        query: String,
        maxPromptChars: Int = 2400
    ): String {
        val active = entries.filterNot { it.tombstoned }
        if (active.isEmpty()) return ""
        val terms = query.lowercase().split(Regex("[^a-z0-9_]+")).filter { it.length >= 3 }.toSet()
        val ranked = active.mapIndexed { idx, entry ->
            val hay = "${entry.source} ${entry.summary}".lowercase()
            val hits = if (terms.isEmpty()) 0 else terms.count { hay.contains(it) }
            val recency = idx.toFloat() / active.size.coerceAtLeast(1)
            val score = hits * 1.5f + entry.salience + recency * 0.6f
            entry to score
        }.sortedByDescending { it.second }
        val sb = StringBuilder("[SHARED BLACKBOARD — ${active.size} entry(s) auto-pulled]\n")
        for ((entry, _) in ranked) {
            val line = "- [${entry.source}/${entry.quantTag}] ${entry.summary}\n"
            if (sb.length + line.length > maxPromptChars) break
            sb.append(line)
        }
        return sb.toString().trim()
    }

    data class BlackboardPullStats(
        val contextBlock: String,
        val pulledCount: Int,
        val totalActiveCount: Int
    )

    fun autoPullStats(
        entries: List<BlackboardEntry>,
        query: String,
        maxPromptChars: Int = 2400
    ): BlackboardPullStats {
        val active = entries.filterNot { it.tombstoned }
        if (active.isEmpty()) return BlackboardPullStats("", 0, 0)
        val block = autoPullContext(active, query, maxPromptChars)
        val pulled = block.lineSequence().count { it.startsWith("- [") }
        return BlackboardPullStats(block, pulled, active.size)
    }

    /**
     * Appends an entry while keeping lineage: when full, oldest active entries are
     * archived to [overflowArchiveFile] (if supplied) and replaced with a compact tombstone marker
     * rather than silently erasing history.
     */
    fun append(
        current: List<BlackboardEntry>,
        source: String,
        rawText: String,
        quantTag: String = "Q4",
        salience: Float = 0.68f,
        maxSlots: Int = MAX_SLOTS,
        overflowArchiveFile: File? = null
    ): List<BlackboardEntry> {
        val compressed = compress(rawText, MAX_SUMMARY_CHARS)
        if (compressed.isBlank()) return current
        val parent = current.lastOrNull()?.id.orEmpty()
        val next = BlackboardEntry(
            source = source.lowercase().trim(),
            quantTag = quantTag,
            summary = compressed,
            salience = salience.coerceIn(0.1f, 1.0f),
            parentId = parent
        )
        val combined = current + next
        if (combined.size <= maxSlots) return combined
        val overflowCount = combined.size - maxSlots
        val evicted = combined.take(overflowCount)
        val kept = combined.drop(overflowCount).toMutableList()
        if (overflowArchiveFile != null) {
            evicted.filterNot { it.tombstoned }.forEach { old ->
                AtomicFileStore.appendJournalEntry(
                    overflowArchiveFile,
                    "{\"id\":\"${old.id}\",\"src\":\"${old.source}\",\"ts\":${old.timestampMs},\"parent\":\"${old.parentId}\",\"summary\":\"${old.summary.replace("\"", "'")}\"}"
                )
            }
        }
        val firstNonTombstone = kept.indexOfFirst { !it.tombstoned }
        val tombstoneCount = evicted.count { !it.tombstoned }
        if (tombstoneCount > 0 && firstNonTombstone >= 0) {
            val prevTomb = kept.firstOrNull { it.tombstoned }
            if (prevTomb == null) {
                kept[firstNonTombstone] = BlackboardEntry(
                    id = "tomb_${evicted.last().id.take(8)}",
                    source = "lineage",
                    quantTag = "ARCH",
                    summary = "Archived $tombstoneCount entries beside (last: ${evicted.last().id.take(8)})",
                    salience = 0.35f,
                    timestampMs = evicted.last().timestampMs,
                    tombstoned = true,
                    parentId = evicted.last().id
                )
            }
        }
        return kept.takeLast(maxSlots)
    }

    /**
     * Slice 9: Appends a decoded GibberLink BFSK RX receipt directly to the blackboard.
     * Switches automatically to short-payload mode (`<= 64 chars`) when near capacity.
     */
    fun appendAcousticReceipt(
        current: List<BlackboardEntry>,
        bandLabel: String,
        decodedText: String,
        crcValid: Boolean,
        maxSlots: Int = MAX_SLOTS,
        overflowArchiveFile: File? = null
    ): List<BlackboardEntry> {
        val nearFull = current.size >= (maxSlots - 2)
        val bodyCap = if (nearFull) SHORT_BFSK_CHARS else MAX_SUMMARY_CHARS
        val trimmed = compress(decodedText, bodyCap)
        val prefix = if (crcValid) "BFSK RX [$bandLabel · CRC-OK]" else "BFSK RX [$bandLabel · CRC-FAIL]"
        return append(
            current = current,
            source = "bfsk_rx",
            rawText = "$prefix $trimmed",
            quantTag = if (nearFull) "SHORT" else "RX",
            salience = if (crcValid) 0.78f else 0.45f,
            maxSlots = maxSlots,
            overflowArchiveFile = overflowArchiveFile
        )
    }

    fun appendAndPersist(
        context: Context,
        current: List<BlackboardEntry>,
        source: String,
        rawText: String,
        quantTag: String = "Q4",
        salience: Float = 0.68f
    ): List<BlackboardEntry> {
        val archive = File(context.filesDir, ARCHIVE_NAME)
        val updated = append(current, source, rawText, quantTag, salience, overflowArchiveFile = archive)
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
                    put("tombstoned", e.tombstoned)
                    put("parentId", e.parentId)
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
                timestampMs = o.optLong("timestampMs", 0L),
                tombstoned = o.optBoolean("tombstoned", false),
                parentId = o.optString("parentId", "")
            )
        }
        return out
    }
}
