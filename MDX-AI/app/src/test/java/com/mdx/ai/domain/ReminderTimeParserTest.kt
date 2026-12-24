package com.mdx.ai.domain

import com.mdx.ai.data.ReminderRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTimeParserTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val now = at(2026, 3, 10, 10, 0)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun parse(text: String): ReminderParseResult =
        ReminderTimeParser.parse(ArabicText.words(text), now, zone)

    @Test
    fun `tomorrow evening with text`() {
        val r = parse("فكرني غدوة على 6 تاع العشية نشري القهوة")
        assertEquals(at(2026, 3, 11, 18, 0), r.triggerAt)
        assertEquals(ReminderRepeat.NONE, r.repeatRule)
        assertEquals("نشري القهوة", r.text)
    }

    @Test
    fun `after one hour with text`() {
        val r = parse("فكرني بعد ساعة على الخبز")
        assertEquals(now + 60L * 60_000L, r.triggerAt)
        assertEquals("الخبز", r.text)
    }

    @Test
    fun `after thirty minutes`() {
        val r = parse("فكرني بعد 30 دقيقة")
        assertEquals(now + 30L * 60_000L, r.triggerAt)
        assertEquals("تذكير", r.text)
    }

    @Test
    fun `after one hour and a half`() {
        val r = parse("فكرني بعد ساعة ونص")
        assertEquals(now + 90L * 60_000L, r.triggerAt)
    }

    @Test
    fun `after two hours`() {
        val r = parse("ذكرني بعد ساعتين")
        assertEquals(now + 120L * 60_000L, r.triggerAt)
    }

    @Test
    fun `every day at seven in the morning`() {
        val r = parse("فكرني كل يوم على 7 تاع الصباح الدوا")
        assertEquals(ReminderRepeat.DAILY, r.repeatRule)
        assertEquals(at(2026, 3, 11, 7, 0), r.triggerAt) // 07:00 already passed at 10:00 -> tomorrow
        assertEquals("الدوا", r.text)
    }

    @Test
    fun `friday at ten thirty`() {
        val r = parse("فكرني الجمعة على 10:30")
        assertEquals(at(2026, 3, 13, 10, 30), r.triggerAt)
        assertEquals("تذكير", r.text)
    }

    @Test
    fun `every friday at two in the afternoon`() {
        val r = parse("فكرني كل جمعة على 2 تاع الزوال")
        assertEquals(ReminderRepeat.WEEKLY, r.repeatRule)
        assertEquals(at(2026, 3, 13, 14, 0), r.triggerAt)
    }

    @Test
    fun `french sentence tomorrow at 18h`() {
        val r = parse("rappel moi demain 18h acheter pain")
        assertEquals(at(2026, 3, 11, 18, 0), r.triggerAt)
        assertEquals("acheter pain", r.text)
    }

    @Test
    fun `night eight means 20h`() {
        val r = parse("فكرني على 8 تاع الليل")
        assertEquals(at(2026, 3, 10, 20, 0), r.triggerAt)
    }

    @Test
    fun `eight in the evening later today`() {
        val r = parse("فكرني على 6 تاع العشية")
        assertEquals(at(2026, 3, 10, 18, 0), r.triggerAt)
    }

    @Test
    fun `tomorrow without a clock time has no trigger`() {
        val r = parse("فكرني غدوة")
        assertNull(r.triggerAt)
    }

    @Test
    fun `clock in the past rolls to tomorrow`() {
        val r = parse("فكرني على 8 تاع الصباح")
        assertEquals(at(2026, 3, 11, 8, 0), r.triggerAt)
    }

    @Test
    fun `day after tomorrow`() {
        val r = parse("فكرني بعد غدوة على 9 تاع الصباح الخبز")
        assertEquals(at(2026, 3, 12, 9, 0), r.triggerAt)
        assertEquals("الخبز", r.text)
    }

    @Test
    fun `hour with half past`() {
        val r = parse("فكرني على 6 ونص تاع العشية")
        assertEquals(at(2026, 3, 10, 18, 30), r.triggerAt)
    }

    @Test
    fun `h24 format`() {
        val r = parse("فكرني على 12:00")
        // 12:00 already passed at 10:00? no, noon is still ahead today
        assertEquals(at(2026, 3, 10, 12, 0), r.triggerAt)
    }
}
