package com.nexora.ai.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val model: String,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "messages", indices = [Index("conversationId")])
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val model: String = "",
    /** JSON list of [com.nexora.ai.media.AttachmentMeta]. Heavy data lives on disk. */
    val attachments: String = "[]",
    val isError: Boolean = false,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val durationMs: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** JSON list of [com.nexora.ai.knowledge.SourceRef]: skills and files used for this answer. */
    @ColumnInfo(defaultValue = "[]") val sources: String = "[]",
)

// ------------------------------------------------------------------ knowledge base

/** One installed GitHub source: a skill pack or an indexed repository. */
@Entity(tableName = "k_sources")
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "skills" or "repo" */
    val kind: String,
    val url: String,
    val owner: String,
    val repo: String,
    val ref: String? = null,
    val path: String = "",
    val title: String,
    val description: String = "",
    val enabled: Boolean = true,
    val files: Int = 0,
    val chunks: Int = 0,
    val bytes: Long = 0,
    val skills: Int = 0,
    val installedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "k_skills", indices = [Index("sourceId")])
data class SkillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val name: String,
    val description: String,
    val body: String,
    /** Folder of the skill inside the repository. */
    val path: String,
    val enabled: Boolean = true,
)

@Entity(tableName = "k_chunks", indices = [Index("sourceId"), Index("skillId")])
data class ChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    /** Set when the chunk is a reference file belonging to a skill. */
    val skillId: Long? = null,
    val path: String,
    val startLine: Int,
    val endLine: Int,
    val text: String,
)

/** Full-text index over normalised terms (Arabic + English, camelCase split). rowid == ChunkEntity.id */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "k_chunks_fts")
data class ChunkFts(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val terms: String,
)

@Dao
interface KnowledgeDao {
    @Query("SELECT * FROM k_sources ORDER BY installedAt DESC")
    fun sources(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM k_sources WHERE enabled = 1")
    suspend fun enabledSources(): List<SourceEntity>

    @Query("SELECT * FROM k_sources WHERE id = :id")
    suspend fun source(id: Long): SourceEntity?

    @Query("SELECT * FROM k_sources WHERE owner = :owner AND repo = :repo AND path = :path AND kind = :kind LIMIT 1")
    suspend fun findSource(owner: String, repo: String, path: String, kind: String): SourceEntity?

    @Insert suspend fun insert(s: SourceEntity): Long
    @Update suspend fun update(s: SourceEntity)

    @Query("SELECT * FROM k_skills ORDER BY name")
    fun skills(): Flow<List<SkillEntity>>

    @Query("SELECT k_skills.* FROM k_skills JOIN k_sources ON k_sources.id = k_skills.sourceId WHERE k_skills.enabled = 1 AND k_sources.enabled = 1")
    suspend fun enabledSkills(): List<SkillEntity>

    @Query("SELECT * FROM k_skills WHERE sourceId = :sourceId")
    suspend fun skillsOf(sourceId: Long): List<SkillEntity>

    @Insert suspend fun insert(s: SkillEntity): Long

    @Query("UPDATE k_skills SET enabled = :enabled WHERE id = :id")
    suspend fun setSkillEnabled(id: Long, enabled: Boolean)

    @Insert suspend fun insertChunks(c: List<ChunkEntity>): List<Long>
    @Insert suspend fun insertFts(f: List<ChunkFts>)

    @Query("SELECT * FROM k_chunks WHERE id IN (:ids)")
    suspend fun chunks(ids: List<Long>): List<ChunkEntity>

    @Query("SELECT * FROM k_chunks WHERE skillId = :skillId ORDER BY id LIMIT :limit")
    suspend fun chunksOfSkill(skillId: Long, limit: Int): List<ChunkEntity>

    @Query("SELECT rowid FROM k_chunks_fts WHERE k_chunks_fts MATCH :query LIMIT :limit")
    suspend fun match(query: String, limit: Int): List<Long>

    @Query("SELECT count(*) FROM k_chunks_fts WHERE k_chunks_fts MATCH :term")
    suspend fun docFreq(term: String): Int

    @Query("SELECT count(*) FROM k_chunks")
    suspend fun chunkCount(): Int

    @Query("SELECT avg(length(text)) FROM k_chunks")
    suspend fun avgChunkChars(): Double?

    @Query("DELETE FROM k_chunks_fts WHERE rowid IN (SELECT id FROM k_chunks WHERE sourceId = :sourceId)")
    suspend fun deleteFtsOf(sourceId: Long)

    @Query("DELETE FROM k_chunks WHERE sourceId = :sourceId")
    suspend fun deleteChunksOf(sourceId: Long)

    @Query("DELETE FROM k_skills WHERE sourceId = :sourceId")
    suspend fun deleteSkillsOf(sourceId: Long)

    @Query("DELETE FROM k_sources WHERE id = :id")
    suspend fun deleteSource(id: Long)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, updatedAt DESC")
    fun conversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE title LIKE '%' || :q || '%' OR id IN (SELECT conversationId FROM messages WHERE content LIKE '%' || :q || '%') ORDER BY updatedAt DESC")
    fun search(q: String): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun conversation(id: Long): ConversationEntity?

    @Insert suspend fun insert(c: ConversationEntity): Long
    @Update suspend fun update(c: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("SELECT * FROM messages WHERE conversationId = :cid ORDER BY id")
    fun messages(cid: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :cid ORDER BY id")
    suspend fun messagesOnce(cid: Long): List<MessageEntity>

    @Insert suspend fun insert(m: MessageEntity): Long
    @Update suspend fun update(m: MessageEntity)

    @Query("DELETE FROM messages WHERE conversationId = :cid")
    suspend fun deleteMessages(cid: Long)

    @Query("DELETE FROM messages WHERE conversationId = :cid AND id >= :fromId")
    suspend fun deleteMessagesFrom(cid: Long, fromId: Long)

    @Query("SELECT attachments FROM messages")
    suspend fun allAttachmentJson(): List<String>
}

@Database(
    entities = [
        ConversationEntity::class, MessageEntity::class,
        SourceEntity::class, SkillEntity::class, ChunkEntity::class, ChunkFts::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ChatDao
    abstract fun knowledge(): KnowledgeDao

    companion object {
        fun create(context: Context) =
            Room.databaseBuilder(context, AppDatabase::class.java, "nexora.db")
                // Real migrations keep chats; destructive fallback only for unknown downgrades.
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}
