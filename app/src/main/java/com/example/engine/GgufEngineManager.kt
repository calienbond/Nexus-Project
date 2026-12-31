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

    @Volatile
    private var currentThermalLevel: ThermalLevel = ThermalLevel.NORMAL

    fun setThermalLevel(level: ThermalLevel) {
        currentThermalLevel = level
    }

    @Volatile
    private var currentOverseerTune: OverseerTuneProfile? = null

    fun setOverseerTuneProfile(profile: OverseerTuneProfile?) {
        currentOverseerTune = profile
    }

    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Idle)
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _ramTelemetry = MutableStateFlow(readRamTelemetry())
    override val ramTelemetry: StateFlow<RamTelemetry> = _ramTelemetry.asStateFlow()

    private val _lastAutoTuneProfile = MutableStateFlow<DeviceAutoTuneProfile?>(null)
    val lastAutoTuneProfile: StateFlow<DeviceAutoTuneProfile?> = _lastAutoTuneProfile.asStateFlow()

    private val _lastUniversalPlan = MutableStateFlow<UniversalAutoTunePlan?>(null)
    val lastUniversalPlan: StateFlow<UniversalAutoTunePlan?> = _lastUniversalPlan.asStateFlow()

    private val _lastLoadedRungLabel = MutableStateFlow<String?>(null)
    val lastLoadedRungLabel: StateFlow<String?> = _lastLoadedRungLabel.asStateFlow()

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
                    thermalLevel = currentThermalLevel,
                    memoryPolicy = memoryPolicy,
                    allowExtendedResponses = allowExtendedResponses
                )
                _lastAutoTuneProfile.value = autoTune

                val universalPlan = UniversalGgufAutoTuner.planForFile(
                    file = file,
                    ram = ramNow,
                    thermalLevel = currentThermalLevel,
                    overseerTune = currentOverseerTune,
                    requestedContextTokens = model.contextLength,
                    requestedMaxTokens = model.maxTokens,
                    requestedThreads = model.threads,
                    roleHint = model.role,
                    allowExtendedResponses = allowExtendedResponses,
                    rawUncappedStreaming = rawUncappedStreaming,
                    deepInspect = false
                )
                _lastUniversalPlan.value = universalPlan

                if (universalPlan.isMmproj) {
                    val err = "${model.fileName} is an mmproj vision projector, not a standalone text LLM. Load it in the MMPROJ slot."
                    _status.value = EngineStatus.Error(err)
                    return@withContext Result.failure(IllegalStateException(err))
                }

                val startNs = System.nanoTime()
                var initialized = false
                var succeededRung: GgufFallbackRung? = null
                for (rung in universalPlan.fallbackLadder) {
                    runCatching {
                        LlamaBridge.updateGenerateParams(
                            temperature = model.temperature,
                            maxTokens = rung.maxTokens,
                            topP = model.topP,
                            topK = 40,
                            repeatPenalty = model.repeatPenalty,
                            contextLength = rung.contextTokens,
                            numThreads = rung.threads,
                            useMmap = rung.useMmap,
                            flashAttention = rung.flashAttention,
                            batchSize = rung.batchSize
                        )
                    }
                    val ok = runCatching { LlamaBridge.initGenerateModel(file.absolutePath) }.getOrDefault(false)
                    if (ok) {
                        initialized = true
                        succeededRung = rung
                        break
                    } else {
                        runCatching { LlamaBridge.shutdown() }
                    }
                }
                if (!initialized) {
                    val err = "llama.cpp failed across all ${universalPlan.fallbackLadder.size} auto-tune fallback rungs for ${model.displayName}. Free RAM or use a smaller quant (Q3_K_S / IQ4_XS)."
                    _status.value = EngineStatus.Error(err)
                    return@withContext Result.failure(IllegalStateException(err))
                }

                val loadMs = (System.nanoTime() - startNs) / 1_000_000L
                loadedModelId = model.id
                loadedModelPath = model.filePath
                _lastLoadedRungLabel.value = succeededRung?.label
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
            thermalLevel = currentThermalLevel,
            memoryPolicy = memoryPolicy,
            allowExtendedResponses = allowExtendedResponses
        )
        _lastAutoTuneProfile.value = autoTune

        val universalPlan = UniversalGgufAutoTuner.planForFile(
            file = File(model.filePath),
            ram = ramNow,
            thermalLevel = currentThermalLevel,
            overseerTune = currentOverseerTune,
            requestedContextTokens = model.contextLength,
            requestedMaxTokens = maxTokensOverride ?: model.maxTokens,
            requestedThreads = model.threads,
            roleHint = model.role,
            allowExtendedResponses = allowExtendedResponses,
            rawUncappedStreaming = rawUncappedStreaming,
            deepInspect = false
        )
        _lastUniversalPlan.value = universalPlan

        val baseSystem = systemPromptOverride?.takeIf { it.isNotBlank() } ?: model.systemPrompt
        val atlasSystem = ModelCapabilityAtlas.ensureAttached(
            systemPrompt = baseSystem,
            role = model.role,
            compact = universalPlan.compactPromptMode
        )
        val effectiveSystem = if (universalPlan.compactPromptMode && atlasSystem.length > 980) {
            atlasSystem.take(980)
        } else {
            atlasSystem
        }
        val formattedPrompt = UniversalGgufAutoTuner.formatPrompt(
            template = universalPlan.promptTemplate,
            systemPrompt = effectiveSystem,
            turns = turns,
            maxHistoryTurns = universalPlan.recommendedMaxHistoryTurns
        )

        val startTimeMs = System.currentTimeMillis()
        var chunkCount = 0

        _status.value = EngineStatus.Generating(model.id, model.displayName, model.role, 0f)

        try {
            runCatching {
                LlamaBridge.updateGenerateParams(
                    temperature = temperatureOverride ?: model.temperature,
                    maxTokens = universalPlan.recommendedMaxTokens,
                    topP = topPOverride ?: model.topP,
                    topK = 40,
                    repeatPenalty = model.repeatPenalty,
                    contextLength = universalPlan.recommendedContextTokens,
                    numThreads = universalPlan.recommendedThreads,
                    useMmap = universalPlan.useMmap,
                    flashAttention = false,
                    batchSize = universalPlan.recommendedBatchSize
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
}
