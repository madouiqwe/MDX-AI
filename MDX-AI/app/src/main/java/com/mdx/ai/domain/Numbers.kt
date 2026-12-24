package com.mdx.ai.domain

import java.util.Locale
import kotlin.math.abs

/** Number words and digits used by Darja speech ("عشرة", "نص", "10", "٢٫٥"...). */
object Numbers {
    private val WORDS: Map<String, Double> = mapOf(
        "واحد" to 1.0, "وحده" to 1.0, "وحيدة" to 1.0,
        "زوج" to 2.0, "جوج" to 2.0, "اثنين" to 2.0, "اثنان" to 2.0, "تنين" to 2.0, "زوجه" to 2.0,
        "تلاته" to 3.0, "ثلاثه" to 3.0, "ربعه" to 4.0, "اربعه" to 4.0,
        "خمسه" to 5.0, "سته" to 6.0, "سبعه" to 7.0, "ثمانيه" to 8.0, "تمانيه" to 8.0, "تسعه" to 9.0,
        "عشره" to 10.0, "احدعشر" to 11.0, "اثناعشر" to 12.0,
        "عشرين" to 20.0, "ثلاثين" to 30.0, "اربعين" to 40.0, "خمسين" to 50.0,
        "ستين" to 60.0, "سبعين" to 70.0, "ثمانين" to 80.0, "تسعين" to 90.0,
        "مئه" to 100.0, "مايه" to 100.0, "ميه" to 100.0, "ميتين" to 200.0,
        "الف" to 1000.0, "الفين" to 2000.0,
        "نص" to 0.5, "نصف" to 0.5, "ربع" to 0.25
    )

    /** Vague quantity words: parser asks one question instead of guessing. */
    val AMBIGUOUS: Set<String> = setOf(
        "شويه", "شوي", "شويّة", "بزاف", "ياسر", "قليل", "قليله", "كثير", "كثيره", "قداش", "شحال", "كام", "معتدل"
    )

    fun wordValue(normalizedWord: String): Double? = WORDS[normalizedWord]

    /** Parses "10", "10,5", "10.5", "١٠", "10/2", "خمسة". Returns null when not a number. */
    fun parse(normalizedToken: String): Double? {
        val t = ArabicText.asciiDigits(normalizedToken.trim().lowercase(Locale.ROOT))
        if (t.isEmpty()) return null
        WORDS[t]?.let { return it }
        val frac = Regex("^(\\d+)/(\\d+)$").matchEntire(t)
        if (frac != null) {
            val a = frac.groupValues[1].toDoubleOrNull() ?: return null
            val b = frac.groupValues[2].toDoubleOrNull() ?: return null
            return if (b != 0.0) a / b else null
        }
        val cleaned = t.replace(',', '.')
        if (!Regex("^\\d+(\\.\\d+)?$").matches(cleaned)) return null
        return cleaned.toDoubleOrNull()
    }

    fun isWholeNumber(value: Double): Boolean = abs(value - Math.rint(value)) < 1e-9

    /** 5.0 -> "5", 2.5 -> "2.5". */
    fun format(value: Double?): String {
        if (value == null) return ""
        return if (isWholeNumber(value)) value.toLong().toString() else {
            val s = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
            s
        }
    }
}
