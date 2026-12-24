package com.example.forge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class FilePatchBackup(
    val relativePath: String,
    val existedBefore: Boolean,
    val previousContent: String,
    val addedLines: Int,
    val removedLines: Int
)

data class PatchRollbackSnapshot(
    val projectId: String,
    val createdAtMs: Long,
    val label: String,
    val diffSummary: String,
    val backups: List<FilePatchBackup>
)

/**
 * Offline pre-patch snapshot diff & 1-tap rollback manager for App Forge.
 * Because Android devices do not carry a local `.git` repository, this records compact
 * pre-patch backups in `filesDir/patch_rollbacks/<projectId>.json` before patches are applied.
 */
object PatchRollbackManager {

    private fun backupDir(context: Context): File = File(context.filesDir, "patch_rollbacks").apply { mkdirs() }
    private fun backupFile(context: Context, projectId: String): File =
        File(backupDir(context), "${projectId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.json")

    fun captureBeforePatch(
        context: Context,
        projectId: String,
        workspaceManager: WorkspaceManager,
        patches: List<ExtractedFilePatch>,
        label: String
    ): PatchRollbackSnapshot {
        val backups = patches.map { patch ->
            val targetFile = File(workspaceManager.projectDir(projectId), patch.relativePath)
            val existed = targetFile.exists() && targetFile.isFile
            val prev = if (existed) runCatching { targetFile.readText(Charsets.UTF_8) }.getOrDefault("") else ""
            val (added, removed) = countLineDiff(prev, patch.code)
            FilePatchBackup(
                relativePath = patch.relativePath,
                existedBefore = existed,
                previousContent = prev,
                addedLines = added,
                removedLines = removed
            )
        }
        val summary = buildDiffSummary(backups)
        val snap = PatchRollbackSnapshot(
            projectId = projectId,
            createdAtMs = System.currentTimeMillis(),
            label = label,
            diffSummary = summary,
            backups = backups
        )
        runCatching { backupFile(context, projectId).writeText(toJson(snap), Charsets.UTF_8) }
        return snap
    }

    fun loadLatest(context: Context, projectId: String): PatchRollbackSnapshot? {
        val f = backupFile(context, projectId)
        if (!f.exists()) return null
        return runCatching { parseJson(f.readText(Charsets.UTF_8)) }.getOrNull()
    }

    /** Restores every backed-up file and deletes newly created files from the last patch. */
    suspend fun rollback(
        context: Context,
        projectId: String,
        workspaceManager: WorkspaceManager
    ): PatchRollbackSnapshot? {
        val snap = loadLatest(context, projectId) ?: return null
        snap.backups.forEach { b ->
            if (b.existedBefore) {
                workspaceManager.writeFile(projectId, b.relativePath, b.previousContent)
            } else {
                workspaceManager.deleteFile(projectId, b.relativePath)
            }
        }
        runCatching { backupFile(context, projectId).delete() }
        return snap
    }

    fun countLineDiff(oldText: String, newText: String): Pair<Int, Int> {
        val oldLines = if (oldText.isEmpty()) emptyList() else oldText.lines()
        val newLines = if (newText.isEmpty()) emptyList() else newText.lines()
        val oldSet = oldLines.groupingBy { it }.eachCount().toMutableMap()
        var unchanged = 0
        for (line in newLines) {
            val c = oldSet[line] ?: 0
            if (c > 0) {
                unchanged++
                oldSet[line] = c - 1
            }
        }
        return (newLines.size - unchanged).coerceAtLeast(0) to (oldLines.size - unchanged).coerceAtLeast(0)
    }

    fun buildDiffSummary(backups: List<FilePatchBackup>): String {
        if (backups.isEmpty()) return "No files changed"
        val totalAdd = backups.sumOf { it.addedLines }
        val totalRem = backups.sumOf { it.removedLines }
        val head = backups.joinToString("\n") { b ->
            val tag = if (b.existedBefore) "MOD" else "NEW"
            "$tag ${b.relativePath} (+${b.addedLines} / -${b.removedLines})"
        }
        return "${backups.size} file(s) · +$totalAdd / -$totalRem lines\n$head"
    }

    fun toJson(snap: PatchRollbackSnapshot): String {
        val arr = JSONArray()
        snap.backups.forEach { b ->
            arr.put(
                JSONObject().apply {
                    put("relativePath", b.relativePath)
                    put("existedBefore", b.existedBefore)
                    put("previousContent", b.previousContent)
                    put("addedLines", b.addedLines)
                    put("removedLines", b.removedLines)
                }
            )
        }
        return JSONObject().apply {
            put("projectId", snap.projectId)
            put("createdAtMs", snap.createdAtMs)
            put("label", snap.label)
            put("diffSummary", snap.diffSummary)
            put("backups", arr)
        }.toString()
    }

    fun parseJson(json: String): PatchRollbackSnapshot {
        val root = JSONObject(json)
        val arr = root.getJSONArray("backups")
        val list = ArrayList<FilePatchBackup>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list += FilePatchBackup(
                relativePath = o.getString("relativePath"),
                existedBefore = o.getBoolean("existedBefore"),
                previousContent = o.optString("previousContent", ""),
                addedLines = o.optInt("addedLines", 0),
                removedLines = o.optInt("removedLines", 0)
            )
        }
        return PatchRollbackSnapshot(
            projectId = root.getString("projectId"),
            createdAtMs = root.optLong("createdAtMs", 0L),
            label = root.optString("label", "Pre-patch snapshot"),
            diffSummary = root.optString("diffSummary", ""),
            backups = list
        )
    }
}
