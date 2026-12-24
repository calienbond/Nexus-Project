package com.example.data.local

import com.example.data.model.ChatMessageEntity
import com.example.data.model.EngramEntity
import com.example.data.model.ForgeProjectEntity
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import kotlinx.coroutines.flow.Flow

class LocalForgeRepository(private val db: LocalForgeDatabase) {

    val models: Flow<List<GgufModelEntity>> = db.ggufModelDao().observeAll()
    val projects: Flow<List<ForgeProjectEntity>> = db.forgeProjectDao().observeAll()
    val engrams: Flow<List<EngramEntity>> = db.engramDao().observeAll()

    fun observeMessages(sessionId: String): Flow<List<ChatMessageEntity>> =
        db.chatMessageDao().observeSession(sessionId)

    suspend fun saveModel(model: GgufModelEntity, exclusiveRole: Boolean = false) {
        if (exclusiveRole && model.role != ModelRole.CUSTOM.key) {
            db.ggufModelDao().demoteOtherModelsInRole(model.role, model.id)
        }
        db.ggufModelDao().upsert(model)
    }

    suspend fun assignRole(model: GgufModelEntity, role: ModelRole, customTag: String = "") {
        if (role != ModelRole.CUSTOM) {
            db.ggufModelDao().demoteOtherModelsInRole(role.key, model.id)
        }
        val shouldResetPrompt = ModelRole.entries.any { it.defaultSystemPrompt == model.systemPrompt }
        val updated = model.copy(
            role = role.key,
            customRoleTag = if (role == ModelRole.CUSTOM) customTag else "",
            systemPrompt = if (shouldResetPrompt) role.defaultSystemPrompt else model.systemPrompt
        )
        db.ggufModelDao().update(updated)
    }

    suspend fun markModelUsed(id: String) {
        db.ggufModelDao().markUsed(id, System.currentTimeMillis())
    }

    suspend fun deleteModel(id: String) {
        db.ggufModelDao().deleteById(id)
    }

    suspend fun saveMessage(message: ChatMessageEntity) {
        db.chatMessageDao().upsert(message)
    }

    suspend fun clearChat(sessionId: String) {
        db.chatMessageDao().clearSession(sessionId)
    }

    suspend fun saveProject(project: ForgeProjectEntity) {
        db.forgeProjectDao().upsert(project)
    }

    suspend fun touchProject(id: String) {
        db.forgeProjectDao().touch(id, System.currentTimeMillis())
    }

    suspend fun deleteProject(id: String) {
        db.forgeProjectDao().deleteById(id)
    }

    suspend fun upsertEngram(engram: EngramEntity) {
        db.engramDao().upsert(engram)
    }

    suspend fun deleteEngram(id: String) {
        db.engramDao().deleteById(id)
    }

    suspend fun clearUnpinnedEngrams() {
        db.engramDao().clearUnpinned()
    }

    suspend fun getAllModelsSnapshot(): List<GgufModelEntity> = db.ggufModelDao().getAllSnapshot()
    suspend fun getAllMessagesSnapshot(): List<ChatMessageEntity> = db.chatMessageDao().getAllSnapshot()
    suspend fun getAllProjectsSnapshot(): List<ForgeProjectEntity> = db.forgeProjectDao().getAllSnapshot()
    suspend fun getAllEngramsSnapshot(): List<EngramEntity> = db.engramDao().getAllSnapshot()
}
