package com.example.engine

import com.example.data.model.GgufModelEntity
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Memory-fit classification computed from real binary GGUF headers (weights + FP16 KV cache/1K)
 * against live device free RAM, total RAM, thermal state, and learned Overseer telemetry.
 */
enum class GgufFitVerdict(val label: String) {
    COMFORTABLE("Fits Easily"),
    BALANCED("Balanced Fit"),
    TIGHT("Tight — Auto-Capped"),
    THRASH_RISK("RAM Tight — Fallback Ladder Ready")
}

/**
 * Prompt template family auto-detected from GGUF metadata (architecture + model name).
 */
enum class UniversalPromptTemplate(val label: String) {
    GEMMA("Gemma"),
    LLAMA3("Llama 3.x"),
    MISTRAL_INST("Mistral [INST]"),
    PHI("Phi-3 / Phi-4"),
    COMMAND_R("Command-R"),
    DEEPSEEK_R1("DeepSeek-R1"),
    CHATML("ChatML (Qwen/SmolLM2/Universal)")
}

/**
 * One rung on the automatic progressive OOM/load fallback ladder used when native llama.cpp
 * fails to initialize a large or quirky GGUF model on the first attempt.
 */
data class GgufFallbackRung(
    val label: String,
    val contextTokens: Int,
    val batchSize: Int,
    val threads: Int,
    val maxTokens: Int,
    val useMmap: Boolean,
    val flashAttention: Boolean = false
)

/**
 * Complete Universal Auto-Tune plan for any LLM GGUF file on any Android phone.
 */
data class UniversalAutoTunePlan(
    val verdict: GgufFitVerdict,
    val modelSizeMb: Long,
    val weightsRamMb: Long,
    val kvCacheMbAtCtx: Int,
    val computeBufferMb: Int,
    val estimatedPeakRamMb: Long,
    val freeRamMb: Long,
    val headroomMb: Long,
    val promptTemplate: UniversalPromptTemplate,
    val recommendedThreads: Int,
    val recommendedContextTokens: Int,
    val recommendedBatchSize: Int,
    val recommendedMaxTokens: Int,
    val recommendedMaxHistoryTurns: Int,
    val recommendedTemperature: Float,
    val recommendedTopP: Float,
    val recommendedRepeatPenalty: Float,
    val useMmap: Boolean,
    val compactPromptMode: Boolean,
    val isMmproj: Boolean,
    val isSplitShard: Boolean,
    val shardIndex: Int? = null,
    val shardTotal: Int? = null,
    val fallbackLadder: List<GgufFallbackRung>,
    val rationale: String,
    val warning: String? = null
)

/**
 * Universal GGUF Auto-Tuner:
 * Reads real GGUF header metadata (quant, architecture, block_count, head_count_kv, KV MB/1K),
 * live Android RAM/CPU/thermals, and optional learned [OverseerTuneProfile] to compute optimal
 * load settings + an automatic fallback ladder for ANY open-weight LLM.
 */
object UniversalGgufAutoTuner {

    private val SHARD_REGEX = Regex("""-(\d{5})-of-(\d{5})\.gguf$""", RegexOption.IGNORE_CASE)

    /** Detects GGUF split-shard naming like `model-00001-of-00003.gguf`. */
    fun detectSplitShard(fileName: String): Pair<Int, Int>? {
        val m = SHARD_REGEX.find(fileName) ?: return null
        val idx = m.groupValues[1].toIntOrNull() ?: return null
        val total = m.groupValues[2].toIntOrNull() ?: return null
        return if (idx in 1..total && total >= 2) idx to total else null
    }

    /** Detects multimodal vision projector GGUFs (`mmproj-*.gguf` or clip/mmproj architecture). */
    fun isMmprojFile(fileName: String, inspection: GgufInspectionResult?): Boolean {
        val lowerName = fileName.lowercase(Locale.US)
        val lowerArch = inspection?.architecture?.lowercase(Locale.US).orEmpty()
        return lowerName.contains("mmproj") ||
            lowerName.contains("clip-vit") ||
            lowerArch == "clip" ||
            lowerArch.contains("mmproj")
    }

    /** Auto-selects the best chat template for any LLM architecture. */
    fun detectPromptTemplate(
        architecture: String,
        modelName: String,
        fileName: String = ""
    ): UniversalPromptTemplate {
        val arch = architecture.lowercase(Locale.US)
        val combined = "$arch ${modelName.lowercase(Locale.US)} ${fileName.lowercase(Locale.US)}"
        return when {
            arch.contains("gemma") || combined.contains("gemma") -> UniversalPromptTemplate.GEMMA
            combined.contains("llama-3") || combined.contains("llama3") || combined.contains("llama_3") ||
                combined.contains("llama 3") || combined.contains("hermes-3") -> UniversalPromptTemplate.LLAMA3
            combined.contains("deepseek-r1") || combined.contains("deepseek_r1") || combined.contains("deepseek r1") ||
                combined.contains("qwq") -> UniversalPromptTemplate.DEEPSEEK_R1
            combined.contains("command-r") || combined.contains("command_r") || arch.contains("command-r") ->
                UniversalPromptTemplate.COMMAND_R
            combined.contains("phi-3") || combined.contains("phi3") || combined.contains("phi-4") ||
                combined.contains("phi4") || arch == "phi3" -> UniversalPromptTemplate.PHI
            combined.contains("mistral") && !combined.contains("chatml") && !combined.contains("zephyr") ->
                UniversalPromptTemplate.MISTRAL_INST
            combined.contains("mixtral") && !combined.contains("chatml") ->
                UniversalPromptTemplate.MISTRAL_INST
            else -> UniversalPromptTemplate.CHATML
        }
    }

    /**
     * Pure deterministic planner (JVM-unit-testable across simulated phones & model headers).
     */
    fun plan(
        fileName: String,
        modelSizeMb: Long,
        inspection: GgufInspectionResult?,
        totalRamMb: Long,
        availableRamMb: Long,
        cpuCores: Int,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
        overseerTune: OverseerTuneProfile? = null,
        requestedContextTokens: Int? = null,
        requestedMaxTokens: Int? = null,
        requestedThreads: Int? = null,
        roleHint: String = "main",
        allowExtendedResponses: Boolean = false,
        rawUncappedStreaming: Boolean = false
    ): UniversalAutoTunePlan {
        val safeCores = cpuCores.coerceAtLeast(2)
        val safeSizeMb = modelSizeMb.coerceAtLeast(1L)
        val freeRam = availableRamMb.coerceAtLeast(0L)
        val arch = inspection?.architecture ?: "llama"
        val modelName = inspection?.modelName ?: fileName
        val nativeCtx = (inspection?.nativeContextLength ?: 4096).coerceIn(256, 32768)
        val isMmproj = isMmprojFile(fileName, inspection)
        val shard = detectSplitShard(fileName)
        val template = detectPromptTemplate(arch, modelName, fileName)

        // Real KV cache cost per 1K tokens from GGUF header (fallback heuristic if missing)
        val kvMbPer1k = (inspection?.estimatedKvCacheMbPer1k ?: estimateFallbackKvMbPer1k(safeSizeMb))
            .coerceIn(4f, 1024f)

        // Weights resident estimate: mmap pages + runtime working set
        val weightsRamMb = (safeSizeMb * 1.04).toLong().coerceAtLeast(16L)
        val computeBufferMb = when {
            safeSizeMb >= 2500L -> 280
            safeSizeMb >= 1400L -> 210
            safeSizeMb >= 700L -> 150
            else -> 96
        }

        // Start from requested / Device tier baseline, scaled by learned Overseer RAM sensitivity
        val baseDesiredCtx = requestedContextTokens
            ?: minOf(nativeCtx, if (freeRam >= 4200L) 3072 else if (freeRam >= 2600L) 2048 else 1024)

        val ramSensitivity = (overseerTune?.learnedRamSensitivity ?: 1.0f).coerceIn(0.75f, 1.5f)
        // Choose largest context from ladder that leaves comfortable headroom above weights+compute
        val baseReserveMb = when {
            thermalLevel == ThermalLevel.CRITICAL -> 900L
            totalRamMb in 1..4600 -> 650L
            totalRamMb in 4601..8600 -> 900L
            else -> 1200L
        }
        val reserveMb = (baseReserveMb * ramSensitivity).toLong()
        val kvBudgetMb = if (freeRam > 0L) (freeRam - weightsRamMb - computeBufferMb - reserveMb).coerceAtLeast(0L) else 256L
        val candidateCtxs = listOf(4096, 3072, 2048, 1536, 1024, 768, 512, 256)
            .filter { it <= nativeCtx && it <= max(baseDesiredCtx, 512) }
            .ifEmpty { listOf(256) }

        val fitCtx = if (rawUncappedStreaming && freeRam > weightsRamMb + computeBufferMb + 384L) {
            baseDesiredCtx.coerceIn(256, nativeCtx)
        } else {
            candidateCtxs.firstOrNull { ctx ->
                val kvCost = ((ctx / 1024f) * kvMbPer1k).roundToInt()
                kvCost <= kvBudgetMb
            } ?: when {
                freeRam in 1..(weightsRamMb + 256L) -> 256
                else -> 512
            }
        }

        val finalCtx = when {
            allowExtendedResponses && !rawUncappedStreaming && freeRam > weightsRamMb + computeBufferMb + 512L ->
                fitCtx.coerceIn(512, minOf(nativeCtx, 4096))
            else -> fitCtx.coerceIn(256, nativeCtx)
        }

        val kvCacheMbAtCtx = ((finalCtx / 1024f) * kvMbPer1k).roundToInt().coerceAtLeast(4)
        val estimatedPeakRamMb = weightsRamMb + kvCacheMbAtCtx + computeBufferMb
        val headroomMb = freeRam - estimatedPeakRamMb

        val verdict = when {
            freeRam == 0L -> GgufFitVerdict.BALANCED
            headroomMb < 0L || safeSizeMb > (freeRam * 0.85).toLong() -> GgufFitVerdict.THRASH_RISK
            headroomMb < 500L -> GgufFitVerdict.TIGHT
            headroomMb < 1400L -> GgufFitVerdict.BALANCED
            else -> GgufFitVerdict.COMFORTABLE
        }

        // Thread ceiling respects thermal throttling and mobile big.LITTLE topology
        val maxSafeThreads = when {
            thermalLevel == ThermalLevel.CRITICAL -> 2
            thermalLevel == ThermalLevel.THROTTLED -> 2
            verdict == GgufFitVerdict.THRASH_RISK -> minOf(safeCores, 3)
            totalRamMb in 1..4600 -> minOf(safeCores, if (safeSizeMb >= 1400L) 3 else 4)
            totalRamMb > 8600 && safeSizeMb >= 1400L -> minOf(safeCores, 6)
            else -> minOf(safeCores, 4)
        }.coerceAtLeast(1)

        val desiredThreads = requestedThreads ?: maxSafeThreads
        val threads = desiredThreads.coerceIn(1, maxSafeThreads)

        // Batch size scales prefill throughput vs peak allocation
        val batchSize = when {
            verdict == GgufFitVerdict.THRASH_RISK || thermalLevel == ThermalLevel.CRITICAL -> 64
            verdict == GgufFitVerdict.TIGHT -> 128
            verdict == GgufFitVerdict.COMFORTABLE && freeRam >= 3600L -> 512
            else -> 256
        }

        // Output token cap
        val maxTokDefault = when {
            rawUncappedStreaming && verdict != GgufFitVerdict.THRASH_RISK && thermalLevel != ThermalLevel.CRITICAL ->
                OptInPipelineEngine.RAW_UNCAPPED_OUTPUT_SENTINEL
            verdict == GgufFitVerdict.THRASH_RISK || thermalLevel == ThermalLevel.CRITICAL -> 192
            verdict == GgufFitVerdict.TIGHT -> 320
            allowExtendedResponses -> minOf(finalCtx, 2048)
            else -> (requestedMaxTokens ?: overseerTune?.targetMaxTokens ?: 512).coerceIn(192, minOf(finalCtx, 1024))
        }

        val maxHistoryTurns = when {
            verdict == GgufFitVerdict.THRASH_RISK -> 2
            verdict == GgufFitVerdict.TIGHT -> 4
            finalCtx >= 2048 -> 8
            else -> 5
        }

        // Role-aware sampling defaults adjusted by learned Overseer temperature delta
        val lowerRole = roleHint.lowercase(Locale.US)
        val tempDelta = overseerTune?.targetTempDelta ?: 0.0f
        val (baseTemp, topP, repPen) = when {
            lowerRole.contains("coder") -> Triple(0.25f, 0.90f, 1.08f)
            lowerRole.contains("reason") || template == UniversalPromptTemplate.DEEPSEEK_R1 -> Triple(0.45f, 0.92f, 1.06f)
            else -> Triple(0.68f, 0.92f, 1.10f)
        }
        val temp = (baseTemp + tempDelta).coerceIn(0.05f, 1.5f)

        val compactPrompt = verdict == GgufFitVerdict.THRASH_RISK || verdict == GgufFitVerdict.TIGHT
        val useMmap = true // Always default mmap on Android for huge weight files

        // Progressive fallback ladder: if rung 0 fails in native llama.cpp, retry smaller rungs automatically
        val ladder = buildList {
            add(GgufFallbackRung("Primary", finalCtx, batchSize, threads, maxTokDefault, useMmap = true))
            val safeCtx1 = minOf(finalCtx, 1024)
            if (safeCtx1 < finalCtx || batchSize > 128) {
                add(GgufFallbackRung("Step-Down", safeCtx1, minOf(batchSize, 128), minOf(threads, 3), minOf(maxTokDefault, 384), useMmap = true))
            }
            add(GgufFallbackRung("Safe-RAM", minOf(finalCtx, 512), 64, 2, minOf(maxTokDefault, 256), useMmap = true))
            add(GgufFallbackRung("Ultra-Minimal", 256, 32, 1, 128, useMmap = false))
        }.distinctBy { Triple(it.contextTokens, it.batchSize, it.useMmap) }

        val warning = when {
            isMmproj -> "Detected mmproj vision projector — routed to MMPROJ Vision Slot (not a standalone text LLM)."
            shard != null -> "Detected split GGUF shard ${shard.first}/${shard.second}. Stage all shards before loading."
            verdict == GgufFitVerdict.THRASH_RISK ->
                "Peak est. ${estimatedPeakRamMb} MB exceeds free RAM (${freeRam} MB). Fallback ladder ready; Q3_K_S / IQ4_XS / smaller quant recommended."
            else -> null
        }

        val rationale = String.format(
            Locale.US,
            "%s · %s · %dMB (KV ~%dMB @ ctx %d) · %dt · batch %d · peak %dMB / %dMB free",
            verdict.label,
            template.label,
            safeSizeMb,
            kvCacheMbAtCtx,
            finalCtx,
            threads,
            batchSize,
            estimatedPeakRamMb,
            freeRam
        )

        return UniversalAutoTunePlan(
            verdict = verdict,
            modelSizeMb = safeSizeMb,
            weightsRamMb = weightsRamMb,
            kvCacheMbAtCtx = kvCacheMbAtCtx,
            computeBufferMb = computeBufferMb,
            estimatedPeakRamMb = estimatedPeakRamMb,
            freeRamMb = freeRam,
            headroomMb = headroomMb,
            promptTemplate = template,
            recommendedThreads = threads,
            recommendedContextTokens = finalCtx,
            recommendedBatchSize = batchSize,
            recommendedMaxTokens = maxTokDefault,
            recommendedMaxHistoryTurns = maxHistoryTurns,
            recommendedTemperature = temp,
            recommendedTopP = topP,
            recommendedRepeatPenalty = repPen,
            useMmap = useMmap,
            compactPromptMode = compactPrompt,
            isMmproj = isMmproj,
            isSplitShard = shard != null,
            shardIndex = shard?.first,
            shardTotal = shard?.second,
            fallbackLadder = ladder,
            rationale = rationale,
            warning = warning
        )
    }

    /** Convenience helper inspecting a real file on disk before planning. */
    fun planForFile(
        file: File,
        ram: RamTelemetry,
        thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
        overseerTune: OverseerTuneProfile? = null,
        requestedContextTokens: Int? = null,
        requestedMaxTokens: Int? = null,
        requestedThreads: Int? = null,
        roleHint: String = "main",
        allowExtendedResponses: Boolean = false,
        rawUncappedStreaming: Boolean = false,
        deepInspect: Boolean = false
    ): UniversalAutoTunePlan {
        val inspection = if (file.exists() && file.isFile) {
            runCatching {
                if (deepInspect) GgufMetadataParser.inspectDeep(file) else GgufMetadataParser.inspect(file)
            }.getOrNull()
        } else null
        val sizeMb = if (file.exists()) (file.length() / (1024L * 1024L)).coerceAtLeast(1L) else 1L
        return plan(
            fileName = file.name,
            modelSizeMb = sizeMb,
            inspection = inspection,
            totalRamMb = ram.totalMb,
            availableRamMb = ram.availableMb,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            thermalLevel = thermalLevel,
            overseerTune = overseerTune,
            requestedContextTokens = requestedContextTokens,
            requestedMaxTokens = requestedMaxTokens,
            requestedThreads = requestedThreads,
            roleHint = roleHint,
            allowExtendedResponses = allowExtendedResponses,
            rawUncappedStreaming = rawUncappedStreaming
        )
    }

    /** Applies the computed plan cleanly onto a [GgufModelEntity] without mutating its identity/path. */
    fun applyPlanToEntity(entity: GgufModelEntity, plan: UniversalAutoTunePlan): GgufModelEntity =
        entity.copy(
            contextLength = plan.recommendedContextTokens,
            maxTokens = if (plan.recommendedMaxTokens == OptInPipelineEngine.RAW_UNCAPPED_OUTPUT_SENTINEL) {
                entity.maxTokens.coerceAtLeast(512)
            } else {
                plan.recommendedMaxTokens
            },
            threads = plan.recommendedThreads,
            temperature = plan.recommendedTemperature,
            topP = plan.recommendedTopP,
            repeatPenalty = plan.recommendedRepeatPenalty
        )

    private fun estimateFallbackKvMbPer1k(modelSizeMb: Long): Float = when {
        modelSizeMb >= 4000L -> 128f
        modelSizeMb >= 2000L -> 64f
        modelSizeMb >= 900L -> 32f
        else -> 16f
    }

    /** Formats a chat conversation cleanly for ANY detected open-weight LLM template. */
    fun formatPrompt(
        template: UniversalPromptTemplate,
        systemPrompt: String,
        turns: List<PromptTurn>,
        maxHistoryTurns: Int = 8
    ): String {
        val trimmed = turns.takeLast(maxHistoryTurns.coerceIn(1, 16))
        return when (template) {
            UniversalPromptTemplate.GEMMA -> buildString {
                trimmed.forEachIndexed { idx, turn ->
                    if (turn.isUser) {
                        append("<start_of_turn>user\n")
                        if (idx == 0 && systemPrompt.isNotBlank()) append(systemPrompt).append("\n\n")
                        append(turn.text).append("<end_of_turn>\n")
                    } else {
                        append("<start_of_turn>model\n").append(turn.text).append("<end_of_turn>\n")
                    }
                }
                append("<start_of_turn>model\n")
            }

            UniversalPromptTemplate.LLAMA3 -> buildString {
                append("<|begin_of_text|>")
                if (systemPrompt.isNotBlank()) {
                    append("<|start_header_id|>system<|end_header_id|>\n\n")
                    append(systemPrompt).append("<|eot_id|>")
                }
                trimmed.forEach { turn ->
                    val role = if (turn.isUser) "user" else "assistant"
                    append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
                    append(turn.text).append("<|eot_id|>")
                }
                append("<|start_header_id|>assistant<|end_header_id|>\n\n")
            }

            UniversalPromptTemplate.MISTRAL_INST -> buildString {
                val firstUserIdx = trimmed.indexOfFirst { it.isUser }
                trimmed.forEachIndexed { idx, turn ->
                    if (turn.isUser) {
                        append("[INST] ")
                        if (idx == firstUserIdx && systemPrompt.isNotBlank()) {
                            append(systemPrompt).append("\n\n")
                        }
                        append(turn.text).append(" [/INST]")
                    } else {
                        append(" ").append(turn.text).append("</s>")
                    }
                }
            }

            UniversalPromptTemplate.PHI -> buildString {
                if (systemPrompt.isNotBlank()) {
                    append("<|system|>\n").append(systemPrompt).append("<|end|>\n")
                }
                trimmed.forEach { turn ->
                    val role = if (turn.isUser) "user" else "assistant"
                    append("<|").append(role).append("|>\n").append(turn.text).append("<|end|>\n")
                }
                append("<|assistant|>\n")
            }

            UniversalPromptTemplate.COMMAND_R -> buildString {
                if (systemPrompt.isNotBlank()) {
                    append("<|START_OF_TURN_TOKEN|><|SYSTEM_TOKEN|>").append(systemPrompt).append("<|END_OF_TURN_TOKEN|>")
                }
                trimmed.forEach { turn ->
                    val tok = if (turn.isUser) "<|USER_TOKEN|>" else "<|CHATBOT_TOKEN|>"
                    append("<|START_OF_TURN_TOKEN|>").append(tok).append(turn.text).append("<|END_OF_TURN_TOKEN|>")
                }
                append("<|START_OF_TURN_TOKEN|><|CHATBOT_TOKEN|>")
            }

            UniversalPromptTemplate.DEEPSEEK_R1 -> buildString {
                if (systemPrompt.isNotBlank()) {
                    append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
                }
                trimmed.forEach { turn ->
                    val role = if (turn.isUser) "user" else "assistant"
                    append("<|im_start|>").append(role).append("\n").append(turn.text).append("<|im_end|>\n")
                }
                append("<|im_start|>assistant\n")
            }

            UniversalPromptTemplate.CHATML -> buildString {
                if (systemPrompt.isNotBlank()) {
                    append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
                }
                trimmed.forEach { turn ->
                    val role = if (turn.isUser) "user" else "assistant"
                    append("<|im_start|>").append(role).append("\n").append(turn.text).append("<|im_end|>\n")
                }
                append("<|im_start|>assistant\n")
            }
        }
    }
}
