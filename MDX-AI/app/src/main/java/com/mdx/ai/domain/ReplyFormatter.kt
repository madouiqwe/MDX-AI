package com.mdx.ai.domain

import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Short Darja replies built only from what is actually stored. */
object ReplyFormatter {

    fun qtyText(quantity: Double?, unit: String?): String {
        val q = Numbers.format(quantity)
        val u = unit.orEmpty().trim()
        return when {
            q.isNotEmpty() && u.isNotEmpty() -> "$q $u"
            q.isNotEmpty() -> q
            u.isNotEmpty() -> u
            else -> ""
        }
    }

    fun itemLine(item: ItemEntity, includePriority: Boolean = true, includeSupplier: Boolean = false): String {
        val parts = mutableListOf<String>()
        parts += item.name
        qtyText(item.quantity, item.unit).takeIf { it.isNotEmpty() }?.let { parts += it }
        if (includeSupplier) item.supplier?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += "من $it" }
        if (includePriority && item.priority > 0) parts += "مستعجل"
        return parts.joinToString("، ")
    }

    fun buyConfirm(item: ItemEntity): String = "مريح! سجّلت: جبت ${item.name}."

    fun orderedConfirm(item: ItemEntity): String = "سجّلت: طلبت ${item.name}."

    fun deleteConfirm(item: ItemEntity): String = "سجّلت: نحّيت ${item.name} من القائمة."

    fun savedReminderConfirm(text: String, triggerAt: Long, repeatRule: String, now: Long, zone: ZoneId): String {
        val whenText = formatReminderWhen(triggerAt, now, zone)
        val rep = when (repeatRule) {
            com.mdx.ai.data.ReminderRepeat.DAILY -> "، كل يوم"
            com.mdx.ai.data.ReminderRepeat.WEEKLY -> "، كل أسبوع"
            else -> ""
        }
        return "فكرتك $whenText: $text$rep."
    }

    fun formatReminderWhen(triggerAt: Long, now: Long, zone: ZoneId): String {
        val z = Instant.ofEpochMilli(triggerAt).atZone(zone)
        val nowZ = Instant.ofEpochMilli(now).atZone(zone)
        val days = ChronoUnit.DAYS.between(nowZ.toLocalDate(), z.toLocalDate())
        val time = String.format(Locale.US, "%02d:%02d", z.hour, z.minute)
        return when {
            days <= 0L -> "اليوم على $time"
            days == 1L -> "غدوة على $time"
            days in 2..6L -> "${dayName(z.dayOfWeek)} على $time"
            z.year == nowZ.year -> "${z.dayOfMonth}/${z.monthValue} على $time"
            else -> "${z.dayOfMonth}/${z.monthValue}/${z.year} على $time"
        }
    }

    /** "اليوم على 09:30", "أمس على 18:00", "قبل 3 أيام (الاثنين على 10:15)"... */
    fun formatPast(timestamp: Long, now: Long, zone: ZoneId): String {
        val z = Instant.ofEpochMilli(timestamp).atZone(zone)
        val nowZ = Instant.ofEpochMilli(now).atZone(zone)
        val days = ChronoUnit.DAYS.between(z.toLocalDate(), nowZ.toLocalDate())
        val time = String.format(Locale.US, "%02d:%02d", z.hour, z.minute)
        return when {
            days <= 0L -> "اليوم على $time"
            days == 1L -> "أمس على $time"
            days == 2L -> "قبل يومين (${dayName(z.dayOfWeek)} على $time)"
            days in 3..9L -> "قبل $days أيام (${dayName(z.dayOfWeek)} على $time)"
            z.year == nowZ.year -> "${z.dayOfMonth}/${z.monthValue} على $time"
            else -> "${z.dayOfMonth}/${z.monthValue}/${z.year} على $time"
        }
    }

    fun dayName(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "الاثنين"
        DayOfWeek.TUESDAY -> "الثلاثاء"
        DayOfWeek.WEDNESDAY -> "الأربعاء"
        DayOfWeek.THURSDAY -> "الخميس"
        DayOfWeek.FRIDAY -> "الجمعة"
        DayOfWeek.SATURDAY -> "السبت"
        DayOfWeek.SUNDAY -> "الأحد"
    }

    /** Needed items only, urgent first. */
    fun sortNeeded(items: List<ItemEntity>): List<ItemEntity> =
        items.filter { it.status == ItemStatus.NEEDED }
            .sortedWith(compareByDescending<ItemEntity> { it.priority }.thenByDescending { it.updatedAt })

    fun itemShort(item: ItemEntity): String {
        val qty = qtyText(item.quantity, item.unit)
        val flags = mutableListOf<String>()
        if (qty.isNotEmpty()) flags += qty
        if (item.priority > 0) flags += "مستعجل"
        return if (flags.isEmpty()) item.name else "${item.name} (${flags.joinToString("، ")})"
    }

    fun listNeededReply(items: List<ItemEntity>, limit: Int = 12): String {
        val needed = sortNeeded(items)
        if (needed.isEmpty()) {
            val ordered = items.count { it.status == ItemStatus.ORDERED }
            return if (ordered > 0) "ما ناقص والو. كاين $ordered طلبتهم." else "ما ناقص والو. القائمة خاوية."
        }
        val shown = needed.take(limit).joinToString("، ") { itemShort(it) }
        val rest = needed.size - limit
        return "ناقصنا: $shown" + if (rest > 0) "، و$rest أخرى." else "."
    }

    /** Text shared to WhatsApp / SMS for the supplier. */
    fun shareText(items: List<ItemEntity>): String {
        val needed = sortNeeded(items)
        if (needed.isEmpty()) return "ما كاين حتى حاجة ناقصة."
        return buildString {
            appendLine("سلام، هاذي الحاجيات الناقصة:")
            needed.forEach { item ->
                append("• ")
                append(item.name)
                val qty = qtyText(item.quantity, item.unit)
                if (qty.isNotEmpty()) append(": $qty")
                if (item.priority > 0) append(" — مستعجل")
                item.supplier?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" — المورد: $it") }
                appendLine()
            }
        }.trim()
    }

    /** Summary notification body for the needed list (also handles empty list -> null). */
    fun summaryLines(items: List<ItemEntity>): List<String> =
        sortNeeded(items).map { item ->
            val qty = qtyText(item.quantity, item.unit)
            buildString {
                append(item.name)
                if (qty.isNotEmpty()) append(": $qty")
                if (item.priority > 0) append(" (مستعجل)")
            }
        }
}
