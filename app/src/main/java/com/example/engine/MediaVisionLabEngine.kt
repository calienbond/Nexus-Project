package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * Free Offline Photo & Video Vision Lab (OCR, QR/Barcodes, Labels, Video Keyframes).
 *
 * Strictly uses **bundled standalone `com.google.mlkit:*` artifacts**
 * (`text-recognition:16.0.1`, `barcode-scanning:17.3.0`, `image-labeling:17.0.9`) —
 * **ZERO `com.google.android.gms:play-services-mlkit-*`**, so de-Googled / GrapheneOS
 * nodes run truly detached in Air-Gap mode.
 */
enum class MediaSourceKind { PHOTO, VIDEO }

data class MediaLabelFinding(
    val label: String,
    val confidence: Float
)

data class MediaAnalysisReport(
    val sourceKind: MediaSourceKind,
    val durationMs: Long = 0L,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val frameCount: Int = 1,
    val ocrLines: List<String> = emptyList(),
    val qrPayloads: List<String> = emptyList(),
    val labels: List<MediaLabelFinding> = emptyList(),
    val statusNote: String
) {
    val shellPayloads: List<String>
        get() = qrPayloads.filter { it.startsWith("FBSHELL1|") }
    val handshakePayloads: List<String>
        get() = qrPayloads.filter { it.startsWith("NXHAND1|") }

    fun toGgufPromptBlock(): String = buildString {
        appendLine("[OFFLINE VISION LAB — ${sourceKind.name}, $frameCount frame(s)]")
        if (labels.isNotEmpty()) {
            appendLine("Labels: " + labels.joinToString(", ") { "${it.label} (${(it.confidence * 100).toInt()}%)" })
        }
        if (ocrLines.isNotEmpty()) {
            appendLine("OCR Text:")
            ocrLines.forEach { appendLine("- $it") }
        }
        if (qrPayloads.isNotEmpty()) {
            appendLine("QR/Barcodes:")
            qrPayloads.forEach { appendLine("- $it") }
        }
        appendLine("Note: $statusNote")
    }
}

object MediaVisionLabEngine {
    const val MAX_VIDEO_KEYFRAMES = 6

    /**
     * Pure-Kotlin deduplication & report synthesis (JVM-testable without Android runtime).
     */
    fun buildReport(
        sourceKind: MediaSourceKind,
        durationMs: Long = 0L,
        widthPx: Int = 0,
        heightPx: Int = 0,
        frameCount: Int = 1,
        rawOcrBlocks: List<String>,
        rawQrPayloads: List<String>,
        rawLabels: List<MediaLabelFinding>,
        statusNote: String = "Bundled standalone ML Kit offline analysis complete (de-Googled/Air-Gap safe; no Play Services ML Kit)."
    ): MediaAnalysisReport {
        val dedupOcr = rawOcrBlocks
            .flatMap { it.lines() }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val dedupQr = rawQrPayloads.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val topLabels = rawLabels
            .groupBy { it.label.trim().lowercase() }
            .map { (_, items) -> items.maxBy { it.confidence } }
            .sortedByDescending { it.confidence }
            .take(8)
        return MediaAnalysisReport(
            sourceKind = sourceKind,
            durationMs = durationMs,
            widthPx = widthPx,
            heightPx = heightPx,
            frameCount = frameCount.coerceAtLeast(1),
            ocrLines = dedupOcr,
            qrPayloads = dedupQr,
            labels = topLabels,
            statusNote = statusNote
        )
    }

    /** Computes evenly spaced millisecond timestamps for up to [MAX_VIDEO_KEYFRAMES] frames. */
    fun keyframeTimestampsMs(durationMs: Long, maxFrames: Int = MAX_VIDEO_KEYFRAMES): List<Long> {
        if (durationMs <= 0L) return listOf(0L)
        val count = maxFrames.coerceIn(1, MAX_VIDEO_KEYFRAMES)
        if (count == 1) return listOf(0L)
        val step = durationMs / count
        return List(count) { idx -> (idx * step).coerceAtMost(durationMs) }
    }
}

object AndroidMediaVisionRunner {

    /**
     * Runs bundled standalone ML Kit OCR, Barcode/QR, and Image Labeling against a photo or video URI.
     * Video keyframes are decoded strictly in-memory and recycled immediately (zero leftover temp files).
     */
    fun analyzeUri(context: Context, uri: Uri, isVideo: Boolean): MediaAnalysisReport {
        val ocr = mutableListOf<String>()
        val qr = mutableListOf<String>()
        val labels = mutableListOf<MediaLabelFinding>()
        var durationMs = 0L
        var width = 0
        var height = 0
        var framesRead = 0

        val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val barcodeScanner = BarcodeScanning.getClient()
        val imageLabeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)

        fun processInputImage(image: InputImage) {
            runCatching {
                val t = Tasks.await(textRecognizer.process(image), 8, TimeUnit.SECONDS)
                if (t.text.isNotBlank()) ocr += t.text
            }
            runCatching {
                val codes = Tasks.await(barcodeScanner.process(image), 8, TimeUnit.SECONDS)
                codes.mapNotNull { it.rawValue }.forEach { qr += it }
            }
            runCatching {
                val lbls = Tasks.await(imageLabeler.process(image), 8, TimeUnit.SECONDS)
                lbls.forEach { labels += MediaLabelFinding(it.text, it.confidence) }
            }
        }

        try {
            if (isVideo) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val timesMs = MediaVisionLabEngine.keyframeTimestampsMs(durationMs)
                    for (tMs in timesMs) {
                        val bmp: Bitmap? = retriever.getFrameAtTime(tMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (bmp != null) {
                            try {
                                framesRead++
                                processInputImage(InputImage.fromBitmap(bmp, 0))
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            } else {
                val img = InputImage.fromFilePath(context, uri)
                width = img.width
                height = img.height
                framesRead = 1
                processInputImage(img)
            }
        } finally {
            runCatching { textRecognizer.close() }
            runCatching { barcodeScanner.close() }
            runCatching { imageLabeler.close() }
        }

        return MediaVisionLabEngine.buildReport(
            sourceKind = if (isVideo) MediaSourceKind.VIDEO else MediaSourceKind.PHOTO,
            durationMs = durationMs,
            widthPx = width,
            heightPx = height,
            frameCount = framesRead.coerceAtLeast(1),
            rawOcrBlocks = ocr,
            rawQrPayloads = qr,
            rawLabels = labels
        )
    }
}
