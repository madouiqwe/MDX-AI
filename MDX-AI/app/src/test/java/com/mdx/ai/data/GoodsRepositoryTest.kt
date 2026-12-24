package com.mdx.ai.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mdx.ai.domain.ArabicText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoodsRepositoryTest {

    private lateinit var db: ChatDatabase
    private lateinit var repo: GoodsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = GoodsRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `add creates item with history and spelling variants update instead of duplicating`() = runBlocking {
        val r1 = repo.addOrBringNeeded("سكر", 5.0, "شكاير", 0, 1000)
        assertTrue(r1.created)
        assertTrue(r1.becameNeeded)
        assertEquals(ItemStatus.NEEDED, r1.item.status)
        assertEquals(5.0, r1.item.quantity!!, 0.0)
        assertEquals(5.0, r1.item.usualQuantity!!, 0.0)
        assertEquals("شكاير", r1.item.usualUnit)
        assertEquals(1, repo.eventsForItem(r1.item.id).size)

        // same name with the article: same item, nothing changes, no new shortage event
        val r2 = repo.addOrBringNeeded("السكر", null, null, null, 2000)
        assertFalse(r2.created)
        assertEquals(r1.item.id, r2.item.id)
        assertFalse(r2.changed)
        assertFalse(r2.becameNeeded)
        assertEquals(1, repo.allItems().size)

        // French synonym: same item, quantity updated, alias learned, original name kept
        val r3 = repo.addOrBringNeeded("sucre", 3.0, "كغ", 1, 3000)
        assertFalse(r3.created)
        assertEquals(r1.item.id, r3.item.id)
        assertTrue(r3.addedAlias)
        assertTrue(ArabicText.aliasList(r3.item.aliases).contains("sucre"))
        assertEquals("سكر", r3.item.name)
        assertEquals(3.0, r3.item.quantity!!, 0.0)
        assertEquals(3.0, r3.item.usualQuantity!!, 0.0)
        assertEquals(1, r3.item.priority)
        assertEquals(1, repo.allItems().size)
        assertEquals(1, repo.eventsForItem(r1.item.id).size)
    }

    @Test
    fun `bought then brought back to needed keeps usual quantity and logs real events`() = runBlocking {
        val sugar = repo.addOrBringNeeded("سكر", 5.0, "شكاير", 0, 1000).item

        val bought = repo.markBoughtByName("السكر", null, null, 2000)!!
        assertEquals(sugar.id, bought.id)
        assertEquals(ItemStatus.AVAILABLE, bought.status)
        assertEquals(2000L, bought.lastBoughtAt)
        assertEquals(5.0, bought.quantity!!, 0.0)
        assertEquals(
            listOf(ItemEventType.BOUGHT, ItemEventType.NEEDED),
            repo.eventsForItem(sugar.id).map { it.type }
        )

        val back = repo.bringNeededById(sugar.id, 3000)!!
        assertTrue(back.becameNeeded)
        assertTrue(back.changed)
        assertEquals(ItemStatus.NEEDED, back.item.status)
        assertEquals(3000L, back.item.lastNeededAt)
        assertEquals(5.0, back.item.quantity!!, 0.0) // usual quantity reused
        assertEquals(
            listOf(ItemEventType.NEEDED, ItemEventType.BOUGHT, ItemEventType.NEEDED),
            repo.eventsForItem(sugar.id).map { it.type }
        )

        val again = repo.bringNeededById(sugar.id, 4000)!!
        assertFalse(again.changed)
        assertFalse(again.becameNeeded)
        assertEquals(3, repo.eventsForItem(sugar.id).size)
    }

    @Test
    fun `ordered logs one ORDERED event and bought closes the order`() = runBlocking {
        val oil = repo.addOrBringNeeded("زيت", 2.0, "لتر", 0, 1000).item
        val ordered = repo.markOrderedById(oil.id, 2000)!!
        assertEquals(ItemStatus.ORDERED, ordered.status)
        repo.markOrderedById(oil.id, 3000)!!
        assertEquals(
            listOf(ItemEventType.ORDERED, ItemEventType.NEEDED),
            repo.eventsForItem(oil.id).map { it.type }
        )
        val bought = repo.markBoughtByName("زيت", null, null, 4000)!!
        assertEquals(ItemStatus.AVAILABLE, bought.status)
        assertEquals(4000L, bought.lastBoughtAt)
        assertEquals(3, repo.eventsForItem(oil.id).size)
    }

    @Test
    fun `shortage count uses real history and delete cleans related rows`() = runBlocking {
        val coffee = repo.addOrBringNeeded("قهوة", null, null, 0, 1000).item
        repo.markBoughtByName("قهوة", null, null, 2000)
        repo.addOrBringNeeded("قهوة", null, null, 0, 3000)
        repo.addReminder("نشري القهوة", 9000, ReminderRepeat.NONE, coffee.id, 3000)

        assertEquals(1, repo.shortageCountSince(coffee.id, 2500))
        assertEquals(2, repo.shortageCountSince(coffee.id, 0))

        repo.deleteItem(coffee.id)
        assertNull(repo.itemById(coffee.id))
        assertTrue(repo.eventsForItem(coffee.id).isEmpty())
        assertTrue(repo.allReminders().isEmpty())
    }

    @Test
    fun `manual edit keeps old name as alias, rejects duplicates and logs status changes`() = runBlocking {
        val oil = repo.addOrBringNeeded("زيت", 1.0, "لتر", 0, 1000).item
        val sugar = repo.addOrBringNeeded("سكر", null, null, 0, 1000).item

        val updated = repo.updateFromEdit(
            itemId = oil.id, newName = "زيت زيتون", aliases = "زيتون بلدي",
            quantity = 2.0, unit = "لتر", usualQuantity = 2.0, usualUnit = "لتر",
            supplier = "عمي صالح", priority = 1, status = ItemStatus.NEEDED, now = 2000
        )
        assertEquals("زيت زيتون", updated.name)
        assertEquals(ArabicText.nameKey("زيت زيتون"), updated.normalizedName)
        val aliases = ArabicText.aliasList(updated.aliases)
        assertTrue(aliases.contains("زيت"))
        assertTrue(aliases.contains("زيتون بلدي"))
        assertEquals("عمي صالح", updated.supplier)
        assertEquals(1, updated.priority)
        assertEquals(1, repo.eventsForItem(oil.id).size) // status did not change

        try {
            repo.updateFromEdit(
                itemId = sugar.id, newName = "زيت", aliases = "", quantity = null, unit = "",
                usualQuantity = null, usualUnit = "", supplier = null, priority = 0,
                status = ItemStatus.NEEDED, now = 2500
            )
            fail("duplicate name must be rejected")
        } catch (_: IllegalArgumentException) {
        }

        val bought = repo.updateFromEdit(
            itemId = sugar.id, newName = "سكر", aliases = "", quantity = 5.0, unit = "شكاير",
            usualQuantity = 5.0, usualUnit = "شكاير", supplier = null, priority = 0,
            status = ItemStatus.AVAILABLE, now = 3000
        )
        assertEquals(ItemStatus.AVAILABLE, bought.status)
        assertEquals(3000L, bought.lastBoughtAt)
        assertEquals(ItemEventType.BOUGHT, repo.eventsForItem(sugar.id).first().type)
    }

    @Test
    fun `backup and restore round trip all tables and reject invalid files`() = runBlocking {
        repo.addOrBringNeeded("زيت", 2.0, "لتر", 1, 1000)
        repo.markBoughtByName("زيت", 3.0, "لتر", 2000)
        repo.addOrBringNeeded("زيت", null, null, 0, 3000)
        repo.addOrBringNeeded("سكر", 5.0, "شكاير", 0, 3000)
        repo.addReminder("نشري الخبز", 5000, ReminderRepeat.DAILY, null, 3000)
        repo.addPendingNote("جملة للمراجعة", 3000)

        val json = repo.exportBackup(4000)
        val before = repo.allItems()
        val report = repo.restoreBackup(json)
        assertEquals(2, report.items)
        assertEquals(4, report.events) // زيت: NEEDED + BOUGHT + NEEDED, سكر: NEEDED
        assertEquals(1, report.reminders)
        assertEquals(1, report.notes)
        assertEquals(before, repo.allItems())
        assertEquals(1, repo.allReminders().size)
        assertEquals("نشري الخبز", repo.allReminders()[0].text)
        assertEquals(ReminderRepeat.DAILY, repo.allReminders()[0].repeatRule)

        // restoring again replaces everything instead of duplicating
        val report2 = repo.restoreBackup(json)
        assertEquals(2, report2.items)
        assertEquals(4, repo.allEvents().size)
        assertEquals(1, repo.allReminders().size)

        // invalid backup leaves current data untouched
        try {
            repo.restoreBackup("{}")
            fail("invalid backup must be rejected")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(2, repo.allItems().size)
        assertEquals(4, repo.allEvents().size)
    }
}
