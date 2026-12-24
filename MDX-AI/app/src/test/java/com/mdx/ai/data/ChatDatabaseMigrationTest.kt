package com.mdx.ai.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatDatabaseMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ChatDatabase::class.java
    )

    private fun SupportSQLiteDatabase.count(table: String): Int =
        query("SELECT COUNT(*) FROM `$table`").use { c ->
            assertTrue(c.moveToFirst())
            c.getInt(0)
        }

    @Test
    fun `migration 2 to 3 keeps chat and memory and creates goods tables`() {
        helper.createDatabase(DB_2_3, 2).apply {
            execSQL(
                "CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY NOT NULL, " +
                    "`role` TEXT NOT NULL, `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
            )
            execSQL(
                "CREATE TABLE IF NOT EXISTS `memory_facts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`fact` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
            )
            execSQL("INSERT INTO chat_messages (id, role, content, createdAt) VALUES (1, 'user', 'خلاص السكر', 100)")
            execSQL("INSERT INTO chat_messages (id, role, content, createdAt) VALUES (2, 'assistant', 'سجّلت: السكر.', 101)")
            execSQL("INSERT INTO memory_facts (id, fact, createdAt) VALUES (1, 'نسكن في ورقلة', 100)")
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_2_3, 3, true, ChatDatabase.MIGRATION_2_3)

        // old data is untouched
        db.query("SELECT id, role, content FROM chat_messages ORDER BY id").use { c ->
            assertEquals(2, c.count)
            assertTrue(c.moveToFirst())
            assertEquals(1L, c.getLong(0))
            assertEquals("user", c.getString(1))
            assertEquals("خلاص السكر", c.getString(2))
            assertTrue(c.moveToNext())
            assertEquals("سجّلت: السكر.", c.getString(2))
        }
        db.query("SELECT fact FROM memory_facts").use { c ->
            assertEquals(1, c.count)
            assertTrue(c.moveToFirst())
            assertEquals("نسكن في ورقلة", c.getString(0))
        }

        // new tables exist and are empty
        assertEquals(0, db.count("items"))
        assertEquals(0, db.count("item_events"))
        assertEquals(0, db.count("reminders"))
        assertEquals(0, db.count("pending_notes"))

        // the new tables accept rows written with the V3 schema
        db.execSQL(
            "INSERT INTO items (id, name, normalizedName, aliases, quantity, unit, usualQuantity, usualUnit, " +
                "supplier, priority, status, createdAt, updatedAt, lastBoughtAt, lastNeededAt) " +
                "VALUES (1, 'زيت', 'زيت', '', 2, 'لتر', 2, 'لتر', NULL, 1, 'ناقص', 10, 10, NULL, 10)"
        )
        db.execSQL(
            "INSERT INTO item_events (itemId, itemName, type, quantity, unit, createdAt) " +
                "VALUES (1, 'زيت', 'NEEDED', 2, 'لتر', 10)"
        )
        db.execSQL(
            "INSERT INTO reminders (itemId, text, triggerAt, repeatRule, enabled, createdAt) " +
                "VALUES (1, 'نشري الزيت', 999, 'none', 1, 10)"
        )
        db.execSQL("INSERT INTO pending_notes (text, createdAt) VALUES ('جملة', 10)")
        assertEquals(1, db.count("items"))
        assertEquals(1, db.count("item_events"))
        assertEquals(1, db.count("reminders"))
        assertEquals(1, db.count("pending_notes"))
        db.close()
    }

    @Test
    fun `migration 1 to 3 keeps old chat and adds memory and goods`() {
        helper.createDatabase(DB_1_3, 1).apply {
            execSQL(
                "CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY NOT NULL, " +
                    "`role` TEXT NOT NULL, `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
            )
            execSQL("INSERT INTO chat_messages (id, role, content, createdAt) VALUES (5, 'user', 'سلام', 50)")
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_1_3, 3, true, *ChatDatabase.ALL_MIGRATIONS)
        db.query("SELECT content FROM chat_messages WHERE id = 5").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("سلام", c.getString(0))
        }
        assertEquals(0, db.count("memory_facts"))
        assertEquals(0, db.count("items"))
        assertEquals(0, db.count("item_events"))
        assertEquals(0, db.count("reminders"))
        assertEquals(0, db.count("pending_notes"))
        db.close()
    }

    companion object {
        private const val DB_2_3 = "migration-2-3.db"
        private const val DB_1_3 = "migration-1-3.db"
    }
}
