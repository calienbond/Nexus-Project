package com.example.engine

import java.io.File
import java.util.Locale

enum class DeviceTier(val label: String) {
    LOW_RAM("Entry / Tight RAM"),
    MID_RANGE("Mid-Range Mobile"),
    HIGH_END("Flagship / High RAM")
}

/**
 * Hardware-probed profile computed dynamically for ANY Android phone + ANY loaded GGUF file.
 * Avoids hardcoding Galaxy A16 specs: measures real total/available RAM, CPU cores, thermal state,
 * and on-disk GGUF file size to prevent big.LITTLE stalls, KV blowups, and mmap page-fault thrashing.
 */
data class DeviceAutoTuneProfile(
    val tier: DeviceTier,
    val modelSizeMb: Long,
    val isLargeModel: Boolean,
    val recommendedThreads: Int,
    val recommendedContextTokens: Int,
    val recommendedBatchSize: Int,
    val recommendedMaxTokens: Int,
    val recommendedMaxHistoryTurns: Int,
    val compactPromptMode: Boolean,
    val willThrashMmap: Boolean,
    val summary: String,
    val warning: String? = null
)

object DeviceAutoTuner {

    /**
     * Pure deterministic planner (testable on JVM across simulated phone specs).
     * Never hardcodes a single device model — derives every knob from live hardware telemetry.
     */
    fun compute(
        totalRamMb: Long,
        availableRamMb: Long,
        cpuCores: Int,
        modelSizeMb: Long,
        requestedContextTokens: Int,
        requestedMaxTokens: Int,
        requestedThreads: Int,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
        memoryPolicy: HarnessMemoryPolicy = HarnessMemoryPolicy(),
        allowExtendedResponses: Boolean = false
    ): DeviceAutoTuneProfile {
        val safeCores = cpuCores.coerceAtLeast(2)
        val tier = when {
            totalRamMb in 1..4600 -> DeviceTier.LOW_RAM
            totalRamMb in 4601..8600 -> DeviceTier.MID_RANGE
            totalRamMb > 8600 -> DeviceTier.HIGH_END
            else -> DeviceTier.MID_RANGE
        }

        // 4B Q4/Q3 GGUFs are typically ~1.6–2.8 GB; anything >= 1400 MB triggers big-model mobile rules
        val isLargeModel = modelSizeMb >= 1400L

        // Avoid big.LITTLE stalls: never spin up all 8 cores on mobile CPUs
        val maxPerfThreads = when {
            thermalLevel == ThermalLevel.CRITICAL -> 2
            thermalLevel == ThermalLevel.THROTTLED -> 2
            tier == DeviceTier.LOW_RAM -> minOf(safeCores, if (isLargeModel) 3 else 4)
            tier == DeviceTier.MID_RANGE -> minOf(safeCores, 4)
            else -> minOf(safeCores, if (isLargeModel) 6 else 4)
        }.coerceAtLeast(1)
        val threads = requestedThreads.coerceIn(1, maxPerfThreads)

        // Check honestly if mmap weight file is likely to thrash flash/zRAM
        val ramBudgetForWeightsMb = (availableRamMb * 0.85).toLong()
        val willThrash = availableRamMb > 0L && modelSizeMb > ramBudgetForWeightsMb

        // Context cap combines policy, tier, model size, and thermal severity
        val basePolicyCtx = memoryPolicy.boundContextLength(requestedContextTokens, availableRamMb, thermalLevel)
        val largeModelCtxCap = when {
            willThrash -> 512
            isLargeModel && tier == DeviceTier.LOW_RAM -> 512
            isLargeModel && tier == DeviceTier.MID_RANGE -> 768
            isLargeModel && tier == DeviceTier.HIGH_END -> 1536
            else -> basePolicyCtx
        }
        val finalCtx = if (allowExtendedResponses && !willThrash) {
            requestedContextTokens.coerceIn(512, 4096)
        } else {
            minOf(basePolicyCtx, largeModelCtxCap).coerceAtLeast(256)
        }

        // Batch size trades peak RAM spikes against prefill speed
        val batchSize = when {
            willThrash || thermalLevel == ThermalLevel.CRITICAL -> 128
            isLargeModel && tier == DeviceTier.LOW_RAM -> 128
            isLargeModel && availableRamMb >= 3200L -> 512
            tier == DeviceTier.HIGH_END && availableRamMb >= 4000L -> 512
            else -> 256
        }

        // Shorter reply cap & compact history dramatically cut latency on 4B CPU models
        val maxTokCap = when {
            willThrash -> 192
            thermalLevel == ThermalLevel.CRITICAL -> 192
            allowExtendedResponses -> finalCtx.coerceAtMost(4096)
            thermalLevel == ThermalLevel.THROTTLED -> 256
            isLargeModel && tier != DeviceTier.HIGH_END -> 320
            else -> requestedMaxTokens.coerceAtLeast(192)
        }
        val finalMaxTokens = requestedMaxTokens.coerceAtLeast(128).coerceAtMost(maxTokCap)

        val maxHistoryTurns = when {
            willThrash -> 2
            isLargeModel && tier != DeviceTier.HIGH_END -> 3
            isLargeModel -> 5
            else -> 8
        }
        val compactPrompt = willThrash || (isLargeModel && tier != DeviceTier.HIGH_END)

        val warning = if (willThrash) {
            "Model (${modelSizeMb} MB) exceeds 85% of free RAM (${availableRamMb} MB) — mmap paging may cause severe slowdown. Try IQ4_XS/Q3_K_S or a 1.5B–2B quant."
        } else null

        val summary = String.format(
            Locale.US,
            "%s · %dMB GGUF · %dt · ctx %d · batch %d · %d turns%s",
            tier.label,
            modelSizeMb,
            threads,
            finalCtx,
            batchSize,
            maxHistoryTurns,
            if (willThrash) " · RAM-tight" else ""
        )

        return DeviceAutoTuneProfile(
            tier = tier,
            modelSizeMb = modelSizeMb,
            isLargeModel = isLargeModel,
            recommendedThreads = threads,
            recommendedContextTokens = finalCtx,
            recommendedBatchSize = batchSize,
            recommendedMaxTokens = finalMaxTokens,
            recommendedMaxHistoryTurns = maxHistoryTurns,
            compactPromptMode = compactPrompt,
            willThrashMmap = willThrash,
            summary = summary,
            warning = warning
        )
    }

    /** Convenience helper reading real on-disk GGUF size and JVM CPU count. */
    fun computeForFile(
        file: File,
        ram: RamTelemetry,
        requestedContextTokens: Int,
        requestedMaxTokens: Int,
        requestedThreads: Int,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
        memoryPolicy: HarnessMemoryPolicy = HarnessMemoryPolicy(),
        allowExtendedResponses: Boolean = false
    ): DeviceAutoTuneProfile {
        val sizeMb = if (file.exists()) (file.length() / (1024L * 1024L)).coerceAtLeast(1L) else 0L
        return compute(
            totalRamMb = ram.totalMb,
            availableRamMb = ram.availableMb,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            modelSizeMb = sizeMb,
            requestedContextTokens = requestedContextTokens,
            requestedMaxTokens = requestedMaxTokens,
            requestedThreads = requestedThreads,
            thermalLevel = thermalLevel,
            memoryPolicy = memoryPolicy,
            allowExtendedResponses = allowExtendedResponses
        )
    }
}
