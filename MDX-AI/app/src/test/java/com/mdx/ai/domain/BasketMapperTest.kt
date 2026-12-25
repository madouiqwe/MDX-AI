package com.mdx.ai.domain

import com.mdx.ai.data.ApiAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BasketMapperTest {

    private fun add(name: String, quantity: Double? = null, unit: String? = null, priority: String? = "normal", aliases: List<String>? = null): ApiAction =
        ApiAction(type = "add", name = name, quantity = quantity, unit = unit, priority = priority, aliases = aliases)

    @Test
    fun `fromActions maps only add actions and keeps fields`() {
        val drafts = BasketMapper.fromActions(
            listOf(
                add("السكر", quantity = 5.0, unit = "شكاير", priority = "urgent", aliases = listOf("sugar")),
                ApiAction(type = "update", name = "زيت"),
                add("الزيت", quantity = null)
            )
        )
        assertEquals(2, drafts.size)
        assertEquals("السكر", drafts[0].name)
        assertEquals(5.0, drafts[0].quantity!!, 0.0)
        assertEquals("شكاير", drafts[0].unit)
        assertEquals(1, drafts[0].priority)
        assertEquals(listOf("sugar"), drafts[0].aliases)
        assertEquals("الزيت", drafts[1].name)
        assertEquals(null, drafts[1].quantity)
    }

    @Test
    fun `fromActions dedupes by name and caps at eight`() {
        val actions = (1..10).map { add("سلعة $it") }
        val drafts = BasketMapper.fromActions(actions)
        assertEquals(8, drafts.size)
        val dupes = listOf(add("السكر"), add("السكر"))
        assertEquals(1, BasketMapper.fromActions(dupes).size)
    }

    @Test
    fun `fromActions drops actions without a name or with a long name`() {
        val longName = "ن".repeat(201)
        val drafts = BasketMapper.fromActions(listOf(add(""), add(longName)))
        assertTrue(drafts.isEmpty())
    }

    @Test
    fun `manualDraft creates a manual draft`() {
        val draft = BasketMapper.manualDraft("الملح", 3.0, "كيلو", 0, listOf("hal"))
        assertEquals("الملح", draft.name)
        assertEquals(3.0, draft.quantity!!, 0.0)
        assertEquals("كيلو", draft.unit)
        assertEquals(listOf("hal"), draft.aliases)
        assertTrue(draft.manual)
    }

    @Test
    fun `reminderMessage builds the reminder from draft names`() {
        val drafts = listOf(
            BasketDraft(name = "السكر"),
            BasketDraft(name = "الزيت")
        )
        assertEquals("ما تنساش تشري: السكر، الزيت", BasketMapper.reminderMessage(drafts))
        assertNull(BasketMapper.reminderMessage(emptyList()))
    }
}
