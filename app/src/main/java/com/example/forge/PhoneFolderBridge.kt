package com.example.forge

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class IndexedFolderFile(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val uriString: String
)

data class GrantedFolderState(
    val treeUri: String = "",
    val folderLabel: String = "No folder granted",
    val files: List<IndexedFolderFile> = emptyList(),
    val indexedAtMs: Long = 0L
)

/**
 * Zero-permission persistent folder access via Android Storage Access Framework (`OpenDocumentTree`).
 * Compliant alternative to `MANAGE_EXTERNAL_STORAGE`: the user selects any folder on the phone
 * (Documents, Downloads, Code, Photos) and grants persistent read access to LocalForge.
 */
object PhoneFolderBridge {
    private const val STORE_FILE = "granted_folder.json"
    private const val MAX_INDEXED = 60

    fun persistAndIndex(context: Context, treeUri: Uri): GrantedFolderState {
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, both)
        }.onFailure {
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val state = indexTree(context, treeUri)
        save(context, state)
        return state
    }

    fun load(context: Context): GrantedFolderState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        if (!f.exists()) return GrantedFolderState()
        val o = JSONObject(f.readText(Charsets.UTF_8))
        val arr = o.optJSONArray("files") ?: JSONArray()
        val list = ArrayList<IndexedFolderFile>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            list += IndexedFolderFile(
                name = item.optString("name"),
                mimeType = item.optString("mimeType"),
                sizeBytes = item.optLong("sizeBytes", 0L),
                uriString = item.optString("uriString")
            )
        }
        GrantedFolderState(
            treeUri = o.optString("treeUri"),
            folderLabel = o.optString("folderLabel", "Granted Folder"),
            files = list,
            indexedAtMs = o.optLong("indexedAtMs", 0L)
        )
    }.getOrDefault(GrantedFolderState())

    fun indexTree(context: Context, treeUri: Uri): GrantedFolderState {
        val out = ArrayList<IndexedFolderFile>()
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val label = docId?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { "Phone Folder" } ?: "Phone Folder"
        if (docId != null) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                    while (c.moveToNext() && out.size < MAX_INDEXED) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: id
                        val mime = c.getString(2) ?: "application/octet-stream"
                        val size = if (c.isNull(3)) 0L else c.getLong(3)
                        val itemUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                        out += IndexedFolderFile(name, mime, size, itemUri.toString())
                    }
                }
            }
        }
        return GrantedFolderState(
            treeUri = treeUri.toString(),
            folderLabel = label,
            files = out,
            indexedAtMs = System.currentTimeMillis()
        )
    }

    private fun save(context: Context, state: GrantedFolderState) {
        runCatching {
            val arr = JSONArray()
            state.files.forEach { f ->
                arr.put(
                    JSONObject().apply {
                        put("name", f.name)
                        put("mimeType", f.mimeType)
                        put("sizeBytes", f.sizeBytes)
                        put("uriString", f.uriString)
                    }
                )
            }
            val json = JSONObject().apply {
                put("treeUri", state.treeUri)
                put("folderLabel", state.folderLabel)
                put("indexedAtMs", state.indexedAtMs)
                put("files", arr)
            }.toString()
            File(context.filesDir, STORE_FILE).writeText(json, Charsets.UTF_8)
        }
    }

    fun findFiles(state: GrantedFolderState, query: String): List<IndexedFolderFile> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) state.files
        else state.files.filter { it.name.lowercase().contains(q) || it.mimeType.lowercase().contains(q) }
    }

    fun readTextFile(context: Context, state: GrantedFolderState, nameQuery: String, maxChars: Int = 3200): String {
        if (state.treeUri.isBlank()) return "No phone folder granted yet. Run 'phone pick' or grant a folder in Command Deck."
        val target = state.files.firstOrNull { it.name.equals(nameQuery, ignoreCase = true) }
            ?: state.files.firstOrNull { it.name.contains(nameQuery, ignoreCase = true) }
            ?: return "No file matching '$nameQuery' in ${state.folderLabel}."
        return runCatching {
            val uri = Uri.parse(target.uriString)
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val buf = CharArray(maxChars)
                val read = reader.read(buf)
                if (read > 0) String(buf, 0, read) else "(empty file)"
            } ?: "Could not open ${target.name} (check folder permission)."
        }.getOrElse { err ->
            "Read failed for ${target.name}: ${err.message ?: err.javaClass.simpleName}"
        }
    }

    fun writeTextFile(context: Context, state: GrantedFolderState, fileName: String, content: String): String {
        if (state.treeUri.isBlank()) return "No phone folder granted yet. Run 'phone pick' to grant a folder."
        val cleanName = fileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "nexus_note.txt" }
        val lower = cleanName.lowercase()
        if (listOf(".apk", ".aab", ".dex", ".jar", ".so", ".sh", ".exe").any { lower.endsWith(it) }) {
            return "Blocked executable extension for safety: $cleanName"
        }
        return runCatching {
            val treeUri = Uri.parse(state.treeUri)
            val existing = state.files.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            val docUri = if (existing != null) {
                Uri.parse(existing.uriString)
            } else {
                val parentId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
                DocumentsContract.createDocument(context.contentResolver, parentUri, "text/plain", cleanName)
                    ?: return "Could not create $cleanName (folder may be read-only — re-grant with write access)."
            }
            context.contentResolver.openOutputStream(docUri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return "Could not write to $cleanName (read-only grant)."
            "Wrote ${content.length} chars → phone:${state.folderLabel}/$cleanName"
        }.getOrElse { err ->
            "Write failed: ${err.message ?: "re-grant folder with write access"}"
        }
    }
}
