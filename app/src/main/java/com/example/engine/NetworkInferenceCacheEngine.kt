package com.example.engine

import java.io.File
import java.security.MessageDigest
import java.util.Base64

/**
 * Slice 6: Cross-Network Content-Addressed Inference Cache (pure Kotlin, zero Android deps).
 *
 * - Key: `SHA256(model | prompt | context | params | engram_version)`
 * - **Hit**: reuses cached response immediately, citing origin node (zero recompute!).
 * - **Miss**: picks the best cool, plugged-in consenting node to compute once.
 * - **Conflict**: keeps BOTH answers beside each other (`conflictSiblings`) — never silently overwrites.
 * - **Prune**: marks oldest entries as tombstones and archives overflow beside via [AtomicFileStore] `.journal`.
 */
data class InferenceCacheEntry(
    val cacheKey: String,
    val modelTag: String,
    val output: String,
    val originNodeId: String,
    val createdAtMs: Long,
    val lamportSeq: Long = 0L,
    val conflictSiblings: List<String> = emptyList(),
    val tombstoned: Boolean = false
)

data class NetworkInferenceCacheState(
    val entries: Map<String, InferenceCacheEntry> = emptyMap(),
    val hits: Int = 0,
    val misses: Int = 0,
    val conflictsSavedBeside: Int = 0,
    val lastNote: String = "Inference cache ready — hits cite origin without recomputing."
)

data class CandidateComputeNode(
    val nodeId: String,
    val isCharging: Boolean,
    val thermalLevel: String,
    val batteryPercent: Int,
    val shareEnabled: Boolean,
    val emaLatencyMs: Float = 100f
)

object NetworkInferenceCacheEngine {

    const val STORE_FILE = "nexus_inference_cache_v11.state"
    const val MAX_ACTIVE_ENTRIES = 64

    fun computeKey(
        modelId: String,
        prompt: String,
        contextHash: String,
        paramsTag: String,
        engramVersion: String
    ): String {
        val canonical = listOf(
            modelId.trim().lowercase(),
            prompt.trim(),
            contextHash.trim().lowercase(),
            paramsTag.trim().lowercase(),
            engramVersion.trim().lowercase()
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Looks up a live (non-tombstoned) cached entry; increments hits/misses honestly. */
    fun lookup(
        state: NetworkInferenceCacheState,
        key: String
    ): Pair<NetworkInferenceCacheState, InferenceCacheEntry?> {
        val found = state.entries[key]?.takeIf { !it.tombstoned }
        return if (found != null) {
            state.copy(
                hits = state.hits + 1,
                lastNote = "Cache HIT (${key.take(8)}) — cited origin ${found.originNodeId.take(8)}, 0 recompute."
            ) to found
        } else {
            state.copy(
                misses = state.misses + 1,
                lastNote = "Cache MISS (${key.take(8)}) — select best cool/plugged node to compute once."
            ) to null
        }
    }

    /** Picks the single best cool, plugged-in consenting node for a cache miss (or null for local-only). */
    fun selectBestNode(nodes: List<CandidateComputeNode>): CandidateComputeNode? {
        return nodes
            .filter {
                it.shareEnabled &&
                    !it.thermalLevel.equals("HOT", ignoreCase = true) &&
                    !it.thermalLevel.equals("CRITICAL", ignoreCase = true) &&
                    !it.thermalLevel.equals("WARM", ignoreCase = true) &&
                    (it.isCharging || it.batteryPercent >= 40)
            }
            .sortedWith(
                compareByDescending<CandidateComputeNode> { it.isCharging }
                    .thenByDescending { it.batteryPercent }
                    .thenBy { it.emaLatencyMs }
            )
            .firstOrNull()
    }

    /**
     * Stores an inference result; if a different output already exists for the same key,
     * preserves **both beside** (`conflictSiblings`) instead of overwriting.
     */
    fun putOrSaveConflictBeside(
        state: NetworkInferenceCacheState,
        key: String,
        modelTag: String,
        output: String,
        originNodeId: String,
        lamportSeq: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
        overflowArchiveFile: File? = null
    ): NetworkInferenceCacheState {
        val existing = state.entries[key]
        val nextMap = LinkedHashMap(state.entries)
        var conflicts = state.conflictsSavedBeside
        val note: String

        if (existing != null && !existing.tombstoned && existing.output.trim() != output.trim()) {
            val siblingTag = "[${originNodeId.take(8)} @ L$lamportSeq] ${output.take(400)}"
            val nextSiblings = (existing.conflictSiblings + siblingTag).distinct().take(4)
            nextMap[key] = existing.copy(conflictSiblings = nextSiblings)
            conflicts++
            note = "Conflict preserved BESIDE for ${key.take(8)} (origin ${existing.originNodeId.take(8)} & ${originNodeId.take(8)})."
        } else {
            nextMap[key] = InferenceCacheEntry(
                cacheKey = key,
                modelTag = modelTag,
                output = output,
                originNodeId = originNodeId,
                createdAtMs = nowMs,
                lamportSeq = lamportSeq,
                tombstoned = false
            )
            note = "Cached ${key.take(8)} from ${originNodeId.take(8)}."
        }

        // Tombstone prune if over limit — archive evicted entries beside instead of erasing lineage.
        val activeKeys = nextMap.values.filterNot { it.tombstoned }.sortedBy { it.createdAtMs }.map { it.cacheKey }
        if (activeKeys.size > MAX_ACTIVE_ENTRIES) {
            val toPrune = activeKeys.take(activeKeys.size - MAX_ACTIVE_ENTRIES)
            toPrune.forEach { oldKey ->
                val old = nextMap[oldKey] ?: return@forEach
                overflowArchiveFile?.let { file ->
                    AtomicFileStore.appendJournalEntry(
                        file,
                        "TOMB|$oldKey|${old.originNodeId}|${old.createdAtMs}|${encodeB64(old.output.take(240))}"
                    )
                }
                nextMap[oldKey] = old.copy(output = "", conflictSiblings = emptyList(), tombstoned = true)
            }
        }
        return state.copy(entries = nextMap, conflictsSavedBeside = conflicts, lastNote = note)
    }

    private fun encodeB64(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun decodeB64(s: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
    }.getOrDefault("")

    fun saveToFile(file: File, state: NetworkInferenceCacheState): Result<Unit> {
        val lines = buildList {
            add("META|${state.hits}|${state.misses}|${state.conflictsSavedBeside}|${encodeB64(state.lastNote)}")
            state.entries.values.forEach { e ->
                val sibB64 = e.conflictSiblings.joinToString(",") { encodeB64(it) }
                add("ENT|${e.cacheKey}|${encodeB64(e.modelTag)}|${encodeB64(e.output)}|${encodeB64(e.originNodeId)}|${e.createdAtMs}|${e.lamportSeq}|${e.tombstoned}|$sibB64")
            }
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): NetworkInferenceCacheState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return NetworkInferenceCacheState()
        var hits = 0
        var misses = 0
        var conflicts = 0
        var note = "Inference cache ready — hits cite origin without recomputing."
        val map = LinkedHashMap<String, InferenceCacheEntry>()
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            when (p.firstOrNull()) {
                "META" -> if (p.size >= 5) {
                    hits = p[1].toIntOrNull() ?: 0
                    misses = p[2].toIntOrNull() ?: 0
                    conflicts = p[3].toIntOrNull() ?: 0
                    note = decodeB64(p[4]).ifBlank { note }
                }
                "ENT" -> if (p.size >= 9) {
                    val sibs = if (p[8].isBlank()) emptyList() else p[8].split(',').map { decodeB64(it) }.filter { it.isNotBlank() }
                    val e = InferenceCacheEntry(
                        cacheKey = p[1],
                        modelTag = decodeB64(p[2]),
                        output = decodeB64(p[3]),
                        originNodeId = decodeB64(p[4]),
                        createdAtMs = p[5].toLongOrNull() ?: 0L,
                        lamportSeq = p[6].toLongOrNull() ?: 0L,
                        tombstoned = p[7].toBooleanStrictOrNull() ?: false,
                        conflictSiblings = sibs
                    )
                    map[e.cacheKey] = e
                }
            }
        }
        return NetworkInferenceCacheState(map, hits, misses, conflicts, note)
    }
}
