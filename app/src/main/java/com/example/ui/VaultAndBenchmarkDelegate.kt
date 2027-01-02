package com.example.ui

import android.content.Context
import com.example.engine.GgufShardMerger
import com.example.engine.ShardMergeResult
import com.example.engine.ShardSetStatus
import com.example.engine.StagedMeshFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class ModelBenchmarkEntry(
    val modelId: String,
    val modelName: String,
    val tokensPerSec: Float,
    val latencyMs: Long,
    val contextTokens: Int,
    val threads: Int,
    val rungLabel: String,
    val freeRamMb: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

data class VaultBenchmarkState(
    val entries: List<ModelBenchmarkEntry> = emptyList(),
    val isBenchmarking: Boolean = false,
    val activeBenchmarkModelName: String? = null,
    val isMergingShard: Boolean = false,
    val shardMergeProgress: Float = 0f,
    val lastSummary: String = "No benchmark run yet — tap Bench to record live tok/s."
)

/**
 * Modular delegate extracted from `LocalForgeViewModel` managing:
 * - Per-model live GGUF tok/s benchmark history (`filesDir/gguf_benchmark_history_v1.json`)
 * - Split GGUF shard set discovery & safe streaming merge
 */
class VaultAndBenchmarkDelegate {

    companion object {
        private const val STORE_NAME = "gguf_benchmark_history_v1.json"
        private const val MAX_ENTRIES = 60
    }

    private val _benchmarkState = MutableStateFlow(VaultBenchmarkState())
    val benchmarkState: StateFlow<VaultBenchmarkState> = _benchmarkState.asStateFlow()

    private val _shardSets = MutableStateFlow<List<ShardSetStatus>>(emptyList())
    val shardSets: StateFlow<List<ShardSetStatus>> = _shardSets.asStateFlow()

    fun loadPersisted(context: Context): VaultBenchmarkState {
        val file = File(context.filesDir, STORE_NAME)
        val loaded = if (file.exists()) {
            runCatching { parseJson(file.readText()) }.getOrDefault(VaultBenchmarkState())
        } else {
            VaultBenchmarkState()
        }
        _benchmarkState.value = loaded
        return loaded
    }

    private fun save(context: Context, state: VaultBenchmarkState) {
        runCatching {
            val target = File(context.filesDir, STORE_NAME)
            val tmp = File(context.filesDir, "$STORE_NAME.tmp")
            tmp.writeText(toJson(state))
            if (!tmp.renameTo(target)) {
                target.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    fun setBenchmarking(active: Boolean, modelName: String? = null) {
        _benchmarkState.value = _benchmarkState.value.copy(
            isBenchmarking = active,
            activeBenchmarkModelName = if (active) modelName else null
        )
    }

    fun recordBenchmark(context: Context, entry: ModelBenchmarkEntry): VaultBenchmarkState {
        val summary = String.format(
            Locale.US,
            "%s · %.1f tok/s · %dms · ctx %d · %dt (%s)",
            entry.modelName,
            entry.tokensPerSec,
            entry.latencyMs,
            entry.contextTokens,
            entry.threads,
            entry.rungLabel
        )
        val next = _benchmarkState.value.copy(
            entries = (listOf(entry) + _benchmarkState.value.entries).take(MAX_ENTRIES),
            isBenchmarking = false,
            activeBenchmarkModelName = null,
            lastSummary = summary
        )
        _benchmarkState.value = next
        save(context, next)
        return next
    }

    fun refreshShardSets(files: List<StagedMeshFile>): List<ShardSetStatus> {
        val sets = GgufShardMerger.discoverShardSets(files)
        _shardSets.value = sets
        return sets
    }

    fun mergeShardSet(
        status: ShardSetStatus,
        outputDir: File
    ): ShardMergeResult {
        _benchmarkState.value = _benchmarkState.value.copy(
            isMergingShard = true,
            shardMergeProgress = 0f
        )
        val res = GgufShardMerger.mergeShardSet(status, outputDir) { progress ->
            _benchmarkState.value = _benchmarkState.value.copy(shardMergeProgress = progress)
        }
        _benchmarkState.value = _benchmarkState.value.copy(
            isMergingShard = false,
            shardMergeProgress = if (res.success) 1f else 0f,
            lastSummary = res.message
        )
        return res
    }

    fun summaryForTerminal(): String {
        val b = _benchmarkState.value
        val lines = mutableListOf<String>()
        lines += "Benchmark: ${b.lastSummary}"
        b.entries.take(5).forEach { e ->
            lines += "  • ${e.modelName}: ${String.format(Locale.US, "%.1f", e.tokensPerSec)} t/s · ${e.latencyMs}ms · ctx ${e.contextTokens} · ${e.threads}t (${e.rungLabel})"
        }
        val shards = _shardSets.value
        if (shards.isNotEmpty()) {
            lines += "Split Shards (${shards.size}):"
            shards.forEach { lines += "  • ${it.summary}" }
        }
        return lines.joinToString("\n")
    }

    private fun toJson(state: VaultBenchmarkState): String {
        val root = JSONObject()
        root.put("lastSummary", state.lastSummary)
        val arr = JSONArray()
        state.entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("modelId", e.modelId)
                    put("modelName", e.modelName)
                    put("tokensPerSec", e.tokensPerSec.toDouble())
                    put("latencyMs", e.latencyMs)
                    put("contextTokens", e.contextTokens)
                    put("threads", e.threads)
                    put("rungLabel", e.rungLabel)
                    put("freeRamMb", e.freeRamMb)
                    put("timestampMs", e.timestampMs)
                }
            )
        }
        root.put("entries", arr)
        return root.toString(2)
    }

    private fun parseJson(raw: String): VaultBenchmarkState {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("entries") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ModelBenchmarkEntry(
                        modelId = o.optString("modelId"),
                        modelName = o.optString("modelName"),
                        tokensPerSec = o.optDouble("tokensPerSec", 0.0).toFloat(),
                        latencyMs = o.optLong("latencyMs", 0L),
                        contextTokens = o.optInt("contextTokens", 1024),
                        threads = o.optInt("threads", 4),
                        rungLabel = o.optString("rungLabel", "Primary"),
                        freeRamMb = o.optLong("freeRamMb", 0L),
                        timestampMs = o.optLong("timestampMs", 0L)
                    )
                )
            }
        }
        return VaultBenchmarkState(
            entries = list,
            lastSummary = root.optString("lastSummary", VaultBenchmarkState().lastSummary)
        )
    }
}
