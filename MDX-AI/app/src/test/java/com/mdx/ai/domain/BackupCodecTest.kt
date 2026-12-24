package com.mdx.ai.domain

import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemEventEntity
import com.mdx.ai.data.ItemEventType
import com.mdx.ai.data.ItemStatus
import com.mdx.ai.data.PendingNoteEntity
import com.mdx.ai.data.ReminderEntity
import com.mdx.ai.data.ReminderRepeat
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    private val item1 = ItemEntity(
        id = 7, name = "زيت الزيتون", normalizedName = "زيت زيتون", aliases = "huile olive\nزيت الزيتون",
        quantity = 2.0, unit = "لتر", usualQuantity = 2.0, usualUnit = "لتر",
        supplier = "عمي صالح", priority = 1, status = ItemStatus.NEEDED,
        createdAt = 1000, updatedAt = 2000, lastBoughtAt = 1500, lastNeededAt = 2000
    )
    private val item2 = ItemEntity(
        id = 9, name = "سكر", normalizedName = "سكر", aliases = "", quantity = null, unit = "",
        usualQuantity = 5.0, usualUnit = "شكاير", supplier = null, priority = 0, status = ItemStatus.ORDERED,
        createdAt = 1100, updatedAt = 2100, lastBoughtAt = null, lastNeededAt = null
    )
    private val events = listOf(
        ItemEventEntity(1, 7, "زيت الزيتون", ItemEventType.NEEDED, 2.0, "لتر", 2000),
        ItemEventEntity(2, 7, "زيت الزيتون", ItemEventType.BOUGHT, null, "", 1500),
        ItemEventEntity(3, 9, "سكر", ItemEventType.ORDERED, 5.0, "شكاير", 2100)
    )
    private val reminders = listOf(
        ReminderEntity(1, 7, "نشري الزيت", 5000, ReminderRepeat.DAILY, true, 100),
        ReminderEntity(2, null, "نخلّص الفاتورة", 9000, ReminderRepeat.NONE, false, 200)
    )
    private val notes = listOf(PendingNoteEntity(1, "جملة ما فهمتهاش", 3000))

    @Test
    fun `round trip keeps every field`() {
        val json = BackupCodec.encode(listOf(item1, item2), events, reminders, notes, exportedAt = 123456)
        val decoded = BackupCodec.decode(json)

        assertEquals(1, JSONObject(json).getInt("version"))
        assertEquals("mdx-goods-backup", JSONObject(json).getString("format"))
        assertEquals(listOf(item1, item2), decoded.items)
        assertEquals(events.map { it.copy(id = 0) }, decoded.events)
        assertEquals(reminders.map { it.copy(id = 0) }, decoded.reminders)
        assertEquals(notes.map { it.copy(id = 0) }, decoded.notes)
    }

    @Test
    fun `empty backup round trips`() {
        val json = BackupCodec.encode(emptyList(), emptyList(), emptyList(), emptyList(), 1)
        val decoded = BackupCodec.decode(json)
        assertTrue(decoded.items.isEmpty())
        assertTrue(decoded.events.isEmpty())
        assertTrue(decoded.reminders.isEmpty())
        assertTrue(decoded.notes.isEmpty())
    }

    @Test
    fun `invalid json is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("not json {") }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("{}") }
    }

    @Test
    fun `wrong format or future version is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode("""{"format":"other-app","version":1,"items":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode("""{"format":"mdx-goods-backup","version":99,"items":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode("""{"format":"mdx-goods-backup","version":1}""")
        }
    }

    @Test
    fun `bad item rows are rejected`() {
        fun withItems(itemsJson: String): String =
            """{"format":"mdx-goods-backup","version":1,"exportedAt":1,"items":[$itemsJson],"events":[],"reminders":[],"notes":[]}"""

        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(withItems("""{"id":1,"name":"","createdAt":1,"updatedAt":1}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(withItems("""{"id":0,"name":"سكر","createdAt":1,"updatedAt":1}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(withItems("""{"id":1,"name":"سكر","quantity":-3,"createdAt":1,"updatedAt":1}"""))
        }
        // duplicate ids
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode(
                withItems(
                    """{"id":1,"name":"سكر","createdAt":1,"updatedAt":1},""" +
                        """{"id":1,"name":"زيت","createdAt":1,"updatedAt":1}"""
                )
            )
        }
    }

    @Test
    fun `dangling events and reminders are cleaned instead of crashing`() {
        val json = """{
            "format":"mdx-goods-backup","version":1,"exportedAt":50,
            "items":[{"id":1,"name":"سكر","createdAt":10,"updatedAt":10}],
            "events":[{"itemId":99,"itemName":"قديم","type":"BOUGHT","createdAt":5},
                      {"itemId":1,"itemName":"سكر","type":"BOUGHT","createdAt":6}],
            "reminders":[{"itemId":99,"text":"قديم","triggerAt":100,"repeatRule":"none","createdAt":1},
                         {"itemId":1,"text":"بلا وقت","triggerAt":0,"repeatRule":"none","createdAt":1}],
            "notes":[{"text":"  ","createdAt":1},{"text":"ملاحظة","createdAt":2}]
        }"""
        val decoded = BackupCodec.decode(json)
        assertEquals(1, decoded.events.size)
        assertEquals(ItemEventType.BOUGHT, decoded.events[0].type)
        assertEquals(1, decoded.reminders.size)
        assertNull(decoded.reminders[0].itemId)
        assertEquals("قديم", decoded.reminders[0].text)
        assertEquals(1, decoded.notes.size)
        assertNull(decoded.items[0].supplier)
        assertEquals(ItemStatus.NEEDED, decoded.items[0].status)
    }
}
