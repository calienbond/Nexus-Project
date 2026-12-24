package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import com.example.data.model.ChatMessageEntity
import com.example.data.model.EngramEntity
import com.example.data.model.ForgeProjectEntity
import com.example.data.model.GgufModelEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GgufModelDao {
    @Query("SELECT * FROM gguf_models ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<GgufModelEntity>>

    @Query("SELECT * FROM gguf_models ORDER BY addedAt DESC")
    suspend fun getAllSnapshot(): List<GgufModelEntity>

    @Query("SELECT * FROM gguf_models WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): GgufModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(model: GgufModelEntity)

    @Update
    suspend fun update(model: GgufModelEntity)

    @Query("UPDATE gguf_models SET role = 'CUSTOM' WHERE role = :role AND id != :keepId")
    suspend fun demoteOtherModelsInRole(role: String, keepId: String)

    @Query("UPDATE gguf_models SET lastUsedAt = :timestamp WHERE id = :id")
    suspend fun markUsed(id: String, timestamp: Long)

    @Query("DELETE FROM gguf_models WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    fun observeSession(sessionId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC")
    suspend fun getAllSnapshot(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearSession(sessionId: String)
}

@Dao
interface ForgeProjectDao {
    @Query("SELECT * FROM forge_projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ForgeProjectEntity>>

    @Query("SELECT * FROM forge_projects ORDER BY updatedAt DESC")
    suspend fun getAllSnapshot(): List<ForgeProjectEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ForgeProjectEntity)

    @Query("UPDATE forge_projects SET updatedAt = :timestamp WHERE id = :id")
    suspend fun touch(id: String, timestamp: Long)

    @Query("DELETE FROM forge_projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface EngramDao {
    @Query("SELECT * FROM context_engrams ORDER BY isPinned DESC, salience DESC, lastActivatedAt DESC")
    fun observeAll(): Flow<List<EngramEntity>>

    @Query("SELECT * FROM context_engrams ORDER BY isPinned DESC, salience DESC, lastActivatedAt DESC")
    suspend fun getAllSnapshot(): List<EngramEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(engram: EngramEntity)

    @Update
    suspend fun update(engram: EngramEntity)

    @Query("DELETE FROM context_engrams WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM context_engrams WHERE isPinned = 0")
    suspend fun clearUnpinned()
}

@Database(
    entities = [
        GgufModelEntity::class,
        ChatMessageEntity::class,
        ForgeProjectEntity::class,
        EngramEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class LocalForgeDatabase : RoomDatabase() {
    abstract fun ggufModelDao(): GgufModelDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun forgeProjectDao(): ForgeProjectDao
    abstract fun engramDao(): EngramDao

    companion object {
        @Volatile
        private var INSTANCE: LocalForgeDatabase? = null

        fun getInstance(context: Context): LocalForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalForgeDatabase::class.java,
                    "localforge_studio.db"
                )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
