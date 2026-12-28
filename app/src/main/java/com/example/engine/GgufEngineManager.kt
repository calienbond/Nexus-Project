package com.example.engine

import android.app.ActivityManager
import android.content.Context
import com.example.data.model.GgufModelEntity
import com.llamatik.library.platform.GenStream
import com.llamatik.library.platform.LlamaBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface EngineStatus {
    data object Idle : EngineStatus
    data class Loading(val modelName: String, val role: String) : EngineStatus
    data class Ready(val modelId: String, val modelName: String, val role: String, val loadTimeMs: Long) : EngineStatus
    data class Generating(val modelId: String, val modelName: String, val role: String, val tokensPerSec: Float) : EngineStatus
    data class Error(val message: String) : EngineStatus
}

data class PromptTurn(val isUser: Boolean, val text: String)

data class GenerationEvent(
    val delta: String = "",
    val isComplete: Boolean = false,
    val error: String? = null,
    val tokensPerSec: Float = 0f,
    val latencyMs: Long = 0L
)

data class RamTelemetry(
    val availableMb: Long,
    val totalMb: Long
)

/**
 * Manages the native llama.cpp runtime via Llamatik's LlamaBridge.
 * Safely hot-swaps between Main, Coder, Reasoning, and Custom GGUF models on-device.
 */
class GgufEngineManager(
    private val context: Context,
    override val memoryPolicy: HarnessMemoryPolicy = HarnessMemoryPolicy()
) : InferenceHarness {

    override val backendName: String = "llama.cpp (Llamatik Bridge · mmap)"

    private val mutex = Mutex()

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedModelPath: String? = null

    @Volatile
    var allowExtendedResponses: Boolean = false
        private set

    fun setAllowExtendedResponses(enabled: Boolean) {
        allowExtendedResponses = enabled
    }

    @Volatile
    var rawUncappedStreaming: Boolean = false
        private set

    fun setRawUncappedStreaming(enabled: Boolean) {
        rawUncappedStreaming = enabled
    }

    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Idle)
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _ramTelemetry = MutableStateFlow(readRamTelemetry())
    override val ramTelemetry: StateFlow<RamTelemetry> = _ramTelemetry.asStateFlow()

    private val _lastAutoTuneProfile = MutableStateFlow<DeviceAutoTuneProfile?>(null)
    val lastAutoTuneProfile: StateFlow<DeviceAutoTuneProfile?> = _lastAutoTuneProfile.asStateFlow()

    override fun refreshRamTelemetry() {
        _ramTelemetry.value = readRamTelemetry()
    }

    private fun readRamTelemetry(): RamTelemetry {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        return RamTelemetry(
            availableMb = info.availMem / (1024L * 1024L),
            totalMb = info.totalMem / (1024L * 1024L)
        )
    }

    override suspend fun ensureModelLoaded(model: GgufModelEntity): Result<Long> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val file = File(model.filePath)
            if (!file.exists()) {
                val err = "GGUF file missing at ${model.fileName}. Re-import or re-download it."
                _status.value = EngineStatus.Error(err)
                return@withContext Result.failure(IllegalStateException(err))
            }

            if (loadedModelId == model.id && loadedModelPath == model.filePath) {
                refreshRamTelemetry()
                return@withContext Result.success(0L)
            }

            try {
                _status.value = EngineStatus.Loading(model.displayName, model.role)
                if (loadedModelId != null) {
                    runCatching { LlamaBridge.nativeCancelGenerate() }
                    runCatching { LlamaBridge.shutdown() }
                    loadedModelId = null
                    loadedModelPath = null
                }

                val ramNow = readRamTelemetry()
                _ramTelemetry.value = ramNow
                val autoTune = DeviceAutoTuner.computeForFile(
                    file = file,
                    ram = ramNow,
                    requestedContextTokens = model.contextLength,
                    requestedMaxTokens = model.maxTokens,
                    requestedThreads = model.threads,
                    memoryPolicy = memoryPolicy,
                    allowExtendedResponses = allowExtendedResponses
                )
                _lastAutoTuneProfile.value = autoTune
                val startNs = System.nanoTime()
                runCatching {
                    LlamaBridge.updateGenerateParams(
                        temperature = model.temperature,
                        maxTokens = autoTune.recommendedMaxTokens,
                        topP = model.topP,
                        topK = 40,
                        repeatPenalty = model.repeatPenalty,
                        contextLength = autoTune.recommendedContextTokens,
                        numThreads = autoTune.recommendedThreads,
                        useMmap = memoryPolicy.useMmap,
                        flashAttention = false,
                        batchSize = autoTune.recommendedBatchSize
                    )
                }

                val initialized = LlamaBridge.initGenerateModel(file.absolutePath)
                if (!initialized) {
                    val err = "llama.cpp failed to initialize ${model.displayName}. Check available RAM or GGUF format."
                    _status.value = EngineStatus.Error(err)
                    return@withContext Result.failure(IllegalStateException(err))
                }

                val loadMs = (System.nanoTime() - startNs) / 1_000_000L
                loadedModelId = model.id
                loadedModelPath = model.filePath
                refreshRamTelemetry()
                _status.value = EngineStatus.Ready(model.id, model.displayName, model.role, loadMs)
                Result.success(loadMs)
            } catch (t: Throwable) {
                loadedModelId = null
                loadedModelPath = null
                val msg = t.message ?: "Native GGUF load error (${t.javaClass.simpleName})"
                _status.value = EngineStatus.Error(msg)
                Result.failure(t)
            }
        }
    }

    override fun streamCompletion(
        model: GgufModelEntity,
        turns: List<PromptTurn>,
        systemPromptOverride: String?,
        temperatureOverride: Float?,
        topPOverride: Float?,
        maxTokensOverride: Int?
    ): Flow<GenerationEvent> = callbackFlow {
        val loadResult = ensureModelLoaded(model)
        if (loadResult.isFailure) {
            trySend(
                GenerationEvent(
                    isComplete = true,
                    error = loadResult.exceptionOrNull()?.message ?: "Failed to load GGUF model"
                )
            )
            close()
            return@callbackFlow
        }

        val ramNow = readRamTelemetry()
        _ramTelemetry.value = ramNow
        val autoTune = DeviceAutoTuner.computeForFile(
            file = File(model.filePath),
            ram = ramNow,
            requestedContextTokens = model.contextLength,
            requestedMaxTokens = maxTokensOverride ?: model.maxTokens,
            requestedThreads = model.threads,
            memoryPolicy = memoryPolicy,
            allowExtendedResponses = allowExtendedResponses
        )
        _lastAutoTuneProfile.value = autoTune

        val baseSystem = systemPromptOverride?.takeIf { it.isNotBlank() } ?: model.systemPrompt
        val atlasSystem = ModelCapabilityAtlas.ensureAttached(
            systemPrompt = baseSystem,
            role = model.role,
            compact = autoTune.compactPromptMode
        )
        val effectiveSystem = if (autoTune.compactPromptMode && atlasSystem.length > 980) {
            atlasSystem.take(980)
        } else {
            atlasSystem
        }
        val formattedPrompt = formatPromptForArchitecture(
            architecture = model.architecture,
            modelName = model.displayName,
            systemPrompt = effectiveSystem,
            turns = turns,
            maxHistoryTurns = autoTune.recommendedMaxHistoryTurns
        )

        val startTimeMs = System.currentTimeMillis()
        var chunkCount = 0

        _status.value = EngineStatus.Generating(model.id, model.displayName, model.role, 0f)

        try {
            runCatching {
                LlamaBridge.updateGenerateParams(
                    temperature = temperatureOverride ?: model.temperature,
                    maxTokens = autoTune.recommendedMaxTokens,
                    topP = topPOverride ?: model.topP,
                    topK = 40,
                    repeatPenalty = model.repeatPenalty,
                    contextLength = autoTune.recommendedContextTokens,
                    numThreads = autoTune.recommendedThreads,
                    useMmap = memoryPolicy.useMmap,
                    flashAttention = false,
                    batchSize = autoTune.recommendedBatchSize
                )
            }

            LlamaBridge.generateStream(
                prompt = formattedPrompt,
                callback = object : GenStream {
                    override fun onDelta(text: String) {
                        chunkCount++
                        val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
                        val tps = chunkCount / elapsedSec
                        _status.value = EngineStatus.Generating(model.id, model.displayName, model.role, tps)
                        trySend(
                            GenerationEvent(
                                delta = text,
                                tokensPerSec = tps,
                                latencyMs = System.currentTimeMillis() - startTimeMs
                            )
                        )
                    }

                    override fun onComplete() {
                        val elapsedMs = System.currentTimeMillis() - startTimeMs
                        val tps = if (elapsedMs > 0) chunkCount / (elapsedMs / 1000f) else 0f
                        _status.value = EngineStatus.Ready(model.id, model.displayName, model.role, 0L)
                        refreshRamTelemetry()
                        trySend(
                            GenerationEvent(
                                isComplete = true,
                                tokensPerSec = tps,
                                latencyMs = elapsedMs
                            )
                        )
                        close()
                    }

                    override fun onError(message: String) {
                        _status.value = EngineStatus.Error(message)
                        trySend(
                            GenerationEvent(
                                isComplete = true,
                                error = message,
                                latencyMs = System.currentTimeMillis() - startTimeMs
                            )
                        )
                        close()
                    }
                }
            )
        } catch (t: Throwable) {
            val msg = t.message ?: "Native inference failure"
            _status.value = EngineStatus.Error(msg)
            trySend(GenerationEvent(isComplete = true, error = msg))
            close()
        }

        awaitClose {
            runCatching { LlamaBridge.nativeCancelGenerate() }
        }
    }.flowOn(Dispatchers.IO)

    override fun cancelGeneration() {
        runCatching { LlamaBridge.nativeCancelGenerate() }
    }

    /**
     * Llamatik does not expose a standalone kv_cache_clear() JNI method, so under memory pressure
     * we safely cancel generation and evict the loaded model context to reclaim RAM without thrashing.
     */
    override suspend fun clearKvCacheOrEvict(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val hadModel = loadedModelId != null
            if (hadModel) {
                runCatching { LlamaBridge.nativeCancelGenerate() }
                runCatching { LlamaBridge.shutdown() }
                loadedModelId = null
                loadedModelPath = null
                _status.value = EngineStatus.Idle
            }
            refreshRamTelemetry()
            hadModel
        }
    }

    override suspend fun unloadModel() = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching { LlamaBridge.nativeCancelGenerate() }
            runCatching { LlamaBridge.shutdown() }
            loadedModelId = null
            loadedModelPath = null
            _status.value = EngineStatus.Idle
            refreshRamTelemetry()
        }
    }

    private fun formatPromptForArchitecture(
        architecture: String,
        modelName: String,
        systemPrompt: String,
        turns: List<PromptTurn>,
        maxHistoryTurns: Int = 8
    ): String {
        val lowerArch = architecture.lowercase()
        val lowerName = modelName.lowercase()
        val trimmedTurns = turns.takeLast(maxHistoryTurns.coerceIn(1, 8))

        return when {
            lowerArch.contains("gemma") || lowerName.contains("gemma") -> buildString {
                trimmedTurns.forEachIndexed { idx, turn ->
                    if (turn.isUser) {
                        append("<start_of_turn>user\n")
                        if (idx == 0 && systemPrompt.isNotBlank()) {
                            append(systemPrompt).append("\n\n")
                        }
                        append(turn.text).append("<end_of_turn>\n")
                    } else {
                        append("<start_of_turn>model\n").append(turn.text).append("<end_of_turn>\n")
                    }
                }
                append("<start_of_turn>model\n")
            }

            lowerName.contains("llama-3") || lowerName.contains("llama3") -> buildString {
                append("<|begin_of_text|>")
                if (systemPrompt.isNotBlank()) {
                    append("<|start_header_id|>system<|end_header_id|>\n\n")
                    append(systemPrompt).append("<|eot_id|>")
                }
                trimmedTurns.forEach { turn ->
                    val role = if (turn.isUser) "user" else "assistant"
                    append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
                    append(turn.text).append("<|eot_id|>")
                }
                append("<|start_header_id|>assistant<|end_header_id|>\n\n")
            }

            else -> buildString {
                // ChatML works across Qwen2.5, Qwen2.5-Coder, DeepSeek-R1-Distill-Qwen, SmolLM2, Phi, Mistral-ChatML
                if (systemPrompt.isNotBlank()) {
                    append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
                }
                trimmedTurns.forEach { turn ->
                    val role = if (turn.isUser) "user" else "assistant"
                    append("<|im_start|>").append(role).append("\n")
                    append(turn.text).append("<|im_end|>\n")
                }
                append("<|im_start|>assistant\n")
            }
        }
    }
}
