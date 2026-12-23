package com.mdx.ai.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chat_messages")
data class StoredMessage(
    @PrimaryKey val id: Long,
    val role: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fact: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages ORDER BY id ASC")
    fun observeAll(): Flow<List<StoredMessage>>
    @Query("SELECT * FROM chat_messages ORDER BY id DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<StoredMessage>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: StoredMessage)
    @Query("DELETE FROM chat_messages")
    suspend fun clear()
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MemoryFact>>
    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<MemoryFact>
    @Insert
    suspend fun add(fact: MemoryFact): Long
    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun delete(id: Long)
    @Query("DELETE FROM memory_facts")
    suspend fun clear()
}

@Database(entities = [StoredMessage::class, MemoryFact::class], version = 2, exportSchema = false)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun messages(): ChatMessageDao
    abstract fun memory(): MemoryDao
}
