package com.example.engine

import com.example.data.model.GgufModelEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Deterministic mobile RAM / mmap safety policy for bounded GGUF execution.
 * Keeps weights in mmap storage (never compressed APK assets) and caps n_ctx
 * so low-RAM devices (e.g., 4–6 GB Galaxy A16) degrade gracefully instead of OOM-thrashing.
 */
data class HarnessMemoryPolicy(
    val useMmap: Boolean = true,
    val maxContextTokens: Int = 2048,
    val lowRamThresholdMb: Long = 900L,
    val criticalRamThresholdMb: Long = 520L,
    val lowRamContextCap: Int = 1024,
    val criticalContextCap: Int = 512,
    val maxRecursionDepth: Int = 2
) {
    /** Computes a bounded n_ctx obeying available RAM and thermal severity. */
    fun boundContextLength(
        requestedCtx: Int,
        availableRamMb: Long,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL
    ): Int {
        val baseCap = when {
            availableRamMb in 1 until criticalRamThresholdMb -> criticalContextCap
            availableRamMb in 1 until lowRamThresholdMb -> lowRamContextCap
            else -> maxContextTokens
        }
        val thermalCap = when (thermalLevel) {
            ThermalLevel.CRITICAL -> criticalContextCap
            ThermalLevel.THROTTLED -> lowRamContextCap
            ThermalLevel.WARM -> maxContextTokens.coerceAtMost(2048)
            ThermalLevel.NORMAL -> maxContextTokens
        }
        return requestedCtx.coerceAtLeast(256).coerceAtMost(minOf(baseCap, thermalCap))
    }

    /** Returns true when KV cache should be cleared/evicted rather than expanding context. */
    fun shouldEvictKvCache(availableRamMb: Long, thermalLevel: ThermalLevel): Boolean =
        (availableRamMb in 1 until criticalRamThresholdMb) || thermalLevel == ThermalLevel.CRITICAL
}

/**
 * Boring, zero-lock-in inference engine boundary.
 * Android wraps llama.cpp (via Llamatik's LlamaBridge today, or direct C/JNI adapter tomorrow);
 * iOS wraps llama.xcframework with Metal behind the exact same lifecycle contract.
 */
interface InferenceHarness {
    val backendName: String
    val status: StateFlow<EngineStatus>
    val ramTelemetry: StateFlow<RamTelemetry>
    val memoryPolicy: HarnessMemoryPolicy

    fun refreshRamTelemetry()
    suspend fun ensureModelLoaded(model: GgufModelEntity): Result<Long>
    fun streamCompletion(
        model: GgufModelEntity,
        turns: List<PromptTurn>,
        systemPromptOverride: String? = null,
        temperatureOverride: Float? = null,
        topPOverride: Float? = null,
        maxTokensOverride: Int? = null
    ): Flow<GenerationEvent>
    fun cancelGeneration()

    /**
     * Clears or evicts the active KV cache under memory pressure.
     * Implementations without a standalone native kv_clear hook safely cancel & unload context.
     */
    suspend fun clearKvCacheOrEvict(): Boolean
    suspend fun unloadModel()
}
