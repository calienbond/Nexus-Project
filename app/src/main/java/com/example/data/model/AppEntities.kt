package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "gguf_models")
data class GgufModelEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val fileName: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val role: String, // ModelRole.key
    val customRoleTag: String = "",
    val architecture: String = "llama",
    val quantization: String = "Q4_K_M",
    val ggufVersion: Int = 3,
    val tensorCount: Long = 0L,
    val contextLength: Int = 2048,
    val maxTokens: Int = 768,
    val threads: Int = 4,
    val temperature: Float = 0.7f,
    val topP: Float = 0.92f,
    val repeatPenalty: Float = 1.1f,
    val systemPrompt: String = ModelRole.MAIN.defaultSystemPrompt,
    val addedAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = 0L
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val isUser: Boolean,
    val content: String,
    val thinkingContent: String = "",
    val roleUsed: String = ModelRole.MAIN.key,
    val modelName: String = "",
    val routeNote: String = "",
    val activeEngramTitles: String = "", // Pipe-delimited titles of recalled engrams
    val tokensPerSec: Float = 0f,
    val latencyMs: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "forge_projects")
data class ForgeProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val packageName: String,
    val targetType: String, // ProjectTarget.key
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

enum class EngramDomain(val key: String, val label: String) {
    USER_PREF("USER_PREF", "Preference"),
    PROJECT_STATE("PROJECT_STATE", "App State"),
    ARCHITECTURE("ARCHITECTURE", "Architecture"),
    CODE_PATTERN("CODE_PATTERN", "Code Pattern"),
    REASONING_INSIGHT("REASONING_INSIGHT", "Insight"),
    EVOLVING_GOAL("EVOLVING_GOAL", "Active Goal");

    companion object {
        fun fromKey(key: String): EngramDomain =
            entries.firstOrNull { it.key == key } ?: REASONING_INSIGHT
    }
}

/**
 * An evolving contextual memory trace stored 100% offline.
 * Engrams strengthen when recalled, mutate as new observations arrive, and inject
 * living contextual awareness into Main, Coder, and Reasoning GGUFs.
 */
@Entity(tableName = "context_engrams")
data class EngramEntity(
    @PrimaryKey val id: String,
    val title: String,
    val summary: String,
    val domain: String, // EngramDomain.key
    val keywords: String, // Comma-separated lowercase cue tokens
    val salience: Float = 0.65f, // 0.1f..1.0f synaptic strength
    val evolutionCount: Int = 1,
    val sourceRole: String = ModelRole.MAIN.key,
    val stateHistory: String = "", // Newline-separated previous evolved snapshots
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastActivatedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
