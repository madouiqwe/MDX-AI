package com.mdx.ai.domain

import com.mdx.ai.data.ReminderRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderPlannerTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val now = at(2026, 3, 10, 10, 0)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `next daily occurrence rolls to tomorrow when time has passed`() {
        assertEquals(at(2026, 3, 11, 2, 30), ReminderPlanner.nextDailyOccurrence(2, 30, now, zone))
        assertEquals(at(2026, 3, 11, 10, 0), ReminderPlanner.nextDailyOccurrence(10, 0, now, zone))
        assertEquals(at(2026, 3, 10, 12, 0), ReminderPlanner.nextDailyOccurrence(12, 0, now, zone))
        assertEquals(at(2026, 3, 10, 18, 0), ReminderPlanner.nextDailyOccurrence(18, 0, now, zone))
    }

    @Test
    fun `daily reminder advances to the next day`() {
        val fired = at(2026, 3, 10, 2, 30)
        assertEquals(at(2026, 3, 11, 2, 30), ReminderPlanner.nextAfterFire(fired, ReminderRepeat.DAILY, now, zone))
    }

    @Test
    fun `weekly reminder advances by seven days`() {
        val fired = at(2026, 3, 10, 2, 30)
        assertEquals(at(2026, 3, 17, 2, 30), ReminderPlanner.nextAfterFire(fired, ReminderRepeat.WEEKLY, now, zone))
    }

    @Test
    fun `one shot reminder does not repeat`() {
        assertNull(ReminderPlanner.nextAfterFire(now, ReminderRepeat.NONE, now, zone))
    }

    @Test
    fun `missed daily reminder skips to the next future occurrence`() {
        val old = at(2026, 3, 1, 8, 0)
        assertEquals(at(2026, 3, 11, 8, 0), ReminderPlanner.nextAfterFire(old, ReminderRepeat.DAILY, now, zone))
    }

    @Test
    fun `boot keeps future reminders unchanged`() {
        val future = at(2026, 3, 12, 9, 0)
        assertEquals(future, ReminderPlanner.rescheduleOnBoot(future, ReminderRepeat.NONE, now, zone))
        assertEquals(future, ReminderPlanner.rescheduleOnBoot(future, ReminderRepeat.DAILY, now, zone))
    }

    @Test
    fun `boot drops missed one shot reminders and advances repeating ones`() {
        val past = at(2026, 3, 9, 9, 0)
        assertNull(ReminderPlanner.rescheduleOnBoot(past, ReminderRepeat.NONE, now, zone))
        assertEquals(at(2026, 3, 11, 9, 0), ReminderPlanner.rescheduleOnBoot(past, ReminderRepeat.DAILY, now, zone))
    }

    @Test
    fun `snooze is exactly one hour later`() {
        assertEquals(now + 3_600_000L, ReminderPlanner.snooze(now))
    }

    @Test
    fun `minutes of day parsing and formatting`() {
        assertEquals(150, ReminderPlanner.parseMinutesOfDay("02:30", 0))
        assertEquals(390, ReminderPlanner.parseMinutesOfDay("6:30", 0))
        assertEquals(1080, ReminderPlanner.parseMinutesOfDay("18:00", 0))
        assertEquals(-1, ReminderPlanner.parseMinutesOfDay("24:00", -1))
        assertEquals(-1, ReminderPlanner.parseMinutesOfDay("12:60", -1))
        assertEquals(-1, ReminderPlanner.parseMinutesOfDay("abc", -1))
        assertEquals(150, ReminderPlanner.parseMinutesOfDay(null, 150))
        assertEquals("06:30", ReminderPlanner.formatMinutesOfDay(390))
        assertEquals("02:30", ReminderPlanner.formatMinutesOfDay(150))
    }
}
