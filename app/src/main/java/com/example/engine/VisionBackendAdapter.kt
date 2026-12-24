package com.example.engine

import com.example.forge.AttachedImageSummary
import com.example.forge.VisualSignature

/**
 * Clean multimodal abstraction layer decoupling LocalForge's image decoders, Photo Lab dHash learner,
 * and staged mmproj slot from the underlying on-device inference runtime.
 *
 * Today `com.llamatik:library:1.10.1` runs text-only inference, so [TelemetryOnlyVisionBackend] is active.
 * When a native multimodal runtime replaces llamatik, swap in an implementation returning
 * [VisionEncodingResult.NativeEmbedding] with a single toggle.
 */
sealed interface VisionEncodingResult {
    data class TelemetryText(
        val promptBlock: String,
        val backendName: String,
        val mmprojStaged: Boolean
    ) : VisionEncodingResult

    data class NativeEmbedding(
        val embeddingRef: String,
        val dimension: Int,
        val promptHint: String
    ) : VisionEncodingResult
}

interface VisionBackendAdapter {
    val backendId: String
    val displayName: String
    val supportsNativeEmbeddings: Boolean

    fun encode(
        image: AttachedImageSummary,
        signature: VisualSignature?,
        mmprojSlot: MmprojVisionSlot?
    ): VisionEncodingResult
}

/** Active offline adapter for text-only llamatik runtime. */
class TelemetryOnlyVisionBackend : VisionBackendAdapter {
    override val backendId: String = "llamatik_telemetry_text"
    override val displayName: String = "Telemetry-to-Text (llamatik text-only)"
    override val supportsNativeEmbeddings: Boolean = false

    override fun encode(
        image: AttachedImageSummary,
        signature: VisualSignature?,
        mmprojSlot: MmprojVisionSlot?
    ): VisionEncodingResult {
        val sb = StringBuilder(image.toPromptContext())
        if (signature != null) {
            sb.append("\nBotanical/Texture: ExG=${String.format(java.util.Locale.US, "%+.2f", signature.excessGreenIndex)}, ")
            sb.append("Detail=${signature.edgeDensity.toInt()}, Hint=${signature.botanicalHint}")
        }
        if (mmprojSlot != null) {
            sb.append("\n[mmproj staged: ${mmprojSlot.fileName} (${mmprojSlot.architecture}) — awaiting native vision runtime]")
        }
        return VisionEncodingResult.TelemetryText(
            promptBlock = sb.toString(),
            backendName = displayName,
            mmprojStaged = mmprojSlot != null
        )
    }
}

object VisionBackendRegistry {
    val activeAdapter: VisionBackendAdapter = TelemetryOnlyVisionBackend()

    fun statusSummary(mmprojSlot: MmprojVisionSlot?): String = when {
        activeAdapter.supportsNativeEmbeddings -> "Native multimodal active"
        mmprojSlot != null -> "mmproj staged (${mmprojSlot.architecture}) · runtime text-only"
        else -> "Telemetry-to-Text active · stage an mmproj in Vault"
    }
}
