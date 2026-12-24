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
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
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
}
