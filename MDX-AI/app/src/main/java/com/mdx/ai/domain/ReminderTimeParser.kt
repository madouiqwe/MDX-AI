package com.mdx.ai.domain

import com.mdx.ai.data.ReminderRepeat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToLong

data class ReminderParseResult(
    val triggerAt: Long?,
    val repeatRule: String,
    val text: String
)

/**
 * Pure Darja/Arabic/French reminder time parser.
 * Understands "غدوة على 6 تاع العشية", "بعد ساعة", "كل يوم على 7 تاع الصباح", "الجمعة 10:30", "demain 18h"...
 */
object ReminderTimeParser {
    val TRIGGERS: Set<String> = setOf(
        "فكرني", "فكروني", "فكريني", "ذكرني", "ذكروني", "ذكريني", "نبهني", "نبهوني", "نبهيني",
        "فكر", "ذكر", "rappel", "rappelle", "rappelmoi", "rappel moi", "rappelle moi"
    )

    private val PERIOD_AM = setOf("الصباح", "صباح", "صباحا", "الصبح", "الفجر", "فجر", "am")
    private val PERIOD_PM = setOf("العشيه", "العشا", "العشاء", "الزوال", "الظهر", "مساء", "مساءا", "pm", "بعد الظهر")
    private val PERIOD_NIGHT = setOf("الليل", "ليلا", "الليله", "tonight")
    private val PERIOD_ALL = PERIOD_AM + PERIOD_PM + PERIOD_NIGHT

    private val WEEKDAYS: Map<String, DayOfWeek> = mapOf(
        "السبت" to DayOfWeek.SATURDAY, "سبت" to DayOfWeek.SATURDAY, "samedi" to DayOfWeek.SATURDAY,
        "الاحد" to DayOfWeek.SUNDAY, "احد" to DayOfWeek.SUNDAY, "dimanche" to DayOfWeek.SUNDAY,
        "الاثنين" to DayOfWeek.MONDAY, "اثنين" to DayOfWeek.MONDAY, "lundi" to DayOfWeek.MONDAY,
        "الثلاثاء" to DayOfWeek.TUESDAY, "ثلاثاء" to DayOfWeek.TUESDAY, "mardi" to DayOfWeek.TUESDAY,
        "الاربعاء" to DayOfWeek.WEDNESDAY, "اربعاء" to DayOfWeek.WEDNESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
        "الخميس" to DayOfWeek.THURSDAY, "خميس" to DayOfWeek.THURSDAY, "jeudi" to DayOfWeek.THURSDAY,
        "الجمعه" to DayOfWeek.FRIDAY, "جمعه" to DayOfWeek.FRIDAY, "vendredi" to DayOfWeek.FRIDAY
    )

    private val TIME_UNITS = setOf(
        "ساعه", "ساعات", "ساعتين", "دقيقه", "دقايق", "دقائق", "يوم", "ايام", "نهار", "اسبوع", "اسابيع", "شهر", "اشهر", "سنه", "سنين"
    )

    private fun unitMinutes(norm: String): Double? = when (norm) {
        "ساعه", "ساعات" -> 60.0
        "ساعتين" -> 120.0
        "دقيقه", "دقايق", "دقائق" -> 1.0
        "يوم", "نهار" -> 1440.0
        "ايام" -> 1440.0
        "اسبوع", "اسابيع" -> 10080.0
        "شهر", "اشهر" -> 43200.0
        "سنه", "سنين" -> 525600.0
        else -> null
    }

    private fun periodAdds(hour: Int, period: String): Int = when {
        period in PERIOD_AM -> if (hour == 12) 0 else hour
        period in PERIOD_PM -> if (hour in 1..11) hour + 12 else hour
        period in PERIOD_NIGHT -> when {
            hour == 12 -> 0
            hour in 1..11 -> hour + 12
            else -> hour
        }
        else -> hour
    }

    private fun parseClockToken(cleanRaw: String): Pair<Int, Int>? {
        val t = cleanRaw.trim().lowercase(Locale.ROOT).replace('H', 'h')
        val withMin = Regex("^(\\d{1,2})[:h.](\\d{2})$").matchEntire(t)
        if (withMin != null) {
            val h = withMin.groupValues[1].toIntOrNull() ?: return null
            val m = withMin.groupValues[2].toIntOrNull() ?: return null
            if (h in 0..24 && m in 0..59) return h.coerceAtMost(23) to m
        }
        val hourOnly = Regex("^(\\d{1,2})h$").matchEntire(t)
        if (hourOnly != null) {
            val h = hourOnly.groupValues[1].toIntOrNull() ?: return null
            if (h in 0..24) return h.coerceAtMost(23) to 0
        }
        return null
    }

    fun parse(allTokens: List<Word>, nowMillis: Long, zone: ZoneId): ReminderParseResult {
        val triggerIndex = allTokens.indexOfFirst { it.norm in TRIGGERS }
        val tokens = if (triggerIndex >= 0) allTokens.drop(triggerIndex + 1) else allTokens
        val cleaned = tokens.dropWhile {
            it.norm in setOf("لي", "لى", "moi", "يا", "اخي", "خويا", "من", "فضلك", "لو", "سمحت")
        }
        val n = cleaned.size
        if (n == 0) return ReminderParseResult(null, ReminderRepeat.NONE, "تذكير")
        val consumed = BooleanArray(n)
        var repeat = ReminderRepeat.NONE
        var weekday: DayOfWeek? = null

        // ---- repetition
        var i = 0
        while (i < n) {
            val t = cleaned[i].norm
            if (consumed[i]) { i++; continue }
            if (t == "كل" && i + 1 < n) {
                val nxt = cleaned[i + 1].norm
                when (nxt) {
                    "يوم", "نهار", "صباح", "مساء", "مساءا", "عشيه", "صباحا" -> {
                        repeat = ReminderRepeat.DAILY; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                    }
                    "اسبوع" -> {
                        repeat = ReminderRepeat.WEEKLY; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                    }
                    in WEEKDAYS -> {
                        repeat = ReminderRepeat.WEEKLY
                        weekday = WEEKDAYS[nxt]
                        consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                    }
                }
            }
            when {
                t in setOf("يوميا", "نهاريا", "quotidien", "quotidiennement") -> {
                    repeat = ReminderRepeat.DAILY; consumed[i] = true
                }
                t in setOf("اسبوعيا", "hebdomadaire") -> {
                    repeat = ReminderRepeat.WEEKLY; consumed[i] = true
                }
                t == "tous" && i + 2 < n && cleaned[i + 1].norm == "les" && cleaned[i + 2].norm == "jours" -> {
                    repeat = ReminderRepeat.DAILY
                    consumed[i] = true; consumed[i + 1] = true; consumed[i + 2] = true; i += 3; continue
                }
                t == "chaque" && i + 1 < n && cleaned[i + 1].norm == "jour" -> {
                    repeat = ReminderRepeat.DAILY; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                }
                t == "chaque" && i + 1 < n && cleaned[i + 1].norm == "semaine" -> {
                    repeat = ReminderRepeat.WEEKLY; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                }
            }
            i++
        }

        // ---- relative: "بعد ساعة", "بعد 10 دقايق", "بعد ساعة ونص"
        var relativeMillis: Long? = null
        var relativeIndex = -1
        run {
            var idx = 0
            while (idx < n) {
                if (consumed[idx] || cleaned[idx].norm != "بعد") { idx++; continue }
                val j = idx + 1
                if (j >= n || consumed[j]) { idx++; continue }
                var endExclusive = -1
                var minutes = 0.0
                val nxt = cleaned[j].norm
                if (nxt in setOf("نص", "نصف") && j + 1 < n && cleaned[j + 1].norm in setOf("ساعه", "ساعات")) {
                    minutes = 30.0; endExclusive = j + 2
                } else if (nxt == "ساعتين") {
                    minutes = 120.0; endExclusive = j + 1
                } else if (nxt in setOf("ساعه", "ساعات", "دقيقه", "دقايق", "دقائق", "يوم", "نهار", "اسبوع", "شهر", "سنه")) {
                    minutes = unitMinutes(nxt) ?: 0.0; endExclusive = j + 1
                } else {
                    val num = Numbers.parse(nxt)
                    if (num != null && j + 1 < n && cleaned[j + 1].norm in TIME_UNITS) {
                        minutes = num * (unitMinutes(cleaned[j + 1].norm) ?: 0.0); endExclusive = j + 2
                    }
                }
                if (endExclusive > 0) {
                    // trailing "ونص" or "و نص"
                    val e = endExclusive
                    if (e < n && cleaned[e].norm in setOf("ونص", "ونصف")) {
                        minutes += 30.0; endExclusive = e + 1
                    } else if (e + 1 < n && cleaned[e].norm == "و" && cleaned[e + 1].norm in setOf("نص", "نصف")) {
                        minutes += 30.0; endExclusive = e + 2
                    }
                    // optional leading "من" before "بعد"
                    val start = if (idx > 0 && cleaned[idx - 1].norm == "من" && !consumed[idx - 1]) idx - 1 else idx
                    for (k in start until endExclusive) consumed[k] = true
                    // "بعد ساعة" means one hour from now
                    if (minutes <= 0.0 && nxt in setOf("ساعه", "ساعات")) minutes = 60.0
                    relativeMillis = (minutes * 60_000.0).roundToLong()
                    relativeIndex = idx
                    break
                }
                idx++
            }
        }

        // ---- day words / weekdays
        var explicitDayOffset: Int? = null
        i = 0
        while (i < n) {
            if (consumed[i]) { i++; continue }
            val t = cleaned[i].norm
            when {
                t in setOf("بعد", "غدوه", "غدا", "بكره", "demain") -> {
                    // "بعد غدوة" = day after tomorrow; "غدوة" = tomorrow
                    if (t == "بعد" && i + 1 < n && !consumed[i + 1] &&
                        cleaned[i + 1].norm in setOf("غدوه", "غدا", "بكره", "demain")
                    ) {
                        explicitDayOffset = 2; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                    }
                    if (t != "بعد") { explicitDayOffset = 1; consumed[i] = true }
                }
                t in setOf("اليوم", "aujourdhui", "الليله", "tonight", "cesoir") -> {
                    explicitDayOffset = 0; consumed[i] = true
                }
                t == "aujourd" && i + 1 < n && cleaned[i + 1].norm == "hui" -> {
                    explicitDayOffset = 0; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                }
                t == "ce" && i + 1 < n && cleaned[i + 1].norm == "soir" -> {
                    explicitDayOffset = 0; consumed[i] = true; consumed[i + 1] = true; i += 2; continue
                }
                t in WEEKDAYS -> { weekday = WEEKDAYS[t]; consumed[i] = true }
            }
            i++
        }

        // ---- clock time
        var clockHour: Int? = null
        var clockMinute = 0
        i = 0
        while (i < n && relativeMillis == null) {
            if (consumed[i]) { i++; continue }
            val tok = cleaned[i]
            val cleanRaw = ArabicText.asciiDigits(tok.raw).lowercase(Locale.ROOT)
            val parsed = parseClockToken(cleanRaw)
            var h: Int? = null
            var m = 0
            var consumePrev = false
            if (parsed != null) {
                h = parsed.first; m = parsed.second
            } else {
                val val0 = Numbers.parse(tok.norm)
                if (val0 != null && Numbers.isWholeNumber(val0) && val0 >= 0 && val0 <= 24) {
                    val prevNorm = if (i > 0 && !consumed[i - 1]) cleaned[i - 1].norm else ""
                    val prevIsHint = prevNorm in setOf("علي", "الساعه", "في", "عند", "ل")
                    var nextIsPeriod = false
                    if (i + 1 < n && !consumed[i + 1]) {
                        val nn = cleaned[i + 1].norm
                        if (nn in PERIOD_ALL) nextIsPeriod = true
                        if (nn == "تاع" && i + 2 < n && cleaned[i + 2].norm in PERIOD_ALL) nextIsPeriod = true
                    }
                    if (prevIsHint || nextIsPeriod) {
                        h = val0.toInt(); consumePrev = prevIsHint
                    }
                }
            }
            if (h != null) {
                consumed[i] = true
                if (consumePrev && i > 0 && !consumed[i - 1]) consumed[i - 1] = true
                // scan modifiers + period after the hour
                var k = i + 1
                var guard = 0
                while (k < n && guard < 5) {
                    if (consumed[k]) { k++; guard++; continue }
                    val t = cleaned[k].norm
                    when {
                        t in setOf("ونص", "ونصف") -> { m += 30; consumed[k] = true; k++; guard++; continue }
                        t == "و" && k + 1 < n && cleaned[k + 1].norm in setOf("نص", "نصف") -> {
                            m += 30; consumed[k] = true; consumed[k + 1] = true; k += 2; guard += 2; continue
                        }
                        t == "والربع" || t == "وربع" -> { m += 15; consumed[k] = true; k++; guard++; continue }
                        t == "و" && k + 1 < n && cleaned[k + 1].norm == "ربع" -> { m += 15; consumed[k] = true; consumed[k + 1] = true; k += 2; guard += 2; continue }
                        t == "الا" && k + 1 < n && cleaned[k + 1].norm == "ربع" -> { m -= 15; consumed[k] = true; consumed[k + 1] = true; k += 2; guard += 2; continue }
                        t == "تاع" && k + 1 < n && cleaned[k + 1].norm in PERIOD_ALL -> {
                            val period = cleaned[k + 1].norm
                            h = periodAdds(h!!, period)
                            consumed[k] = true; consumed[k + 1] = true; k += 2; guard += 2; continue
                        }
                        t in PERIOD_ALL -> { h = periodAdds(h!!, t); consumed[k] = true; k++; guard++; continue }
                        else -> break
                    }
                }
                clockHour = h
                clockMinute = m
                break
            }
            i++
        }

        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val triggerAt: Long? = when {
            relativeMillis != null -> nowMillis + relativeMillis
            clockHour != null -> {
                val today = nowZdt.toLocalDate()
                val totalMinutes = clockHour * 60 + clockMinute
                val normalizedMinutes = ((totalMinutes % 1440) + 1440) % 1440
                val time = LocalTime.of(normalizedMinutes / 60, normalizedMinutes % 60)
                var date: LocalDate = when {
                    weekday != null -> {
                        val todayDow = today.dayOfWeek.value
                        val add = ((weekday.value - todayDow) % 7 + 7) % 7
                        today.plusDays(add.toLong())
                    }
                    explicitDayOffset != null -> today.plusDays(explicitDayOffset.toLong())
                    else -> today
                }
                var dt = LocalDateTime.of(date, time)
                if (dt.atZone(zone).toInstant().toEpochMilli() <= nowMillis) {
                    dt = if (weekday != null) dt.plusDays(7) else dt.plusDays(1)
                }
                dt.atZone(zone).toInstant().toEpochMilli()
            }
            else -> null
        }

        val leftover = cleaned.indices.filter { !consumed[it] }.map { cleaned[it].raw }.toMutableList()
        while (leftover.isNotEmpty() && ArabicText.normalize(leftover.first()) in setOf(
                "علي", "باش", "يا", "اخي", "خويا", "من", "فضلك", "لو", "سمحت"
            )
        ) leftover.removeAt(0)
        val text = leftover.joinToString(" ").trim().ifEmpty { "تذكير" }
        return ReminderParseResult(triggerAt, repeat, text)
    }
}
