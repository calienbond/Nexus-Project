package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Classification for ANY file loaded through the zero-permission Universal File Mesh picker.
 */
enum class MeshFileKind(val label: String) {
    GGUF_LLM("GGUF LLM"),
    GGUF_MMPROJ("MMPROJ Vision"),
    GGUF_SHARD("GGUF Split Shard"),
    WEIGHT_CONTAINER("External Weights (.safetensors/.onnx/.bin/.pte)"),
    NEXUS_GENE("NXGENE1 Gene Pack"),
    KNOWLEDGE_DOC("Knowledge / Text / Data"),
    ARCHIVE("Archive / Bundle"),
    MEDIA_OR_BINARY("Generic File Mesh Entry")
}

data class StagedMeshFile(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val localPath: String,
    val sizeBytes: Long,
    val sha256Short: String,
    val kind: MeshFileKind,
    val summary: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

data class UniversalFileMeshState(
    val files: List<StagedMeshFile> = emptyList(),
    val lastAction: String = "Drop any .gguf, mmproj, split shard, .safetensors, .onnx, .nxgene, JSON, MD, TXT, CSV, PDF, or binary into the mesh."
)

/**
 * Zero-permission, offline-first Universal File Mesh store (`filesDir/universal_file_mesh_v1.json`).
 * Catalogs any non-GGUF (or shard/metadata) file dropped beside local data — never overwriting
 * existing files — so models, world files, and peers can inspect or feed them on demand.
 */
object UniversalFileMeshEngine {

    private const val STORE_NAME = "universal_file_mesh_v1.json"
    private const val STAGING_DIR = "universal_file_mesh"

    fun stagingDir(context: Context): File = File(context.filesDir, STAGING_DIR).apply { mkdirs() }

    private fun storeFile(context: Context): File = File(context.filesDir, STORE_NAME)

    fun classifyFile(fileName: String, inspection: GgufInspectionResult? = null): MeshFileKind {
        val lower = fileName.lowercase(Locale.US)
        val ext = lower.substringAfterLast('.', "")
        return when {
            ext == "gguf" && UniversalGgufAutoTuner.isMmprojFile(fileName, inspection) -> MeshFileKind.GGUF_MMPROJ
            ext == "gguf" && UniversalGgufAutoTuner.detectSplitShard(fileName) != null -> MeshFileKind.GGUF_SHARD
            ext == "gguf" -> MeshFileKind.GGUF_LLM
            ext == "nxgene" || lower.contains("nxgene1") -> MeshFileKind.NEXUS_GENE
            ext in setOf("safetensors", "onnx", "pte", "pt", "pth", "bin", "tflite", "task", "ckpt", "mlmodel") ->
                MeshFileKind.WEIGHT_CONTAINER
            ext in setOf("txt", "md", "json", "jsonl", "csv", "tsv", "xml", "yaml", "yml", "pdf", "html", "kt", "py", "js", "ts", "sql", "log", "toml") ->
                MeshFileKind.KNOWLEDGE_DOC
            ext in setOf("zip", "tar", "gz", "7z", "rar") -> MeshFileKind.ARCHIVE
            else -> MeshFileKind.MEDIA_OR_BINARY
        }
    }

    /** Computes a safe unique filename inside stagingDir (beside, never overwriting). */
    fun uniqueDestFile(dir: File, rawName: String): File {
        val clean = rawName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(96).ifBlank { "mesh_file.bin" }
        val candidate = File(dir, clean)
        if (!candidate.exists()) return candidate
        val stem = clean.substringBeforeLast('.', clean)
        val ext = if (clean.contains('.')) ".${clean.substringAfterLast('.')}" else ""
        var n = 2
        while (n < 1000) {
            val next = File(dir, "${stem}_$n$ext")
            if (!next.exists()) return next
            n++
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }

    fun sha256Short(file: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            // Cap hashing read at 32 MB for instant UX on multi-GB weight containers
            var remaining = 32L * 1024L * 1024L
            while (remaining > 0L) {
                val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                md.update(buf, 0, read)
                remaining -= read
            }
        }
        md.digest().take(6).joinToString("") { "%02x".format(it) }
    }.getOrDefault("000000000000")

    fun buildSummary(file: File, kind: MeshFileKind): String {
        val sizeLabel = formatMeshSize(file.length())
        return when (kind) {
            MeshFileKind.GGUF_LLM -> "GGUF model ($sizeLabel) · routed to Vault & Auto-Tuner"
            MeshFileKind.GGUF_MMPROJ -> "Vision projector ($sizeLabel) · routed to MMPROJ slot"
            MeshFileKind.GGUF_SHARD -> {
                val shard = UniversalGgufAutoTuner.detectSplitShard(file.name)
                "Split shard ${shard?.first ?: "?"}/${shard?.second ?: "?"} ($sizeLabel) · staged beside Vault"
            }
            MeshFileKind.WEIGHT_CONTAINER -> "External weight container ($sizeLabel) · staged for conversion/export (convert to GGUF for llama.cpp)"
            MeshFileKind.NEXUS_GENE -> "Gene pack ($sizeLabel) · queued for dormant NXGENE1 staging"
            MeshFileKind.KNOWLEDGE_DOC -> "Readable doc ($sizeLabel) · ready to inject into chat / world files"
            MeshFileKind.ARCHIVE -> "Archive ($sizeLabel) · cataloged in local file mesh"
            MeshFileKind.MEDIA_OR_BINARY -> "File mesh entry ($sizeLabel) · staged offline beside local data"
        }
    }

    /** Safely reads up to [maxChars] from text/knowledge files to feed local LLMs. */
    fun readSnippet(entry: StagedMeshFile, maxChars: Int = 2400): String {
        val file = File(entry.localPath)
        if (!file.exists()) return "[Missing file: ${entry.fileName}]"
        return if (entry.kind == MeshFileKind.KNOWLEDGE_DOC || entry.kind == MeshFileKind.NEXUS_GENE) {
            runCatching {
                file.inputStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    val buf = CharArray(maxChars)
                    val read = reader.read(buf)
                    if (read > 0) String(buf, 0, read) else ""
                }
            }.getOrDefault("[Could not read UTF-8 snippet from ${entry.fileName}]")
        } else {
            "[${entry.kind.label}: ${entry.fileName}, ${formatMeshSize(entry.sizeBytes)}, sha:${entry.sha256Short}]"
        }
    }

    fun load(context: Context): UniversalFileMeshState {
        val file = storeFile(context)
        if (!file.exists()) return UniversalFileMeshState()
        return runCatching { parseJson(file.readText()) }.getOrDefault(UniversalFileMeshState())
    }

    fun save(context: Context, state: UniversalFileMeshState): Boolean = runCatching {
        val target = storeFile(context)
        val tmp = File(context.filesDir, "$STORE_NAME.tmp")
        tmp.writeText(toJson(state))
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText())
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    fun toJson(state: UniversalFileMeshState): String {
        val root = JSONObject()
        root.put("lastAction", state.lastAction)
        val arr = JSONArray()
        state.files.forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("id", f.id)
                    put("fileName", f.fileName)
                    put("localPath", f.localPath)
                    put("sizeBytes", f.sizeBytes)
                    put("sha256Short", f.sha256Short)
                    put("kind", f.kind.name)
                    put("summary", f.summary)
                    put("addedAtMs", f.addedAtMs)
                }
            )
        }
        root.put("files", arr)
        return root.toString(2)
    }

    fun parseJson(raw: String): UniversalFileMeshState {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("files") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    StagedMeshFile(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        fileName = o.optString("fileName"),
                        localPath = o.optString("localPath"),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        sha256Short = o.optString("sha256Short", ""),
                        kind = runCatching { MeshFileKind.valueOf(o.optString("kind")) }
                            .getOrDefault(MeshFileKind.MEDIA_OR_BINARY),
                        summary = o.optString("summary", ""),
                        addedAtMs = o.optLong("addedAtMs", 0L)
                    )
                )
            }
        }
        return UniversalFileMeshState(
            files = list,
            lastAction = root.optString("lastAction", UniversalFileMeshState().lastAction)
        )
    }

    fun formatMeshSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
