package com.mdx.ai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LocalCommandParserTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val now = LocalDateTime.of(2026, 3, 10, 10, 0).atZone(zone).toInstant().toEpochMilli()

    private fun parse(text: String): ParsedCommand = LocalCommandParser.parse(text, now, zone)

    // ------------------------------------------------------------------ add

    @Test
    fun `shortage signal adds the typed name untouched`() {
        val cmd = parse("خلاص السكر") as ParsedCommand.AddItem
        assertEquals("السكر", cmd.name)
        assertNull(cmd.quantity)
        assertNull(cmd.unit)
        assertNull(cmd.priority)
    }

    @Test
    fun `empty and low signals add item`() {
        assertTrue((parse("خلص الزيت") as ParsedCommand.AddItem).name == "الزيت")
        val cmd = parse("ما بقاش الحليب") as ParsedCommand.AddItem
        assertEquals("الحليب", cmd.name)
    }

    @Test
    fun `add verb with quantity unit and urgency`() {
        val cmd = parse("زيد 10 كرطونات زيت، مستعجلة") as ParsedCommand.AddItem
        assertEquals("زيت", cmd.name)
        assertEquals(10.0, cmd.quantity!!, 0.0)
        assertEquals("كرطونات", cmd.unit)
        assertEquals(LocalCommandParser.PRIORITY_URGENT, cmd.priority)
    }

    @Test
    fun `plain name with quantity and unit`() {
        val cmd = parse("سكر 5 شكاير") as ParsedCommand.AddItem
        assertEquals("سكر", cmd.name)
        assertEquals(5.0, cmd.quantity!!, 0.0)
        assertEquals("شكاير", cmd.unit)
    }

    @Test
    fun `quantity before name with word number`() {
        val cmd = parse("خمسة كيلو سكر") as ParsedCommand.AddItem
        assertEquals("سكر", cmd.name)
        assertEquals(5.0, cmd.quantity!!, 0.0)
        assertEquals("كيلو", cmd.unit)
    }

    @Test
    fun `fraction and decimal quantities`() {
        val half = parse("زيد نص كيلو زيت") as ParsedCommand.AddItem
        assertEquals("زيت", half.name)
        assertEquals(0.5, half.quantity!!, 1e-9)
        assertEquals("كيلو", half.unit)

        val decimal = parse("زيد 2,5 لتر حليب") as ParsedCommand.AddItem
        assertEquals("حليب", decimal.name)
        assertEquals(2.5, decimal.quantity!!, 1e-9)
        assertEquals("لتر", decimal.unit)
    }

    @Test
    fun `one and a half quantity`() {
        val cmd = parse("زيد كيلو ونص سكر") as ParsedCommand.AddItem
        assertEquals("سكر", cmd.name)
        assertEquals(1.5, cmd.quantity!!, 1e-9)
        assertEquals("كيلو", cmd.unit)
    }

    @Test
    fun `vague quantity asks exactly one question instead of guessing`() {
        val cmd = parse("شوية سكر") as ParsedCommand.Clarify
        assertEquals(ClarifyKind.QUANTITY_ADD, cmd.waitingFor)
        assertEquals("سكر", cmd.contextName)
        assertTrue(cmd.question.contains("شحال"))

        val cmd2 = parse("زيد زيت بزاف") as ParsedCommand.Clarify
        assertEquals(ClarifyKind.QUANTITY_ADD, cmd2.waitingFor)
        assertEquals("زيت", cmd2.contextName)
    }

    @Test
    fun `add verb without name asks one question`() {
        val cmd = parse("زيد") as ParsedCommand.Clarify
        assertEquals(ClarifyKind.ITEM_NAME, cmd.waitingFor)
    }

    @Test
    fun `typed spelling is preserved`() {
        assertEquals("Sucre roux", (parse("Sucre roux") as ParsedCommand.AddItem).name)
        assertEquals("زَيْت الزيتون", (parse("زَيْت الزيتون") as ParsedCommand.AddItem).name)
    }

    // -------------------------------------------------------------- bought

    @Test
    fun `bought sentence with name`() {
        val cmd = parse("جبت السكر") as ParsedCommand.MarkBought
        assertEquals("السكر", cmd.name)
        assertNull(cmd.quantity)
    }

    @Test
    fun `bought sentence with quantity and unit`() {
        val cmd = parse("شريت 5 كغ سكر") as ParsedCommand.MarkBought
        assertEquals("سكر", cmd.name)
        assertEquals(5.0, cmd.quantity!!, 0.0)
        assertEquals("كغ", cmd.unit)
    }

    @Test
    fun `bought pronoun uses the last referenced item`() {
        val cmd = parse("جبتها") as ParsedCommand.MarkBought
        assertNull(cmd.name)
        val cmd2 = parse("جبت") as ParsedCommand.MarkBought
        assertNull(cmd2.name)
    }

    // -------------------------------------------------------------- delete

    @Test
    fun `delete sentence is only a request`() {
        val cmd = parse("نحّي الزيت") as ParsedCommand.RequestDelete
        assertEquals("الزيت", cmd.name)
        val cmd2 = parse("احذف السكر من القائمة") as ParsedCommand.RequestDelete
        assertEquals("السكر", cmd2.name)
    }

    @Test
    fun `delete without name asks one question`() {
        val cmd = parse("نحّي") as ParsedCommand.Clarify
        assertEquals(ClarifyKind.DELETE_NAME, cmd.waitingFor)
    }

    // ---------------------------------------------------------------- list

    @Test
    fun `list questions`() {
        assertEquals(ParsedCommand.ListNeeded, parse("واش ناقصنا؟"))
        assertEquals(ParsedCommand.ListNeeded, parse("شحال ناقص"))
        assertEquals(ParsedCommand.ListNeeded, parse("الناقص"))
        assertEquals(ParsedCommand.ListNeeded, parse("واش خاصنا نشريو"))
    }

    // ------------------------------------------------------------- queries

    @Test
    fun `last bought query extracts the item`() {
        val cmd = parse("وقتاش جبت السكر آخر مرة؟") as ParsedCommand.QueryLastBought
        assertEquals("السكر", cmd.name)
    }

    @Test
    fun `depletion query with and without an item`() {
        assertNull((parse("واش يخلاص بزاف؟") as ParsedCommand.QueryDepletion).name)
        assertEquals("السكر", (parse("واش السكر يخلاص بزاف؟") as ParsedCommand.QueryDepletion).name)
    }

    // ------------------------------------------------------------- reminders

    @Test
    fun `reminder tomorrow evening with text`() {
        val cmd = parse("فكرني غدوة على 6 تاع العشية نشري القهوة") as ParsedCommand.Remind
        val expected = LocalDateTime.of(2026, 3, 11, 18, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, cmd.triggerAt)
        assertEquals("نشري القهوة", cmd.text)
        assertEquals("none", cmd.repeatRule)
    }

    @Test
    fun `reminder without a time asks one question`() {
        val cmd = parse("فكرني غدوة") as ParsedCommand.Clarify
        assertEquals(ClarifyKind.REMINDER_TIME, cmd.waitingFor)
        assertTrue(cmd.question.contains("وقتاش"))
    }

    // ---------------------------------------------------------- small talk

    @Test
    fun `greetings and identity stay in persona`() {
        assertTrue(parse("صباح الخير") is ParsedCommand.SmallTalk)
        assertEquals("صباح النور! واش ناقص اليوم؟", (parse("صباح الخير") as ParsedCommand.SmallTalk).reply)
        assertTrue((parse("سلام") as ParsedCommand.SmallTalk).reply.contains("واش ناقص"))
        val identity = parse("شكون انت؟") as ParsedCommand.SmallTalk
        assertTrue(identity.reply.contains("MDX"))
        assertTrue(identity.reply.contains("ما نيش إنسان"))
    }

    // ---------------------------------------------------------------- unknown

    @Test
    fun `full sentences go to the AI fallback instead of becoming items`() {
        assertEquals(ParsedCommand.Unknown, parse("قصيدة شعرية عن البحر"))
        assertEquals(ParsedCommand.Unknown, parse("نشري القهوة"))
        assertEquals(ParsedCommand.Unknown, parse("je voudrais acheter du pain"))
    }

    // ----------------------------------------------------------- follow-ups

    @Test
    fun `question answering extracts quantity and unit`() {
        val a = LocalCommandParser.quantityAnswer("5 كغ")!!
        assertEquals(5.0, a.first, 0.0)
        assertEquals("كغ", a.second)
        val b = LocalCommandParser.quantityAnswer("نص كيلو")!!
        assertEquals(0.5, b.first, 1e-9)
        assertEquals("كيلو", b.second)
        assertNull(LocalCommandParser.quantityAnswer("شوية"))
        assertNull(LocalCommandParser.quantityAnswer("سكر"))
    }

    @Test
    fun `plain name answer rejects verbs and questions`() {
        assertEquals("زيت", LocalCommandParser.parsePlainName("زيت"))
        assertNull(LocalCommandParser.parsePlainName("زيد الزيت"))
        assertNull(LocalCommandParser.parsePlainName("وقتاش؟"))
    }
}
