package com.example.forge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.Inflater

enum class IngestKind(val label: String) {
    TEXT("Text / Code"),
    PDF("PDF Document"),
    VIDEO("Video Telemetry"),
    IMAGE("Image")
}

data class AttachedDocumentSummary(
    val id: String,
    val displayName: String,
    val kind: IngestKind,
    val sizeBytes: Long,
    val headline: String,
    val extractedExcerpt: String,
    val previewThumbnailPath: String? = null
) {
    fun toPromptContext(): String = buildString {
        appendLine("[ATTACHED ${kind.label.uppercase(Locale.US)}: $displayName | $headline | ${sizeBytes / 1024} KB]")
        if (extractedExcerpt.isNotBlank()) {
            appendLine(extractedExcerpt.take(2400))
        }
        append("[/ATTACHED ${kind.label.uppercase(Locale.US)}]")
    }
}

/**
 * Zero-permission SAF universal offline file ingest engine.
 * Decodes Text/Markdown/CSV/JSON/Source files, PDF documents (Android PdfRenderer + pure-Kotlin
 * FlateDecode text stream extractor), and Videos (MediaMetadataRetriever metadata + sampled keyframes).
 */
object UniversalIngestEngine {

    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024 // 2 MB cap
    private const val MAX_COPY_BYTES = 64L * 1024L * 1024L // 64 MB safety cap for PDF/video

    suspend fun ingestFromUri(
        context: Context,
        uri: Uri,
        id: String
    ): Result<AttachedDocumentSummary> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "ingested_docs").apply { mkdirs() }
        val tempFile = File(cacheDir, "${id}.tmp")
        runCatching {
            val resolver = context.contentResolver
            val displayName = resolveName(context, uri) ?: "file_${System.currentTimeMillis()}"
            val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty().lowercase(Locale.US)
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)

            val kind = when {
                mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif") -> IngestKind.IMAGE
                mime == "application/pdf" || ext == "pdf" -> IngestKind.PDF
                mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "3gp") -> IngestKind.VIDEO
                else -> IngestKind.TEXT
            }

            when (kind) {
                IngestKind.IMAGE -> {
                    val img = LocalImageHelper.importPickedImageToCache(context, uri, id).getOrThrow()
                    AttachedDocumentSummary(
                        id = id,
                        displayName = img.displayName,
                        kind = IngestKind.IMAGE,
                        sizeBytes = img.sizeBytes,
                        headline = "${img.widthPx}×${img.heightPx} (${img.orientationLabel}) · ${img.dominantHex}",
                        extractedExcerpt = img.toPromptContext(),
                        previewThumbnailPath = img.localCachePath
                    )
                }
                IngestKind.TEXT -> {
                    val text = readTextSafely(context, uri)
                    val lines = text.lines().size
                    val words = text.split(Regex("\\s+")).count { it.isNotBlank() }
                    AttachedDocumentSummary(
                        id = id,
                        displayName = displayName,
                        kind = IngestKind.TEXT,
                        sizeBytes = text.toByteArray(Charsets.UTF_8).size.toLong(),
                        headline = "$lines lines · $words words",
                        extractedExcerpt = text.take(2400)
                    )
                }
                IngestKind.PDF -> {
                    copyUriToFile(context, uri, tempFile)
                    decodePdf(tempFile, cacheDir, id, displayName)
                }
                IngestKind.VIDEO -> {
                    copyUriToFile(context, uri, tempFile)
                    decodeVideo(tempFile, cacheDir, id, displayName)
                }
            }
        }.also {
            tempFile.delete()
        }
    }

    private fun decodePdf(file: File, cacheDir: File, id: String, displayName: String): AttachedDocumentSummary {
        var pageCount = 0
        var pageSizeLabel = "unknown size"
        var thumbPath: String? = null

        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    pageCount = renderer.pageCount
                    if (pageCount > 0) {
                        val page = renderer.openPage(0)
                        pageSizeLabel = "${page.width}×${page.height} pt"
                        val scale = 512f / maxOf(page.width, page.height).coerceAtLeast(1)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val thumbFile = File(cacheDir, "${id}_pdf_p1.jpg")
                        FileOutputStream(thumbFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                        bmp.recycle()
                        page.close()
                        thumbPath = thumbFile.absolutePath
                    }
                }
            }
        }

        val extractedText = extractPdfTextBestEffort(file)
        val snippet = if (extractedText.isNotBlank()) {
            extractedText.take(2200)
        } else {
            "PDF rendered page 1 thumbnail ($pageCount pages, $pageSizeLabel). No uncompressed text operators found (may be a scanned image PDF)."
        }
        return AttachedDocumentSummary(
            id = id,
            displayName = displayName,
            kind = IngestKind.PDF,
            sizeBytes = file.length(),
            headline = "$pageCount pages · $pageSizeLabel",
            extractedExcerpt = snippet,
            previewThumbnailPath = thumbPath
        )
    }

    /** Best-effort pure-Kotlin PDF text extractor for uncompressed & FlateDecode streams. */
    private fun extractPdfTextBestEffort(file: File): String {
        val rawBytes = runCatching {
            if (file.length() > 8L * 1024L * 1024L) {
                file.inputStream().use { it.readNBytes(4 * 1024 * 1024) }
            } else {
                file.readBytes()
            }
        }.getOrNull() ?: return ""

        val iso = String(rawBytes, Charsets.ISO_8859_1)
        val sb = StringBuilder()

        // 1. Scan literal text operators inside plain streams
        appendPdfLiteralStrings(iso, sb)

        // 2. Scan FlateDecode compressed streams (up to 40 streams for fast Galaxy A16 latency)
        var searchIdx = 0
        var streamsChecked = 0
        while (streamsChecked < 40 && sb.length < 2400) {
            val startTag = iso.indexOf("stream", searchIdx)
            if (startTag < 0) break
            var dataStart = startTag + 6
            if (dataStart < rawBytes.size && rawBytes[dataStart] == '\r'.code.toByte()) dataStart++
            if (dataStart < rawBytes.size && rawBytes[dataStart] == '\n'.code.toByte()) dataStart++
            val endTag = iso.indexOf("endstream", dataStart)
            if (endTag < 0) break
            searchIdx = endTag + 9
            streamsChecked++

            val headerStart = (startTag - 200).coerceAtLeast(0)
            val header = iso.substring(headerStart, startTag)
            if (!header.contains("FlateDecode")) continue

            val sliceLen = (endTag - dataStart).coerceAtLeast(0)
            if (sliceLen in 8..(512 * 1024)) {
                val inflated = runCatching {
                    val inf = Inflater()
                    inf.setInput(rawBytes, dataStart, sliceLen)
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    while (!inf.finished() && out.size() < 64 * 1024) {
                        val n = inf.inflate(buf)
                        if (n == 0) break
                        out.write(buf, 0, n)
                    }
                    inf.end()
                    out.toString(Charsets.ISO_8859_1.name())
                }.getOrNull()
                if (!inflated.isNullOrBlank()) {
                    appendPdfLiteralStrings(inflated, sb)
                }
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun appendPdfLiteralStrings(chunk: String, out: StringBuilder) {
        val litRegex = Regex("\\(([^()\\\\]{2,140})\\)\\s*Tj")
        litRegex.findAll(chunk).forEach { m ->
            if (out.length < 2400) {
                val s = m.groupValues[1].trim()
                if (s.any { it.isLetterOrDigit() }) {
                    out.append(s).append(' ')
                }
            }
        }
    }

    private fun decodeVideo(file: File, cacheDir: File, id: String, displayName: String): AttachedDocumentSummary {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: "video"

            val fractions = listOf(0.15, 0.50, 0.85)
            val frameNotes = mutableListOf<String>()
            var firstThumbPath: String? = null

            fractions.forEachIndexed { idx, frac ->
                val timeUs = (durationMs * 1000.0 * frac).toLong()
                val bmp = runCatching {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
                if (bmp != null) {
                    val sampleHex = averageHex(bmp)
                    frameNotes.add("Keyframe ${idx + 1} (${(durationMs * frac / 1000.0).let { String.format(Locale.US, "%.1fs", it) }}): avg $sampleHex")
                    if (firstThumbPath == null) {
                        val thumbFile = File(cacheDir, "${id}_vid_k1.jpg")
                        FileOutputStream(thumbFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                        firstThumbPath = thumbFile.absolutePath
                    }
                    bmp.recycle()
                }
            }

            val durSec = durationMs / 1000.0
            val headline = "${String.format(Locale.US, "%.1fs", durSec)} · ${width}×${height} · ${bitrate / 1000} kbps"
            val excerpt = buildString {
                appendLine("Container/MIME: $mime")
                appendLine("Resolution: ${width}x${height} | Duration: ${String.format(Locale.US, "%.2fs", durSec)} | Bitrate: ${bitrate / 1000} kbps")
                if (frameNotes.isNotEmpty()) {
                    appendLine("Sampled Keyframes:")
                    frameNotes.forEach { appendLine("- $it") }
                }
                append("Note: Local text-only GGUFs receive video telemetry & keyframe color signatures offline.")
            }
            AttachedDocumentSummary(
                id = id,
                displayName = displayName,
                kind = IngestKind.VIDEO,
                sizeBytes = file.length(),
                headline = headline,
                extractedExcerpt = excerpt,
                previewThumbnailPath = firstThumbPath
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun averageHex(bmp: Bitmap): String {
        val sx = (bmp.width / 12).coerceAtLeast(1)
        val sy = (bmp.height / 12).coerceAtLeast(1)
        var r = 0L; var g = 0L; var b = 0L; var c = 0L
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
                c++
                x += sx
            }
            y += sy
        }
        return if (c == 0L) "#808080" else String.format("#%02X%02X%02X", (r / c).toInt(), (g / c).toInt(), (b / c).toInt())
    }

    private fun readTextSafely(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri) ?: error("Could not read text file")
        return input.use { stream ->
            val buf = ByteArrayOutputStream()
            val tmp = ByteArray(8192)
            var total = 0
            var read: Int
            while (stream.read(tmp).also { read = it } != -1 && total < MAX_TEXT_BYTES) {
                val take = minOf(read, MAX_TEXT_BYTES - total)
                buf.write(tmp, 0, take)
                total += take
            }
            buf.toString(Charsets.UTF_8.name())
        }
    }

    private fun copyUriToFile(context: Context, uri: Uri, dest: File) {
        val input = context.contentResolver.openInputStream(uri) ?: error("Could not open selected file")
        var total = 0L
        input.use { stream ->
            FileOutputStream(dest).use { fos ->
                val buf = ByteArray(32 * 1024)
                var read: Int
                while (stream.read(buf).also { read = it } != -1) {
                    total += read
                    if (total > MAX_COPY_BYTES) error("File exceeds 64 MB local ingest limit")
                    fos.write(buf, 0, read)
                }
            }
        }
        if (total == 0L) error("Selected file was empty")
    }

    private fun resolveName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
