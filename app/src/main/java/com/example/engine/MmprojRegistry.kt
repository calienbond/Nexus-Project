package com.example.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class MmprojVisionSlot(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val architecture: String,
    val quantization: String,
    val tensorCount: Long,
    val pairedModelName: String = ""
)

/**
 * Local offline registry for multimodal vision projector (.gguf mmproj) weights.
 * Stored separately in filesDir/mmproj_slot.json so Room DB schema stays at version 2.
 * Note: Llamatik 1.10.1 executes text-only llama.cpp inference on-device; this slot imports,
 * inspects binary headers, and catalogs mmproj weights for future native vision-enabled builds or export.
 */
object MmprojRegistry {

    private fun slotFile(context: Context): File = File(context.filesDir, "mmproj_slot.json")
    private fun storageDir(context: Context): File = File(context.filesDir, "mmproj_weights").apply { mkdirs() }

    suspend fun load(context: Context): MmprojVisionSlot? = withContext(Dispatchers.IO) {
        val f = slotFile(context)
        if (!f.exists()) return@withContext null
        runCatching {
            val o = JSONObject(f.readText(Charsets.UTF_8))
            MmprojVisionSlot(
                fileName = o.optString("fileName"),
                filePath = o.optString("filePath"),
                sizeBytes = o.optLong("sizeBytes", 0L),
                architecture = o.optString("architecture", "clip"),
                quantization = o.optString("quantization", "F16"),
                tensorCount = o.optLong("tensorCount", 0L),
                pairedModelName = o.optString("pairedModelName", "")
            ).takeIf { it.fileName.isNotBlank() }
        }.getOrNull()
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        pairedModelName: String
    ): Result<MmprojVisionSlot> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "mmproj_vision.gguf"
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = File(storageDir(context), safeName)

            val input = context.contentResolver.openInputStream(uri) ?: error("Could not read mmproj file")
            input.use { stream ->
                FileOutputStream(dest).use { fos ->
                    stream.copyTo(fos, bufferSize = 64 * 1024)
                }
            }
            if (dest.length() == 0L) error("Selected mmproj file was empty")

            val parsed = GgufMetadataParser.inspect(dest)
            if (!parsed.isValidGguf) {
                dest.delete()
                error(parsed.errorMessage ?: "Selected file is not a valid GGUF mmproj projector")
            }
            val slot = MmprojVisionSlot(
                fileName = safeName,
                filePath = dest.absolutePath,
                sizeBytes = dest.length(),
                architecture = parsed.architecture.ifBlank { "clip-vision" },
                quantization = parsed.quantization.ifBlank { "F16" },
                tensorCount = parsed.tensorCount,
                pairedModelName = pairedModelName
            )
            save(context, slot)
            slot
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        val current = load(context)
        current?.let { runCatching { File(it.filePath).delete() } }
        runCatching { slotFile(context).delete() }
    }

    private fun save(context: Context, slot: MmprojVisionSlot) {
        val obj = JSONObject().apply {
            put("fileName", slot.fileName)
            put("filePath", slot.filePath)
            put("sizeBytes", slot.sizeBytes)
            put("architecture", slot.architecture)
            put("quantization", slot.quantization)
            put("tensorCount", slot.tensorCount)
            put("pairedModelName", slot.pairedModelName)
        }
        AtomicFileStore.writeTextAtomic(slotFile(context), obj.toString(2), Charsets.UTF_8)
    }
}
