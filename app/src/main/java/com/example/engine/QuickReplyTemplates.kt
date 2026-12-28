package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Per-friend customizable quick-reply chips persisted locally in app storage.
 * Falls back to helpful default replies when a friend has no custom set yet.
 */
object QuickReplyTemplates {
    private const val STORE_FILE = "quick_replies.json"
    private const val MAX_PER_FRIEND = 12

    val defaultReplies: List<String> = listOf(
        "Copy that",
        "On my way",
        "Hop on voice?",
        "Check Globe",
        "Safe here"
    )

    fun repliesFor(customByFriend: Map<String, List<String>>, friendId: String): List<String> {
        val list = customByFriend[friendId]
        return if (list.isNullOrEmpty()) defaultReplies else list
    }

    fun addReply(
        customByFriend: Map<String, List<String>>,
        friendId: String,
        text: String
    ): Map<String, List<String>> {
        val clean = text.trim().take(36)
        if (clean.isBlank()) return customByFriend
        val base = repliesFor(customByFriend, friendId).toMutableList()
        if (base.any { it.equals(clean, ignoreCase = true) }) return customByFriend
        base.add(clean)
        return customByFriend.toMutableMap().apply { put(friendId, base.take(MAX_PER_FRIEND)) }
    }

    fun removeReply(
        customByFriend: Map<String, List<String>>,
        friendId: String,
        text: String
    ): Map<String, List<String>> {
        val next = repliesFor(customByFriend, friendId).filterNot { it.equals(text, ignoreCase = true) }
        return customByFriend.toMutableMap().apply { put(friendId, next) }
    }

    fun save(context: Context, map: Map<String, List<String>>) {
        runCatching {
            val root = JSONObject()
            map.forEach { (fid, list) ->
                val arr = JSONArray()
                list.take(MAX_PER_FRIEND).forEach { arr.put(it) }
                root.put(fid, arr)
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), root.toString(), Charsets.UTF_8)
        }
    }

    fun load(context: Context): Map<String, List<String>> = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return emptyMap()
        val root = JSONObject(raw)
        val out = mutableMapOf<String, List<String>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = root.optJSONArray(k) ?: continue
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotBlank()) add(s)
                }
            }
            out[k] = list
        }
        out
    }.getOrDefault(emptyMap())
}
