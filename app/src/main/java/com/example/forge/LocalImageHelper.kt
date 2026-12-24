package com.example.forge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class AttachedImageSummary(
    val id: String,
    val displayName: String,
    val localCachePath: String,
    val widthPx: Int,
    val heightPx: Int,
    val sizeBytes: Long,
    val dominantHex: String,
    val brightnessLabel: String,
    val paletteHexes: List<String> = emptyList(),
    val contrastLabel: String = "Balanced",
    val textureLabel: String = "Moderate",
    val formatLabel: String = "image",
    val decoderLabel: String = "BitmapFactory"
) {
    val orientationLabel: String
        get() = when {
            widthPx > (heightPx * 1.15f) -> "landscape"
            heightPx > (widthPx * 1.15f) -> "portrait"
            else -> "square"
        }

    fun toPromptContext(): String = buildString {
        append("[ATTACHED IMAGE: $displayName | ${widthPx}x${heightPx}px ($orientationLabel) | ")
        append("format: $formatLabel | decoder: $decoderLabel | dominant $dominantHex")
        if (paletteHexes.isNotEmpty()) {
            append(" | palette: ${paletteHexes.joinToString(", ")}")
        }
        append(" | tone: $brightnessLabel | contrast: $contrastLabel | detail: $textureLabel | ")
        append("note: text-only GGUF receives decoded telemetry only; raw pixels require mmproj vision weights]")
    }
}

/**
 * Zero-permission Android Photo Picker helper.
 * Reads the picked URI stream ONCE into a temporary cache file (fixes single-shot Photo Picker
 * failures on Android 13–16 / Samsung Gallery), decodes JPEG/PNG/WebP/HEIC/HEIF/AVIF via
 * ImageDecoder (API 28+, ALLOCATOR_SOFTWARE, EXIF-aware) with BitmapFactory fallback,
 * downsamples safely to prevent OOM on Galaxy A16 5G, and extracts rich factual visual telemetry.
 */
object LocalImageHelper {

    suspend fun importPickedImageToCache(
        context: Context,
        uri: Uri,
        id: String
    ): Result<AttachedImageSummary> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "attached_images").apply { mkdirs() }
        val tempFile = File(cacheDir, "${id}_src.tmp")
        runCatching {
            val displayName = resolveDisplayName(context, uri) ?: "photo_${System.currentTimeMillis()}.jpg"
            val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            val formatLabel = mimeType.substringAfter('/', "").uppercase().ifBlank {
                displayName.substringAfterLast('.', "IMAGE").uppercase()
            }

            copyUriOnceToFile(context, uri, tempFile)

            val decoded = decodeFileSafely(tempFile, maxDimTarget = 1024)
            val bitmap = decoded.bitmap
            val outFile = File(cacheDir, "${id}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }

            val stats = analyzeBitmapStats(bitmap)
            bitmap.recycle()

            AttachedImageSummary(
                id = id,
                displayName = displayName,
                localCachePath = outFile.absolutePath,
                widthPx = decoded.rawWidth,
                heightPx = decoded.rawHeight,
                sizeBytes = outFile.length(),
                dominantHex = stats.dominantHex,
                brightnessLabel = stats.brightnessLabel,
                paletteHexes = stats.paletteHexes,
                contrastLabel = stats.contrastLabel,
                textureLabel = stats.textureLabel,
                formatLabel = formatLabel,
                decoderLabel = decoded.decoderLabel
            )
        }.also {
            tempFile.delete()
        }
    }

    suspend fun importPickedImageToWorkspace(
        context: Context,
        uri: Uri,
        workspaceDir: File
    ): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "forge_img_${System.currentTimeMillis()}.tmp")
        runCatching {
            val rawName = resolveDisplayName(context, uri) ?: "image_${System.currentTimeMillis()}.jpg"
            val safeBase = rawName.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "image" }
            val ext = rawName.substringAfterLast('.', "jpg").lowercase()
            val outExt = if (ext in setOf("png", "jpg", "jpeg", "webp")) ext else "jpg"
            val safeName = "$safeBase.$outExt"

            val assetsDir = File(workspaceDir, "assets").apply { mkdirs() }
            val outFile = File(assetsDir, safeName)

            copyUriOnceToFile(context, uri, tempFile)
            val decoded = decodeFileSafely(tempFile, maxDimTarget = 1440)
            val compressFmt = if (outExt == "png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            FileOutputStream(outFile).use { fos ->
                decoded.bitmap.compress(compressFmt, 88, fos)
            }
            decoded.bitmap.recycle()

            "assets/$safeName" to outFile.length()
        }.also {
            tempFile.delete()
        }
    }

    private fun copyUriOnceToFile(context: Context, uri: Uri, dest: File) {
        val resolver = context.contentResolver
        val copiedFromStream = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (!copiedFromStream || dest.length() == 0L) {
            // Fallback: openFileDescriptor for Photo Picker providers that dislike double-buffered streams
            val pfd = resolver.openFileDescriptor(uri, "r")
                ?: error("Could not open selected photo (provider denied read)")
            pfd.use { descriptor ->
                java.io.FileInputStream(descriptor.fileDescriptor).use { fis ->
                    FileOutputStream(dest).use { fos ->
                        fis.copyTo(fos, bufferSize = 32 * 1024)
                    }
                }
            }
        }
        if (dest.length() == 0L) {
            error("Selected photo file was empty (0 bytes)")
        }
    }

    private data class DecodedBitmapResult(
        val bitmap: Bitmap,
        val rawWidth: Int,
        val rawHeight: Int,
        val decoderLabel: String
    )

    private fun decodeFileSafely(file: File, maxDimTarget: Int): DecodedBitmapResult {
        var rawW = 0
        var rawH = 0
        var imageDecoderError: String? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val result = runCatching {
                val source = ImageDecoder.createSource(file)
                val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    // Force software allocator so pixel telemetry & JPEG compression never throw on HARDWARE bitmaps.
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    rawW = info.size.width.coerceAtLeast(1)
                    rawH = info.size.height.coerceAtLeast(1)
                    val maxDim = max(rawW, rawH)
                    if (maxDim > maxDimTarget) {
                        val scale = maxDimTarget.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            (rawW * scale).roundToInt().coerceAtLeast(1),
                            (rawH * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
                DecodedBitmapResult(
                    bitmap = bmp,
                    rawWidth = rawW.coerceAtLeast(bmp.width),
                    rawHeight = rawH.coerceAtLeast(bmp.height),
                    decoderLabel = "ImageDecoder (HEIC/WebP/EXIF)"
                )
            }
            if (result.isSuccess) return result.getOrThrow()
            imageDecoderError = result.exceptionOrNull()?.message
        }

        // Fallback: BitmapFactory on the already-copied single temp file
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            val extra = if (!imageDecoderError.isNullOrBlank()) " ($imageDecoderError)" else ""
            error("Unsupported or corrupted image format$extra")
        }
        val bW = bounds.outWidth
        val bH = bounds.outHeight
        val maxDim = max(bW, bH)
        var sampleSize = 1
        while (maxDim / sampleSize > maxDimTarget) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: error("Decoder could not read image pixels")
        return DecodedBitmapResult(
            bitmap = bmp,
            rawWidth = bW,
            rawHeight = bH,
            decoderLabel = "BitmapFactory"
        )
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private data class VisualStats(
        val dominantHex: String,
        val brightnessLabel: String,
        val paletteHexes: List<String>,
        val contrastLabel: String,
        val textureLabel: String
    )

    private fun analyzeBitmapStats(bitmap: Bitmap): VisualStats {
        val stepX = (bitmap.width / 24).coerceAtLeast(1)
        val stepY = (bitmap.height / 24).coerceAtLeast(1)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var lumaSum = 0.0
        var lumaSqSum = 0.0
        var edgeSum = 0.0
        var edgeCount = 0L
        var count = 0L
        val buckets = HashMap<Int, Int>()

        var y = 0
        while (y < bitmap.height) {
            var prevLuma = -1f
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                rSum += r
                gSum += g
                bSum += b

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                lumaSum += luma
                lumaSqSum += luma * luma
                if (prevLuma >= 0f) {
                    edgeSum += abs(luma - prevLuma)
                    edgeCount++
                }
                prevLuma = luma

                // Quantize into 32-step RGB buckets for top palette extraction
                val rq = (r / 32) * 32 + 16
                val gq = (g / 32) * 32 + 16
                val bq = (b / 32) * 32 + 16
                val key = (rq.coerceAtMost(255) shl 16) or (gq.coerceAtMost(255) shl 8) or bq.coerceAtMost(255)
                buckets[key] = (buckets[key] ?: 0) + 1
                count++
                x += stepX
            }
            y += stepY
        }

        if (count == 0L) {
            return VisualStats("#808080", "Balanced", listOf("#808080"), "Balanced", "Moderate")
        }
        val r = (rSum / count).toInt().coerceIn(0, 255)
        val g = (gSum / count).toInt().coerceIn(0, 255)
        val b = (bSum / count).toInt().coerceIn(0, 255)
        val dominantHex = String.format("#%02X%02X%02X", r, g, b)

        val avgLuma = lumaSum / count
        val variance = (lumaSqSum / count - avgLuma * avgLuma).coerceAtLeast(0.0)
        val stdDev = sqrt(variance)
        val tone = when {
            avgLuma < 65 -> "Dark / low-key"
            avgLuma < 145 -> "Mid-tone"
            avgLuma < 205 -> "Bright"
            else -> "High-key / very bright"
        }
        val contrast = when {
            stdDev < 32 -> "Soft / low"
            stdDev < 68 -> "Balanced"
            else -> "High / punchy"
        }
        val avgEdge = if (edgeCount > 0) edgeSum / edgeCount else 0.0
        val texture = when {
            avgEdge < 12 -> "Smooth"
            avgEdge < 32 -> "Moderate detail"
            else -> "High texture / busy"
        }
        val palette = buckets.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { (rgb, _) -> String.format("#%06X", rgb and 0xFFFFFF) }

        return VisualStats(
            dominantHex = dominantHex,
            brightnessLabel = tone,
            paletteHexes = palette,
            contrastLabel = contrast,
            textureLabel = texture
        )
    }

    suspend fun savePickedImageToPersistentFile(
        context: Context,
        uri: Uri,
        subdir: String,
        fileName: String,
        maxDimTarget: Int = 512,
        jpegQuality: Int = 82
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, subdir).apply { mkdirs() }
        val tmp = File(context.cacheDir, "tmp_${System.currentTimeMillis()}.img")
        runCatching {
            copyUriOnceToFile(context, uri, tmp)
            val decoded = decodeFileSafely(tmp, maxDimTarget = maxDimTarget)
            val out = File(dir, fileName)
            FileOutputStream(out).use { fos ->
                decoded.bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, fos)
            }
            decoded.bitmap.recycle()
            out
        }.also {
            runCatching { tmp.delete() }
        }
    }

    suspend fun saveBitmapToPersistentFile(
        context: Context,
        bitmap: Bitmap,
        subdir: String,
        fileName: String,
        jpegQuality: Int = 82
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, subdir).apply { mkdirs() }
            val out = File(dir, fileName)
            FileOutputStream(out).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, fos)
            }
            out
        }
    }
}
