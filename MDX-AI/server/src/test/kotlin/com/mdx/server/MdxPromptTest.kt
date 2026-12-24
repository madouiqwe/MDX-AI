package com.mdx.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MdxPromptTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val now = LocalDateTime.of(2026, 3, 10, 10, 0).atZone(zone).toInstant().toEpochMilli()

    private fun request(
        items: List<ItemPayload> = emptyList(),
        consent: Boolean = false,
        facts: List<String> = emptyList()
    ) = ChatRequest(
        messages = listOf(Message("user", "سلام"), Message("assistant", "سلام! واش ناقص؟"), Message("user", "حاجة")),
        persona = "worker",
        memoryConsent = consent,
        memoryFacts = facts,
        items = items,
        now = "2026-03-10T10:00:00+01:00",
        timezone = "Africa/Algiers"
    )

    private fun prompt(req: ChatRequest): String = MdxPrompt.systemPrompt(req, now, zone)

    @Test
    fun `system prompt contains persona, clock and action schema`() {
        val text = prompt(request())
        assertTrue(text.contains("MDX"))
        assertTrue(text.contains("ماشي إنسان"))
        assertTrue(text.contains("ما عنديش"))
        assertTrue(text.contains("2026-03-10 10:00"))
        assertTrue(text.contains("الثلاثاء"))
        assertTrue(text.contains("Africa/Algiers"))
        assertTrue(text.contains("+01:00"))
        assertTrue(text.contains(now.toString()))
        assertTrue(text.contains("2026-03-10T10:00:00+01:00"))
        listOf("add", "update", "mark_bought", "delete", "list", "remind", "delayMinutes", "triggerAt").forEach {
            assertTrue("missing $it", text.contains(it))
        }
    }

    @Test
    fun `only provided relevant items are shown with readable dates`() {
        val lastBought = LocalDateTime.of(2026, 3, 9, 8, 30).atZone(zone).toInstant().toEpochMilli()
        val lastNeeded = LocalDateTime.of(2026, 3, 10, 9, 15).atZone(zone).toInstant().toEpochMilli()
        val text = prompt(
            request(
                items = listOf(
                    ItemPayload(
                        name = "زيت الزيتون", quantity = 2.0, unit = "لتر", supplier = "عمي صالح",
                        priority = "urgent", status = "ناقص", usualQuantity = 2.0, usualUnit = "لتر",
                        aliases = listOf("huile olive"), lastBoughtAt = lastBought, lastNeededAt = lastNeeded,
                        shortageCount = 3
                    )
                )
            )
        )
        assertTrue(text.contains("زيت الزيتون"))
        assertTrue(text.contains("\"lastBoughtAt\":\"2026-03-09 08:30\""))
        assertTrue(text.contains("\"lastNeededAt\":\"2026-03-10 09:15\""))
        assertTrue(text.contains("\"shortageCount30d\":3"))
        assertTrue(text.contains("\"priority\":\"urgent\""))
        assertFalse(text.contains("حليب"))
    }

    @Test
    fun `no items tells the model not to invent goods`() {
        val text = prompt(request())
        assertTrue(text.contains("ما لقيتش حتى سلعة مطابقة"))
    }

    @Test
    fun `personal facts are included only with consent`() {
        val facts = listOf("نسكن في ورقلة", "نحب القهوة السادة")
        val without = prompt(request(consent = false, facts = facts))
        assertFalse(without.contains("ورقلة"))
        assertFalse(without.contains("القهوة السادة"))
        assertTrue(without.contains("ما عندكش ذاكرة شخصية"))

        val with = prompt(request(consent = true, facts = facts))
        assertTrue(with.contains("ورقلة"))
        assertTrue(with.contains("القهوة السادة"))

        val consentNoFacts = prompt(request(consent = true, facts = emptyList()))
        assertTrue(consentNoFacts.contains("ما عندكش ذاكرة شخصية"))
    }

    @Test
    fun `fact list is capped at thirty and trimmed`() {
        val facts = (1..40).map { "معلومة $it" }
        val text = prompt(request(consent = true, facts = facts))
        assertTrue(text.contains("معلومة 30"))
        assertFalse(text.contains("معلومة 31"))
    }

    @Test
    fun `build returns system prompt followed by the conversation`() {
        val req = request()
        val messages = MdxPrompt.build(req, now, zone)
        assertEquals(req.messages.size + 1, messages.size)
        assertEquals("system", messages[0].role)
        assertTrue(messages[0].content.contains("MDX"))
        assertEquals(req.messages, messages.drop(1))
    }
}
