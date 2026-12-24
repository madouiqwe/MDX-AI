package com.mdx.server

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Time helpers shared by the prompt builder, the reply parser and the routes. */
object TimeSupport {

    private val LOCAL_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    private val WEEKDAYS = mapOf(
        DayOfWeek.MONDAY to "الاثنين",
        DayOfWeek.TUESDAY to "الثلاثاء",
        DayOfWeek.WEDNESDAY to "الأربعاء",
        DayOfWeek.THURSDAY to "الخميس",
        DayOfWeek.FRIDAY to "الجمعة",
        DayOfWeek.SATURDAY to "السبت",
        DayOfWeek.SUNDAY to "الأحد"
    )

    fun resolveZone(timezone: String): ZoneId =
        runCatching { ZoneId.of(timezone.trim()) }.getOrElse { ZoneId.systemDefault() }

    /**
     * Anchors "now" on the timestamp the phone sent (its own clock), so reminder
     * times are computed on the same clock the app will check them against.
     */
    fun resolveNow(nowIso: String, zone: ZoneId, fallback: Long): Long {
        val text = nowIso.trim()
        if (text.isEmpty()) return fallback
        val parsed = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .recoverCatching {
                LocalDateTime.parse(text.replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli()
            }
            .getOrNull()
        return parsed?.takeIf { it > 0 } ?: fallback
    }

    fun localText(epochMillis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(LOCAL_FORMAT)

    fun weekdayAr(epochMillis: Long, zone: ZoneId): String =
        WEEKDAYS[Instant.ofEpochMilli(epochMillis).atZone(zone).dayOfWeek] ?: ""

    fun offsetText(epochMillis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).offset.id

    /** Parses epoch millis or a local/offset ISO date-time and returns epoch millis, or null. */
    fun parseTrigger(raw: String, zone: ZoneId): Long? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.all { it.isDigit() }) return text.toLongOrNull()?.takeIf { it > 0 }
        val iso = text.replace(' ', 'T')
        return runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli() }
            .getOrNull()
            ?.takeIf { it > 0 }
    }
}
