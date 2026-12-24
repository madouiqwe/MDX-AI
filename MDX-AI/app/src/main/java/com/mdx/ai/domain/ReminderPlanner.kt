package com.mdx.ai.domain

import com.mdx.ai.data.ReminderRepeat
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Pure time calculations for local reminders (tested without Android). */
object ReminderPlanner {

    const val SNOOZE_MILLIS: Long = 60L * 60L * 1000L

    /** Next occurrence (today if still ahead, otherwise tomorrow) of a daily summary time. */
    fun nextDailyOccurrence(hour: Int, minute: Int, nowMillis: Long, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        var candidate = LocalDateTime.of(now.toLocalDate(), time).atZone(zone)
        if (candidate.toInstant().toEpochMilli() <= nowMillis) {
            candidate = LocalDateTime.of(now.toLocalDate().plusDays(1), time).atZone(zone)
        }
        return candidate.toInstant().toEpochMilli()
    }

    /**
     * Trigger after a reminder fires: one-shot -> null, daily/weekly -> next future occurrence.
     * Calendar days are added in [zone] so fixed local times survive DST changes.
     */
    fun nextAfterFire(triggerAt: Long, repeatRule: String, nowMillis: Long, zone: ZoneId): Long? {
        val stepDays = when (repeatRule) {
            ReminderRepeat.DAILY -> 1L
            ReminderRepeat.WEEKLY -> 7L
            else -> return null
        }
        var next = Instant.ofEpochMilli(triggerAt).atZone(zone)
        var guard = 0
        while (next.toInstant().toEpochMilli() <= nowMillis && guard < 10_000) {
            next = next.plusDays(stepDays)
            guard++
        }
        return next.toInstant().toEpochMilli()
    }

    /** On boot / clock change: keep future trigger, advance repeating ones, drop missed one-shots. */
    fun rescheduleOnBoot(triggerAt: Long, repeatRule: String, nowMillis: Long, zone: ZoneId): Long? {
        if (triggerAt > nowMillis) return triggerAt
        if (repeatRule == ReminderRepeat.NONE) return null
        return nextAfterFire(triggerAt, repeatRule, nowMillis, zone)
    }

    fun snooze(nowMillis: Long): Long = nowMillis + SNOOZE_MILLIS

    /** "HH:mm" preference -> minutes of day; falls back to [defaultMinutes]. */
    fun parseMinutesOfDay(value: String?, defaultMinutes: Int): Int {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(value?.trim().orEmpty()) ?: return defaultMinutes
        val h = m.groupValues[1].toIntOrNull() ?: return defaultMinutes
        val min = m.groupValues[2].toIntOrNull() ?: return defaultMinutes
        if (h !in 0..23 || min !in 0..59) return defaultMinutes
        return h * 60 + min
    }

    fun formatMinutesOfDay(minutes: Int): String {
        val m = ((minutes % 1440) + 1440) % 1440
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60)
    }
}
