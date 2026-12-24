package com.mdx.ai.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------- goods memory

@Entity(
    tableName = "items",
    indices = [Index(value = ["normalizedName"])]
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Name exactly as the user typed/spoke it. Never translated or auto-corrected. */
    val name: String,
    /** Matching key (Arabic normalisation, no "ال", Latin lower-case, synonym group). */
    val normalizedName: String,
    /** Alternative names the user actually used (one per line). */
    val aliases: String = "",
    val quantity: Double? = null,
    val unit: String = "",
    val usualQuantity: Double? = null,
    val usualUnit: String = "",
    val supplier: String? = null,
    /** 0 = normal, 1 = urgent ("مستعجل"). */
    val priority: Int = 0,
    /** [ItemStatus.NEEDED] / [ItemStatus.ORDERED] / [ItemStatus.AVAILABLE]. */
    val status: String = ItemStatus.NEEDED,
    val createdAt: Long,
    val updatedAt: Long,
    val lastBoughtAt: Long? = null,
    val lastNeededAt: Long? = null
)

object ItemStatus {
    const val NEEDED = "ناقص"
    const val ORDERED = "طلبته"
    const val AVAILABLE = "متوفر"
    val ALL = listOf(NEEDED, ORDERED, AVAILABLE)
}

object ItemEventType {
    const val NEEDED = "NEEDED"
    const val BOUGHT = "BOUGHT"
    const val ORDERED = "ORDERED"
}

/** Every time an item went low, was ordered, or was bought. Never invented, only recorded. */
@Entity(
    tableName = "item_events",
    indices = [Index(value = ["itemId"])]
)
data class ItemEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val itemName: String,
    val type: String,
    val quantity: Double? = null,
    val unit: String = "",
    val createdAt: Long
)

/** A local reminder ("فكرني غدوة على 6..."). */
@Entity(
    tableName = "reminders",
    indices = [Index(value = ["triggerAt"])]
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long? = null,
    val text: String,
    /** Epoch millis of the next firing. */
    val triggerAt: Long,
    /** "none" | "daily" | "weekly" */
    val repeatRule: String = ReminderRepeat.NONE,
    val enabled: Boolean = true,
    val createdAt: Long
)

object ReminderRepeat {
    const val NONE = "none"
    const val DAILY = "daily"
    const val WEEKLY = "weekly"
    val ALL = listOf(NONE, DAILY, WEEKLY)
}

/** An offline sentence the local parser did not understand, kept so nothing is lost. */
@Entity(tableName = "pending_notes")
data class PendingNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long
)

// ------------------------------------------------------- original chat + memory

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

// ------------------------------------------------------------------------- DAOs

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

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY (priority > 0) DESC, updatedAt DESC")
    fun observeAll(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items ORDER BY (priority > 0) DESC, updatedAt DESC")
    suspend fun getAll(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun getById(id: Long): ItemEntity?

    @Insert
    suspend fun insert(item: ItemEntity): Long

    @Update
    suspend fun update(item: ItemEntity)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM items")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ItemEntity>)
}

@Dao
interface ItemEventDao {
    @Insert
    suspend fun insert(event: ItemEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<ItemEventEntity>)

    @Query("SELECT * FROM item_events WHERE itemId = :itemId ORDER BY createdAt DESC")
    suspend fun forItem(itemId: Long): List<ItemEventEntity>

    @Query("SELECT * FROM item_events ORDER BY createdAt DESC")
    suspend fun getAll(): List<ItemEventEntity>

    @Query("SELECT * FROM item_events WHERE itemId = :itemId AND type = :type ORDER BY createdAt DESC")
    suspend fun forItemByType(itemId: Long, type: String): List<ItemEventEntity>

    @Query("DELETE FROM item_events WHERE itemId = :itemId")
    suspend fun deleteForItem(itemId: Long)

    @Query("DELETE FROM item_events")
    suspend fun deleteAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY triggerAt ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders ORDER BY triggerAt ASC")
    suspend fun getAll(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE enabled = 1 ORDER BY triggerAt ASC")
    suspend fun getEnabled(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun getById(id: Long): ReminderEntity?

    @Insert
    suspend fun insert(reminder: ReminderEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(reminders: List<ReminderEntity>)

    @Update
    suspend fun update(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM reminders WHERE itemId = :itemId")
    suspend fun deleteForItem(itemId: Long)

    @Query("DELETE FROM reminders")
    suspend fun deleteAll()
}

@Dao
interface PendingNoteDao {
    @Query("SELECT * FROM pending_notes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PendingNoteEntity>>

    @Query("SELECT * FROM pending_notes ORDER BY createdAt DESC")
    suspend fun getAll(): List<PendingNoteEntity>

    @Insert
    suspend fun insert(note: PendingNoteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(notes: List<PendingNoteEntity>)

    @Query("DELETE FROM pending_notes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM pending_notes")
    suspend fun clear()
}

// --------------------------------------------------------------------- database

@Database(
    entities = [
        StoredMessage::class,
        MemoryFact::class,
        ItemEntity::class,
        ItemEventEntity::class,
        ReminderEntity::class,
        PendingNoteEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun messages(): ChatMessageDao
    abstract fun memory(): MemoryDao
    abstract fun items(): ItemDao
    abstract fun itemEvents(): ItemEventDao
    abstract fun reminders(): ReminderDao
    abstract fun pendingNotes(): PendingNoteDao

    companion object {
        const val NAME = "mdx-chat.db"

        /** Original V1 -> V2 migration, kept so old installs keep their chat + personal memory. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memory_facts` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`fact` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
            }
        }

        /** V2 -> V3: adds goods memory + reminders + pending notes. Chat and memory stay untouched. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `items` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`normalizedName` TEXT NOT NULL, " +
                        "`aliases` TEXT NOT NULL, " +
                        "`quantity` REAL, " +
                        "`unit` TEXT NOT NULL, " +
                        "`usualQuantity` REAL, " +
                        "`usualUnit` TEXT NOT NULL, " +
                        "`supplier` TEXT, " +
                        "`priority` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "`lastBoughtAt` INTEGER, " +
                        "`lastNeededAt` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_normalizedName` ON `items` (`normalizedName`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `item_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`itemId` INTEGER NOT NULL, " +
                        "`itemName` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`quantity` REAL, " +
                        "`unit` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_item_events_itemId` ON `item_events` (`itemId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reminders` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`itemId` INTEGER, " +
                        "`text` TEXT NOT NULL, " +
                        "`triggerAt` INTEGER NOT NULL, " +
                        "`repeatRule` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_triggerAt` ON `reminders` (`triggerAt`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_notes` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`text` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}
