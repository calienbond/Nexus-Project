package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.data.model.ChatMessageEntity
import com.example.data.model.EngramEntity
import com.example.data.model.ForgeProjectEntity
import com.example.data.model.GgufModelEntity
import com.example.engine.NcmState
import com.example.forge.RepoQuantLevel
import com.example.forge.ToroidalRingEntry
import com.example.forge.ToroidalRingState
import com.example.forge.ToroidalSliceConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ProductBackupSnapshot(
    val appVersionName: String = "5.1",
    val exportedAtMs: Long = System.currentTimeMillis(),
    val messages: List<ChatMessageEntity>,
    val models: List<GgufModelEntity>,
    val engrams: List<EngramEntity>,
    val projects: List<ForgeProjectEntity>,
    val ncmState: NcmState,
    val toroidalConfig: ToroidalSliceConfig = ToroidalSliceConfig(),
    val toroidalRing: ToroidalRingState = ToroidalRingState()
)

data class VersionIterationInfo(
    val iterationNumber: Int,
    val folderName: String,
    val label: String,
    val appVersionName: String,
    val timestampMs: Long,
    val messageCount: Int,
    val modelCount: Int,
    val engramCount: Int,
    val projectCount: Int
)

data class ProductRestoreResult(
    val messagesRestored: Int = 0,
    val modelsRelinked: Int = 0,
    val modelsAdded: Int = 0,
    val engramsRestored: Int = 0,
    val projectsRestored: Int = 0,
    val workspaceFilesRestored: Int = 0,
    val iterationFilesRestored: Int = 0,
    val toroidalConfig: ToroidalSliceConfig? = null,
    val toroidalRing: ToroidalRingState? = null,
    val warning: String? = null
)

/**
 * Pure-Android-SDK product export & non-destructive merge-restore manager.
 * Captures all messages (with reasoning traces), modified GGUF configs/prompts/roles/hyperparams,
 * evolving Engrams, NCM resonance state, Toroidal slicer/ring state, App Forge workspaces,
 * saved version iterations, and the app's bundled source files.
 * Skips multi-GB .gguf binary weights inside ZIP archives so exports remain fast and OOM-safe.
 */
object ProductBackupManager {

    const val BACKUP_FORMAT_VERSION = 1
    private const val BACKUP_JSON_ENTRY = "localforge_backup.json"
    private const val TRANSCRIPT_MD_ENTRY = "transcript.md"
    private const val MODIFIED_GGUFS_ENTRY = "modified_gguf_configs.json"
    private const val ITERATIONS_MANIFEST_ENTRY = "iterations_manifest.json"
    private const val README_ENTRY = "README_EXPORT.txt"
    private const val WORKSPACES_PREFIX = "workspaces/"
    private const val ITERATIONS_PREFIX = "iterations/"
    private const val SELF_SOURCE_PREFIX = "current_self_source/"
    private const val MAX_JSON_ENTRY_BYTES = 32 * 1024 * 1024 // 32 MB safety cap
    private const val MAX_SINGLE_FILE_BYTES = 16 * 1024 * 1024 // 16 MB safety cap
    private const val MAX_RETAINED_ITERATIONS = 25

    fun buildBackupJson(snapshot: ProductBackupSnapshot): String {
        val root = JSONObject().apply {
            put("backupFormatVersion", BACKUP_FORMAT_VERSION)
            put("appVersion", snapshot.appVersionName)
            put("exportedAtMs", snapshot.exportedAtMs)
            put("chat_messages", encodeMessages(snapshot.messages))
            put("gguf_models", encodeModels(snapshot.models))
            put("context_engrams", encodeEngrams(snapshot.engrams))
            put("forge_projects", encodeProjects(snapshot.projects))
            put("ncm_state", encodeNcm(snapshot.ncmState))
            put("toroidal_config", encodeToroidalConfig(snapshot.toroidalConfig))
            put("toroidal_ring", encodeToroidalRing(snapshot.toroidalRing))
        }
        return root.toString(2)
    }

    fun buildModifiedGgufsJson(models: List<GgufModelEntity>): String {
        val root = JSONObject().apply {
            put("backupFormatVersion", BACKUP_FORMAT_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            put("count", models.size)
            put("note", "Binary .gguf weights are kept on device storage. Restoring merges prompts, roles, tags, and hyperparams back onto matching installed .gguf files.")
            put("gguf_models", encodeModels(models))
        }
        return root.toString(2)
    }

    fun buildMarkdownTranscript(messages: List<ChatMessageEntity>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("# LocalForge Conversation Transcript")
        sb.appendLine()
        sb.appendLine("Exported: ${fmt.format(Date())} · ${messages.size} messages")
        sb.appendLine()
        messages.sortedBy { it.timestamp }.forEach { msg ->
            val who = if (msg.isUser) "You" else "${msg.modelName.ifBlank { msg.roleUsed }} (${msg.roleUsed})"
            val ts = fmt.format(Date(msg.timestamp))
            sb.appendLine("## $who · $ts")
            if (msg.routeNote.isNotBlank()) {
                sb.appendLine("_Route: ${msg.routeNote}_")
            }
            if (msg.activeEngramTitles.isNotBlank()) {
                sb.appendLine("_Engrams: ${msg.activeEngramTitles.replace('|', ',')}_")
            }
            if (msg.thinkingContent.isNotBlank()) {
                sb.appendLine()
                sb.appendLine("<details><summary>Reasoning Trace</summary>")
                sb.appendLine()
                sb.appendLine("```text")
                sb.appendLine(msg.thinkingContent.trim())
                sb.appendLine("```")
                sb.appendLine("</details>")
            }
            sb.appendLine()
            sb.appendLine(msg.content)
            if (!msg.isUser && msg.tokensPerSec > 0f) {
                sb.appendLine()
                sb.appendLine("_${String.format(Locale.US, "%.1f t/s", msg.tokensPerSec)} · ${msg.latencyMs} ms_")
            }
            sb.appendLine()
            sb.appendLine("---")
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun buildReadme(
        snapshot: ProductBackupSnapshot,
        iterations: List<VersionIterationInfo>,
        selfSourceFileCount: Int
    ): String = buildString {
        appendLine("LocalForge Full Product & Iterations Export (v${snapshot.appVersionName})")
        appendLine("==============================================================")
        appendLine("Messages: ${snapshot.messages.size}")
        appendLine("Modified GGUF configs: ${snapshot.models.size}")
        appendLine("Engrams: ${snapshot.engrams.size}")
        appendLine("App Forge projects: ${snapshot.projects.size}")
        appendLine("Saved version iterations included: ${iterations.size}")
        appendLine("Current app source files included: $selfSourceFileCount")
        appendLine()
        appendLine("Contents:")
        appendLine("- localforge_backup.json     : Full machine-restorable state (non-destructive merge)")
        appendLine("- transcript.md              : Human-readable conversation + reasoning traces")
        appendLine("- modified_gguf_configs.json : GGUF roles, custom prompts, tags, and hyperparams")
        appendLine("- iterations_manifest.json   : Index of all saved version iterations + release timeline")
        appendLine("- iterations/                : Immutable snapshot folders for each saved version iteration")
        appendLine("- workspaces/                : All App Forge project files (source code & assets)")
        appendLine("- current_self_source/       : Full LocalForge Kotlin/Compose source + ARCHITECTURE_MAP.md")
        appendLine()
        appendLine("Note: Multi-GB .gguf binary weights are intentionally excluded so this export stays")
        appendLine("fast and lightweight. When restoring on the same device, modified GGUF configs")
        appendLine("automatically re-link to your existing installed .gguf binaries by id or fileName.")
    }

    private fun iterationsRoot(context: Context): File =
        File(context.filesDir, "iterations").apply { mkdirs() }

    fun listIterations(context: Context): List<VersionIterationInfo> {
        val root = iterationsRoot(context)
        val dirs = root.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val metaFile = File(dir, "snapshot_meta.json")
            if (!metaFile.exists()) return@mapNotNull null
            runCatching {
                val obj = JSONObject(metaFile.readText(Charsets.UTF_8))
                VersionIterationInfo(
                    iterationNumber = obj.optInt("iterationNumber", 0),
                    folderName = dir.name,
                    label = obj.optString("label", "Snapshot"),
                    appVersionName = obj.optString("appVersionName", "5.1"),
                    timestampMs = obj.optLong("timestampMs", dir.lastModified()),
                    messageCount = obj.optInt("messageCount", 0),
                    modelCount = obj.optInt("modelCount", 0),
                    engramCount = obj.optInt("engramCount", 0),
                    projectCount = obj.optInt("projectCount", 0)
                )
            }.getOrNull()
        }.sortedByDescending { it.iterationNumber }
    }

    suspend fun saveVersionIteration(
        context: Context,
        snapshot: ProductBackupSnapshot,
        label: String = "Manual Snapshot"
    ): VersionIterationInfo = withContext(Dispatchers.IO) {
        val root = iterationsRoot(context)
        val existing = listIterations(context)
        val nextNum = (existing.maxOfOrNull { it.iterationNumber } ?: 0) + 1
        val safeVer = snapshot.appVersionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(snapshot.exportedAtMs))
        val folderName = String.format(Locale.US, "iter_%03d_v%s_%s", nextNum, safeVer, stamp)
        val iterDir = File(root, folderName).apply { mkdirs() }

        File(iterDir, BACKUP_JSON_ENTRY).writeText(buildBackupJson(snapshot), Charsets.UTF_8)
        File(iterDir, TRANSCRIPT_MD_ENTRY).writeText(buildMarkdownTranscript(snapshot.messages), Charsets.UTF_8)
        File(iterDir, MODIFIED_GGUFS_ENTRY).writeText(buildModifiedGgufsJson(snapshot.models), Charsets.UTF_8)

        val info = VersionIterationInfo(
            iterationNumber = nextNum,
            folderName = folderName,
            label = label.ifBlank { "Snapshot #$nextNum" },
            appVersionName = snapshot.appVersionName,
            timestampMs = snapshot.exportedAtMs,
            messageCount = snapshot.messages.size,
            modelCount = snapshot.models.size,
            engramCount = snapshot.engrams.size,
            projectCount = snapshot.projects.size
        )
        val metaJson = JSONObject().apply {
            put("iterationNumber", info.iterationNumber)
            put("folderName", info.folderName)
            put("label", info.label)
            put("appVersionName", info.appVersionName)
            put("timestampMs", info.timestampMs)
            put("messageCount", info.messageCount)
            put("modelCount", info.modelCount)
            put("engramCount", info.engramCount)
            put("projectCount", info.projectCount)
        }
        File(iterDir, "snapshot_meta.json").writeText(metaJson.toString(2), Charsets.UTF_8)

        // Retain the latest MAX_RETAINED_ITERATIONS folders to avoid unbounded disk growth.
        val allAfter = listIterations(context)
        if (allAfter.size > MAX_RETAINED_ITERATIONS) {
            allAfter.drop(MAX_RETAINED_ITERATIONS).forEach { old ->
                File(root, old.folderName).deleteRecursively()
            }
        }
        info
    }

    private fun buildIterationsManifestJson(
        snapshot: ProductBackupSnapshot,
        iterations: List<VersionIterationInfo>
    ): String {
        val timeline = JSONArray().apply {
            listOf(
                "1.0" to "Initial offline Multi-GGUF Router, Vault, and App Forge",
                "2.0" to "Persistent Engrams, Mirror Companion, and NCM resonance state",
                "3.0" to "Self-Source bundling & LocalForge (Self-Edit) workspace",
                "4.0" to "Toroidal Repo Slicer, Apple-Top chopping, Harmony Synth & deep GGUF inspector",
                "5.0" to "Electricity 60Hz Voice Channel & zero-permission photo picker fixes",
                "5.1" to "Non-destructive DB retention, full Product Export/Restore, Version Iterations & Paste/Copy actions"
            ).forEach { (ver, desc) ->
                put(JSONObject().put("version", ver).put("summary", desc))
            }
        }
        val iterArr = JSONArray().apply {
            iterations.sortedBy { it.iterationNumber }.forEach { it ->
                put(JSONObject().apply {
                    put("iterationNumber", it.iterationNumber)
                    put("folderName", it.folderName)
                    put("label", it.label)
                    put("appVersionName", it.appVersionName)
                    put("timestampMs", it.timestampMs)
                    put("messageCount", it.messageCount)
                    put("modelCount", it.modelCount)
                    put("engramCount", it.engramCount)
                    put("projectCount", it.projectCount)
                })
            }
        }
        return JSONObject().apply {
            put("currentVersion", snapshot.appVersionName)
            put("exportedAtMs", snapshot.exportedAtMs)
            put("note", "Full app source code for the current version is included under current_self_source/. Every saved state/data iteration is archived under iterations/.")
            put("app_version_timeline", timeline)
            put("saved_iterations", iterArr)
        }.toString(2)
    }

    suspend fun exportProductZipToStream(
        context: Context,
        snapshot: ProductBackupSnapshot,
        outputStream: OutputStream
    ): Int = withContext(Dispatchers.IO) {
        // Record this export as a new version iteration before packing the archive.
        saveVersionIteration(context, snapshot, label = "Export v${snapshot.appVersionName}")
        val iterations = listIterations(context)

        var fileCount = 0
        val buf = ByteArray(16 * 1024)
        var selfSourceCount = 0

        ZipOutputStream(outputStream).use { zos ->
            writeStringEntry(zos, BACKUP_JSON_ENTRY, buildBackupJson(snapshot))
            writeStringEntry(zos, TRANSCRIPT_MD_ENTRY, buildMarkdownTranscript(snapshot.messages))
            writeStringEntry(zos, MODIFIED_GGUFS_ENTRY, buildModifiedGgufsJson(snapshot.models))
            writeStringEntry(zos, ITERATIONS_MANIFEST_ENTRY, buildIterationsManifestJson(snapshot, iterations))

            // 1. Bundle all saved version iterations
            val iterRoot = iterationsRoot(context)
            if (iterRoot.exists()) {
                iterRoot.walkTopDown()
                    .filter { it.isFile }
                    .forEach { file ->
                        val rel = file.relativeTo(iterRoot).path.replace('\\', '/')
                        if (rel.isNotBlank() && !rel.contains("..")) {
                            zos.putNextEntry(ZipEntry("$ITERATIONS_PREFIX$rel"))
                            FileInputStream(file).use { fis ->
                                var read: Int
                                while (fis.read(buf).also { read = it } != -1) {
                                    zos.write(buf, 0, read)
                                }
                            }
                            zos.closeEntry()
                            fileCount++
                        }
                    }
            }

            // 2. Bundle all App Forge workspaces (skipping multi-GB .gguf binaries)
            val workspacesRoot = File(context.filesDir, "workspaces")
            if (workspacesRoot.exists()) {
                workspacesRoot.walkTopDown()
                    .filter { it.isFile && !it.name.endsWith(".gguf", ignoreCase = true) }
                    .forEach { file ->
                        val rel = file.relativeTo(workspacesRoot).path.replace('\\', '/')
                        if (rel.isNotBlank() && !rel.contains("..")) {
                            zos.putNextEntry(ZipEntry("$WORKSPACES_PREFIX$rel"))
                            FileInputStream(file).use { fis ->
                                var read: Int
                                while (fis.read(buf).also { read = it } != -1) {
                                    zos.write(buf, 0, read)
                                }
                            }
                            zos.closeEntry()
                            fileCount++
                        }
                    }
            }

            // 3. Bundle current app self-source files from APK assets
            val manifestText = runCatching {
                context.assets.open("self_source/manifest.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrDefault("")
            manifestText.lines().map { it.trim() }.filter { it.isNotBlank() && !it.contains("..") }.forEach { relPath ->
                runCatching {
                    context.assets.open("self_source/$relPath").use { input ->
                        zos.putNextEntry(ZipEntry("$SELF_SOURCE_PREFIX$relPath"))
                        input.copyTo(zos)
                        zos.closeEntry()
                        selfSourceCount++
                    }
                }
            }

            writeStringEntry(zos, README_ENTRY, buildReadme(snapshot, iterations, selfSourceCount))
            zos.finish()
        }
        fileCount + selfSourceCount
    }

    suspend fun exportProductZipToCache(
        context: Context,
        snapshot: ProductBackupSnapshot
    ): File = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(snapshot.exportedAtMs))
        val outFile = File(exportDir, "LocalForge_v${snapshot.appVersionName}_Iterations_${stamp}.zip")
        FileOutputStream(outFile).use { fos ->
            exportProductZipToStream(context, snapshot, fos)
        }
        outFile
    }

    suspend fun restoreFromUri(
        context: Context,
        uri: Uri,
        repository: LocalForgeRepository,
        ncmStore: NcmStateStore,
        existingModels: List<GgufModelEntity>
    ): ProductRestoreResult = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open selected backup file.")
        stream.use { raw ->
            val buffered = BufferedInputStream(raw)
            buffered.mark(4)
            val b0 = buffered.read()
            val b1 = buffered.read()
            buffered.reset()
            val isZip = (b0 == 'P'.code && b1 == 'K'.code)
            if (isZip) {
                restoreFromZipStream(context, buffered, repository, ncmStore, existingModels)
            } else {
                val jsonText = buffered.bufferedReader(Charsets.UTF_8).readText()
                restoreFromJson(jsonText, repository, ncmStore, existingModels)
            }
        }
    }

    suspend fun restoreFromZipStream(
        context: Context,
        inputStream: InputStream,
        repository: LocalForgeRepository,
        ncmStore: NcmStateStore,
        existingModels: List<GgufModelEntity>
    ): ProductRestoreResult = withContext(Dispatchers.IO) {
        val workspacesRoot = File(context.filesDir, "workspaces").apply { mkdirs() }
        val canonicalWorkspaces = workspacesRoot.canonicalFile
        val iterRoot = iterationsRoot(context)
        val canonicalIter = iterRoot.canonicalFile
        var backupJson: String? = null
        var wsRestored = 0
        var iterRestored = 0
        val buf = ByteArray(16 * 1024)

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                if (!entry.isDirectory) {
                    when {
                        name == BACKUP_JSON_ENTRY -> {
                            backupJson = readCappedUtf8(zis, MAX_JSON_ENTRY_BYTES)
                        }
                        name.startsWith(WORKSPACES_PREFIX) -> {
                            val rel = name.removePrefix(WORKSPACES_PREFIX)
                            if (extractSafeEntry(zis, workspacesRoot, canonicalWorkspaces, rel, buf)) {
                                wsRestored++
                            }
                        }
                        name.startsWith(ITERATIONS_PREFIX) -> {
                            val rel = name.removePrefix(ITERATIONS_PREFIX)
                            if (extractSafeEntry(zis, iterRoot, canonicalIter, rel, buf)) {
                                iterRestored++
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val jsonText = backupJson
            ?: return@withContext ProductRestoreResult(
                workspaceFilesRestored = wsRestored,
                iterationFilesRestored = iterRestored,
                warning = "ZIP contained $wsRestored workspace file(s) and $iterRestored iteration file(s) but no $BACKUP_JSON_ENTRY."
            )

        restoreFromJson(jsonText, repository, ncmStore, existingModels).copy(
            workspaceFilesRestored = wsRestored,
            iterationFilesRestored = iterRestored
        )
    }

    private fun extractSafeEntry(
        zis: ZipInputStream,
        rootDir: File,
        canonicalRoot: File,
        rel: String,
        buf: ByteArray
    ): Boolean {
        if (rel.isBlank() || rel.startsWith("/") || rel.contains("..")) return false
        val target = File(rootDir, rel).canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator
        if (!target.path.startsWith(rootPrefix)) return false
        target.parentFile?.mkdirs()
        var written = 0L
        FileOutputStream(target).use { fos ->
            var read: Int
            while (zis.read(buf).also { read = it } != -1) {
                written += read
                if (written > MAX_SINGLE_FILE_BYTES) {
                    throw IllegalStateException("Archive entry exceeds safety size limit: $rel")
                }
                fos.write(buf, 0, read)
            }
        }
        return true
    }

    /**
     * Non-destructive merge restore. Never deletes existing user messages, GGUFs, engrams, or projects.
     * Re-links modified GGUF configs to existing on-device binaries by id or fileName so real filePaths stay intact.
     */
    suspend fun restoreFromJson(
        jsonText: String,
        repository: LocalForgeRepository,
        ncmStore: NcmStateStore,
        existingModels: List<GgufModelEntity>
    ): ProductRestoreResult = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText.trim())

        val byId = existingModels.associateBy { it.id }
        val byFileName = existingModels.associateBy { it.fileName.lowercase(Locale.US) }

        var modelsRelinked = 0
        var modelsAdded = 0
        root.optJSONArray("gguf_models")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val incoming = decodeModel(obj) ?: continue
                val existing = byId[incoming.id] ?: byFileName[incoming.fileName.lowercase(Locale.US)]
                if (existing != null) {
                    val hasExistingBinary = existing.filePath.isNotBlank() && File(existing.filePath).exists()
                    val merged = incoming.copy(
                        id = existing.id,
                        filePath = if (hasExistingBinary) existing.filePath else existing.filePath.ifBlank { incoming.filePath },
                        fileSizeBytes = if (hasExistingBinary) existing.fileSizeBytes else existing.fileSizeBytes.coerceAtLeast(incoming.fileSizeBytes)
                    )
                    repository.saveModel(merged, exclusiveRole = false)
                    modelsRelinked++
                } else {
                    repository.saveModel(incoming, exclusiveRole = false)
                    modelsAdded++
                }
            }
        }

        var messagesRestored = 0
        root.optJSONArray("chat_messages")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val msg = decodeMessage(obj) ?: continue
                repository.saveMessage(msg)
                messagesRestored++
            }
        }

        var engramsRestored = 0
        root.optJSONArray("context_engrams")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val engram = decodeEngram(obj) ?: continue
                repository.upsertEngram(engram)
                engramsRestored++
            }
        }

        var projectsRestored = 0
        root.optJSONArray("forge_projects")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val project = decodeProject(obj) ?: continue
                repository.saveProject(project)
                projectsRestored++
            }
        }

        root.optJSONObject("ncm_state")?.let { obj ->
            ncmStore.save(decodeNcm(obj))
        }

        val toroidalConfig = root.optJSONObject("toroidal_config")?.let(::decodeToroidalConfig)
        val toroidalRing = root.optJSONObject("toroidal_ring")?.let(::decodeToroidalRing)

        ProductRestoreResult(
            messagesRestored = messagesRestored,
            modelsRelinked = modelsRelinked,
            modelsAdded = modelsAdded,
            engramsRestored = engramsRestored,
            projectsRestored = projectsRestored,
            toroidalConfig = toroidalConfig,
            toroidalRing = toroidalRing
        )
    }

    private fun writeStringEntry(zos: ZipOutputStream, entryName: String, content: String) {
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun readCappedUtf8(input: InputStream, maxBytes: Int): String {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        var read: Int
        while (input.read(buf).also { read = it } != -1) {
            total += read
            if (total > maxBytes) throw IllegalStateException("Backup JSON exceeds ${maxBytes / (1024 * 1024)} MB safety limit.")
            baos.write(buf, 0, read)
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    private fun encodeModels(models: List<GgufModelEntity>): JSONArray = JSONArray().apply {
        models.forEach { m ->
            put(
                JSONObject().apply {
                    put("id", m.id)
                    put("displayName", m.displayName)
                    put("fileName", m.fileName)
                    put("filePath", m.filePath)
                    put("fileSizeBytes", m.fileSizeBytes)
                    put("role", m.role)
                    put("customRoleTag", m.customRoleTag)
                    put("architecture", m.architecture)
                    put("quantization", m.quantization)
                    put("ggufVersion", m.ggufVersion)
                    put("tensorCount", m.tensorCount)
                    put("contextLength", m.contextLength)
                    put("maxTokens", m.maxTokens)
                    put("threads", m.threads)
                    put("temperature", m.temperature.toDouble())
                    put("topP", m.topP.toDouble())
                    put("repeatPenalty", m.repeatPenalty.toDouble())
                    put("systemPrompt", m.systemPrompt)
                    put("addedAt", m.addedAt)
                    put("lastUsedAt", m.lastUsedAt)
                }
            )
        }
    }

    private fun decodeModel(obj: JSONObject): GgufModelEntity? {
        val id = obj.optString("id")
        val fileName = obj.optString("fileName")
        if (id.isBlank() || fileName.isBlank()) return null
        return GgufModelEntity(
            id = id,
            displayName = obj.optString("displayName", fileName),
            fileName = fileName,
            filePath = obj.optString("filePath", ""),
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
            role = obj.optString("role", "MAIN"),
            customRoleTag = obj.optString("customRoleTag", ""),
            architecture = obj.optString("architecture", "llama"),
            quantization = obj.optString("quantization", "Q4_K_M"),
            ggufVersion = obj.optInt("ggufVersion", 3),
            tensorCount = obj.optLong("tensorCount", 0L),
            contextLength = obj.optInt("contextLength", 2048),
            maxTokens = obj.optInt("maxTokens", 768),
            threads = obj.optInt("threads", 4),
            temperature = obj.optDouble("temperature", 0.7).toFloat(),
            topP = obj.optDouble("topP", 0.92).toFloat(),
            repeatPenalty = obj.optDouble("repeatPenalty", 1.1).toFloat(),
            systemPrompt = obj.optString("systemPrompt", ""),
            addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
            lastUsedAt = obj.optLong("lastUsedAt", 0L)
        )
    }

    private fun encodeMessages(messages: List<ChatMessageEntity>): JSONArray = JSONArray().apply {
        messages.forEach { msg ->
            put(
                JSONObject().apply {
                    put("id", msg.id)
                    put("sessionId", msg.sessionId)
                    put("isUser", msg.isUser)
                    put("content", msg.content)
                    put("thinkingContent", msg.thinkingContent)
                    put("roleUsed", msg.roleUsed)
                    put("modelName", msg.modelName)
                    put("routeNote", msg.routeNote)
                    put("activeEngramTitles", msg.activeEngramTitles)
                    put("tokensPerSec", msg.tokensPerSec.toDouble())
                    put("latencyMs", msg.latencyMs)
                    put("timestamp", msg.timestamp)
                }
            )
        }
    }

    private fun decodeMessage(obj: JSONObject): ChatMessageEntity? {
        val id = obj.optString("id")
        val sessionId = obj.optString("sessionId")
        if (id.isBlank() || sessionId.isBlank()) return null
        return ChatMessageEntity(
            id = id,
            sessionId = sessionId,
            isUser = obj.optBoolean("isUser", false),
            content = obj.optString("content", ""),
            thinkingContent = obj.optString("thinkingContent", ""),
            roleUsed = obj.optString("roleUsed", "MAIN"),
            modelName = obj.optString("modelName", ""),
            routeNote = obj.optString("routeNote", ""),
            activeEngramTitles = obj.optString("activeEngramTitles", ""),
            tokensPerSec = obj.optDouble("tokensPerSec", 0.0).toFloat(),
            latencyMs = obj.optLong("latencyMs", 0L),
            timestamp = obj.optLong("timestamp", System.currentTimeMillis())
        )
    }

    private fun encodeEngrams(engrams: List<EngramEntity>): JSONArray = JSONArray().apply {
        engrams.forEach { e ->
            put(
                JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    put("summary", e.summary)
                    put("domain", e.domain)
                    put("keywords", e.keywords)
                    put("salience", e.salience.toDouble())
                    put("evolutionCount", e.evolutionCount)
                    put("sourceRole", e.sourceRole)
                    put("stateHistory", e.stateHistory)
                    put("isPinned", e.isPinned)
                    put("createdAt", e.createdAt)
                    put("lastActivatedAt", e.lastActivatedAt)
                    put("updatedAt", e.updatedAt)
                }
            )
        }
    }

    private fun decodeEngram(obj: JSONObject): EngramEntity? {
        val id = obj.optString("id")
        val title = obj.optString("title")
        if (id.isBlank() || title.isBlank()) return null
        return EngramEntity(
            id = id,
            title = title,
            summary = obj.optString("summary", ""),
            domain = obj.optString("domain", "REASONING_INSIGHT"),
            keywords = obj.optString("keywords", ""),
            salience = obj.optDouble("salience", 0.65).toFloat(),
            evolutionCount = obj.optInt("evolutionCount", 1),
            sourceRole = obj.optString("sourceRole", "MAIN"),
            stateHistory = obj.optString("stateHistory", ""),
            isPinned = obj.optBoolean("isPinned", false),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            lastActivatedAt = obj.optLong("lastActivatedAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    private fun encodeProjects(projects: List<ForgeProjectEntity>): JSONArray = JSONArray().apply {
        projects.forEach { p ->
            put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("packageName", p.packageName)
                    put("targetType", p.targetType)
                    put("description", p.description)
                    put("createdAt", p.createdAt)
                    put("updatedAt", p.updatedAt)
                }
            )
        }
    }

    private fun decodeProject(obj: JSONObject): ForgeProjectEntity? {
        val id = obj.optString("id")
        val name = obj.optString("name")
        if (id.isBlank() || name.isBlank()) return null
        return ForgeProjectEntity(
            id = id,
            name = name,
            packageName = obj.optString("packageName", "com.forged.app"),
            targetType = obj.optString("targetType", "WEB_APP"),
            description = obj.optString("description", ""),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    private fun encodeNcm(ncm: NcmState): JSONObject = JSONObject().apply {
        put("coherence", ncm.coherence.toDouble())
        put("uncertainty", ncm.uncertainty.toDouble())
        put("curiosity", ncm.curiosity.toDouble())
        put("resonance", ncm.resonance.toDouble())
        put("phaseMain", ncm.phaseMain.toDouble())
        put("phaseCoder", ncm.phaseCoder.toDouble())
        put("phaseReasoning", ncm.phaseReasoning.toDouble())
        put("phaseEngram", ncm.phaseEngram.toDouble())
        put("couplingGain", ncm.couplingGain.toDouble())
        put("recursiveDepth", ncm.recursiveDepth)
        put("adaptiveModulation", ncm.adaptiveModulation)
        put("cycleCount", ncm.cycleCount)
        put("lastReflection", ncm.lastReflection)
    }

    private fun decodeNcm(obj: JSONObject): NcmState = NcmState(
        coherence = obj.optDouble("coherence", 0.72).toFloat(),
        uncertainty = obj.optDouble("uncertainty", 0.28).toFloat(),
        curiosity = obj.optDouble("curiosity", 0.54).toFloat(),
        resonance = obj.optDouble("resonance", 0.68).toFloat(),
        phaseMain = obj.optDouble("phaseMain", 0.4).toFloat(),
        phaseCoder = obj.optDouble("phaseCoder", 1.1).toFloat(),
        phaseReasoning = obj.optDouble("phaseReasoning", 1.9).toFloat(),
        phaseEngram = obj.optDouble("phaseEngram", 0.8).toFloat(),
        couplingGain = obj.optDouble("couplingGain", 0.65).toFloat(),
        recursiveDepth = obj.optInt("recursiveDepth", 2),
        adaptiveModulation = obj.optBoolean("adaptiveModulation", true),
        cycleCount = obj.optInt("cycleCount", 0),
        lastReflection = obj.optString(
            "lastReflection",
            "Present, quiet, and listening. Ready to think clearly with you offline."
        )
    )

    private fun encodeToroidalConfig(cfg: ToroidalSliceConfig): JSONObject = JSONObject().apply {
        put("quantLevel", cfg.quantLevel.name)
        put("chopAppleTops", cfg.chopAppleTops)
        put("toroidRepostEnabled", cfg.toroidRepostEnabled)
        put("maxRingSlots", cfg.maxRingSlots)
    }

    private fun decodeToroidalConfig(obj: JSONObject): ToroidalSliceConfig {
        val levelName = obj.optString("quantLevel", RepoQuantLevel.Q4_CYLINDER.name)
        val level = RepoQuantLevel.entries.firstOrNull { it.name == levelName } ?: RepoQuantLevel.Q4_CYLINDER
        return ToroidalSliceConfig(
            quantLevel = level,
            chopAppleTops = obj.optBoolean("chopAppleTops", true),
            toroidRepostEnabled = obj.optBoolean("toroidRepostEnabled", true),
            maxRingSlots = obj.optInt("maxRingSlots", 4).coerceIn(2, 12)
        )
    }

    private fun encodeToroidalRing(ring: ToroidalRingState): JSONObject = JSONObject().apply {
        put("lapCount", ring.lapCount)
        put("repostAnchor", ring.repostAnchor)
        put("lastRawChars", ring.lastRawChars)
        put("lastPackedChars", ring.lastPackedChars)
        put("lastChoppedTopChars", ring.lastChoppedTopChars)
        put("lastQuantizedReasonChars", ring.lastQuantizedReasonChars)
        put("entries", JSONArray().apply {
            ring.entries.forEach { e ->
                put(JSONObject().apply {
                    put("passNumber", e.passNumber)
                    put("promptDigest", e.promptDigest)
                    put("quantizedPlan", e.quantizedPlan)
                    put("touchedFiles", JSONArray(e.touchedFiles))
                    put("timestampMs", e.timestampMs)
                })
            }
        })
    }

    private fun decodeToroidalRing(obj: JSONObject): ToroidalRingState {
        val entries = mutableListOf<ToroidalRingEntry>()
        obj.optJSONArray("entries")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val touched = mutableListOf<String>()
                e.optJSONArray("touchedFiles")?.let { tf ->
                    for (j in 0 until tf.length()) {
                        val s = tf.optString(j)
                        if (s.isNotBlank()) touched.add(s)
                    }
                }
                entries.add(
                    ToroidalRingEntry(
                        passNumber = e.optInt("passNumber", i + 1),
                        promptDigest = e.optString("promptDigest", ""),
                        quantizedPlan = e.optString("quantizedPlan", ""),
                        touchedFiles = touched,
                        timestampMs = e.optLong("timestampMs", System.currentTimeMillis())
                    )
                )
            }
        }
        return ToroidalRingState(
            entries = entries,
            lapCount = obj.optInt("lapCount", 0),
            repostAnchor = obj.optString("repostAnchor", ""),
            lastRawChars = obj.optInt("lastRawChars", 0),
            lastPackedChars = obj.optInt("lastPackedChars", 0),
            lastChoppedTopChars = obj.optInt("lastChoppedTopChars", 0),
            lastQuantizedReasonChars = obj.optInt("lastQuantizedReasonChars", 0)
        )
    }
}
