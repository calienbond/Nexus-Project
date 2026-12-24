package com.example.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class TransferProgress(
    val id: String,
    val label: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedMbPerSec: Float = 0f,
    val isImport: Boolean = false,
    val error: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Handles downloading GGUF files from HTTPS URLs (e.g. Hugging Face) and importing local GGUF files via Android SAF.
 */
class GgufDownloadManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _transfers = MutableStateFlow<Map<String, TransferProgress>>(emptyMap())
    val transfers: StateFlow<Map<String, TransferProgress>> = _transfers.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()

    fun modelsDir(): File = File(context.filesDir, "models").apply { mkdirs() }

    fun registerJob(id: String, job: Job) {
        activeJobs[id] = job
        job.invokeOnCompletion { activeJobs.remove(id) }
    }

    fun cancelTransfer(id: String) {
        activeJobs.remove(id)?.cancel()
        _transfers.update { it - id }
    }

    suspend fun downloadGguf(
        transferId: String,
        url: String,
        targetFileName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(targetFileName)
        val finalFile = File(modelsDir(), safeName)
        val partFile = File(modelsDir(), "$safeName.part")

        _transfers.update {
            it + (transferId to TransferProgress(transferId, safeName, 0L, -1L))
        }

        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "LocalForge-Android/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("HTTP ${response.code}: ${response.message}")
                }
                val body = response.body ?: throw IllegalStateException("Empty download body")
                val totalBytes = body.contentLength()
                val startMs = System.currentTimeMillis()
                var downloaded = 0L
                var lastEmitMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 180L) {
                                lastEmitMs = now
                                val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000f
                                val mbPerSec = (downloaded / (1024f * 1024f)) / elapsedSec
                                _transfers.update {
                                    it + (transferId to TransferProgress(
                                        id = transferId,
                                        label = safeName,
                                        bytesTransferred = downloaded,
                                        totalBytes = totalBytes,
                                        speedMbPerSec = mbPerSec
                                    ))
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            _transfers.update { it - transferId }
            Result.success(finalFile)
        } catch (ce: CancellationException) {
            partFile.delete()
            _transfers.update { it - transferId }
            throw ce
        } catch (t: Throwable) {
            partFile.delete()
            _transfers.update { it - transferId }
            Result.failure(t)
        }
    }

    suspend fun importFromUri(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = "imported_model.gguf"
        var totalSize = -1L

        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    totalSize = cursor.getLong(sizeIdx)
                }
            }
        }

        val safeName = sanitizeFileName(displayName)
        val transferId = "import_${System.currentTimeMillis()}"
        val targetFile = uniqueTargetFile(safeName)
        val partFile = File(modelsDir(), "${targetFile.name}.part")

        _transfers.update {
            it + (transferId to TransferProgress(transferId, safeName, 0L, totalSize, isImport = true))
        }

        try {
            val input = resolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open selected file")
            val startMs = System.currentTimeMillis()
            var copied = 0L
            var lastEmitMs = 0L

            input.use { stream ->
                FileOutputStream(partFile).use { out ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        copied += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 150L) {
                            lastEmitMs = now
                            val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000f
                            val mbPerSec = (copied / (1024f * 1024f)) / elapsedSec
                            _transfers.update {
                                it + (transferId to TransferProgress(
                                    id = transferId,
                                    label = safeName,
                                    bytesTransferred = copied,
                                    totalBytes = totalSize,
                                    speedMbPerSec = mbPerSec,
                                    isImport = true
                                ))
                            }
                        }
                    }
                    out.flush()
                }
            }

            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            _transfers.update { it - transferId }
            Result.success(targetFile)
        } catch (t: Throwable) {
            partFile.delete()
            _transfers.update { it - transferId }
            Result.failure(t)
        }
    }

    private fun uniqueTargetFile(baseName: String): File {
        var candidate = File(modelsDir(), baseName)
        if (!candidate.exists()) return candidate
        val stem = baseName.removeSuffix(".gguf")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(modelsDir(), "${stem}_$counter.gguf")
            counter++
        }
        return candidate
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "model.gguf" }
        return if (cleaned.endsWith(".gguf", ignoreCase = true)) cleaned else "$cleaned.gguf"
    }
}
