package com.mdx.ai.domain

import com.mdx.ai.data.ItemEntity
import java.util.Locale

/** One whitespace word: [raw] keeps the user's spelling, [norm] is for matching only. */
data class Word(val raw: String, val norm: String)

/**
 * Arabic / Darja / French text helpers. Only used for matching and keys;
 * the display name is always kept exactly as the user typed it.
 */
object ArabicText {
    private val TASHKEEL = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")
    private val PUNCT = Regex("[^\\p{L}\\p{N}]+")
    private val EDGE = "،؛؟?!.,:;()[]{}«»\"'`-–—…_/\\|+=*&^%$#@~<>".toSet()

    private val LETTER_MAP: Map<Char, String> = mapOf(
        'أ' to "ا", 'إ' to "ا", 'آ' to "ا", 'ٱ' to "ا",
        'ة' to "ه", 'ة' to "", // placeholder never used (ة handled below)
        'ى' to "ي", 'ؤ' to "و", 'ئ' to "ي",
        'é' to "e", 'è' to "e", 'ê' to "e", 'ë' to "e",
        'à' to "a", 'â' to "a", 'ä' to "a",
        'î' to "i", 'ï' to "i", 'ì' to "i", 'í' to "i",
        'ô' to "o", 'ö' to "o", 'ò' to "o", 'ó' to "o",
        'ù' to "u", 'û' to "u", 'ü' to "u",
        'ç' to "c", 'ÿ' to "y", 'ñ' to "n",
        'œ' to "oe", 'æ' to "ae"
    )
    private val LETTER_MAP_CLEAN = LETTER_MAP.filterKeys { it != 'ة' }

    fun normalize(input: String): String {
        val sb = StringBuilder(input.length + 8)
        for (ch in input.lowercase(Locale.ROOT)) {
            when {
                ch in '\u0660'..'\u0669' -> sb.append(('0' + (ch - '\u0660')))
                ch in '\u06F0'..'\u06F9' -> sb.append(('0' + (ch - '\u06F0')))
                ch == 'ة' -> sb.append('ه')
                ch == 'ٳ' -> sb.append('ا')
                LETTER_MAP_CLEAN.containsKey(ch) -> sb.append(LETTER_MAP_CLEAN[ch])
                else -> sb.append(ch)
            }
        }
        val noMarks = TASHKEEL.replace(sb.toString(), "")
        return PUNCT.replace(noMarks, " ").trim().replace(Regex("\\s+"), " ")
    }

    /** Converts Arabic-Indic digits to ASCII without touching letters. */
    fun asciiDigits(input: String): String = buildString(input.length) {
        for (ch in input) {
            when {
                ch in '\u0660'..'\u0669' -> append('0' + (ch - '\u0660'))
                ch in '\u06F0'..'\u06F9' -> append('0' + (ch - '\u06F0'))
                ch == '٫' -> append('.')
                else -> append(ch)
            }
        }
    }

    fun words(input: String): List<Word> =
        input.split(Regex("\\s+")).mapNotNull { part ->
            val raw = part.trim { it in EDGE || it.isWhitespace() }
            if (raw.isEmpty()) return@mapNotNull null
            val norm = normalize(raw)
            if (norm.isEmpty()) null else Word(raw, norm)
        }

    fun stripEdge(raw: String): String = raw.trim { it in EDGE || it.isWhitespace() }

    private val FRENCH_ARTICLES = setOf(
        "l", "d", "le", "la", "les", "un", "une", "des", "du", "de"
    )

    private fun stripOne(token: String, isFirst: Boolean, tokenCount: Int): String {
        if (token.startsWith("وال") && token.length >= 5) return token.substring(3)
        if (token.startsWith("بال") && token.length >= 5) return token.substring(3)
        if (token.startsWith("كال") && token.length >= 5) return token.substring(3)
        if (token.startsWith("فال") && token.length >= 5) return token.substring(3)
        if (token.startsWith("لل") && token.length >= 5) return token.substring(2)
        if (token.startsWith("ال") && token.length >= 4) return token.substring(2)
        if (isFirst && tokenCount > 1 && token in FRENCH_ARTICLES) return ""
        return token
    }

    /** Matching key for an item name. Never used for display. */
    fun nameKey(input: String): String =
        normalize(input).split(' ').filter { it.isNotEmpty() }.mapIndexedNotNull { i, t ->
            stripOne(t, i == 0, normalize(input).split(' ').size).ifEmpty { null }
        }.joinToString(" ")

    fun aliasList(aliases: String): List<String> =
        aliases.split('\n', ',', '؛', ';').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Built-in Arabic/Darja/French equivalents for common market goods.
     * Keys are stored normalised so "سكر" and "sucre" resolve to the same group.
     */
    val SYNONYM_GROUPS: List<List<String>> = listOf(
        listOf("سكر", "sucre", "sukkar"),
        listOf("زيت", "huile", "زيوت"),
        listOf("زيت زيتون", "huile d olive", "huile olive", "زيت الزيتون"),
        listOf("قهوة", "cafe", "qahwa", "كافي"),
        listOf("شاي", "the", "tea", "اتاي", "تاي"),
        listOf("حليب", "لبن", "lait"),
        listOf("دقيق", "فرينة", "farine"),
        listOf("سميد", "semoule", "smoule"),
        listOf("خبز", "خبزة", "خبزات", "pain"),
        listOf("ماء", "eau", "water"),
        listOf("ملح", "sel"),
        listOf("أرز", "رز", "riz"),
        listOf("معكرونة", "مكرونة", "عجائن", "pates", "pasta"),
        listOf("طماطم", "طماطة", "مطيشة", "tomate", "tomates"),
        listOf("بطاطا", "بطاطة", "pomme de terre", "pommes de terre"),
        listOf("بصل", "oignon", "oignons"),
        listOf("ثوم", "ail"),
        listOf("حمص", "pois chiche", "pois chiches"),
        listOf("فاصوليا", "لوبيا", "haricot", "haricots"),
        listOf("عدس", "lentille", "lentilles"),
        listOf("بيض", "بيضة", "oeuf", "oeufs"),
        listOf("زبدة", "beurre"),
        listOf("جبن", "فرماج", "fromage"),
        listOf("ياغورت", "yaourt", "yogourt"),
        listOf("صابون", "savon"),
        listOf("جافيل", "javel", "eau de javel"),
        listOf("مناديل", "papier", "mouchoirs"),
        listOf("غاز", "بوتان", "butane", "gaz"),
        listOf("فحم", "charbon"),
        listOf("دجاج", "دجاجة", "poulet"),
        listOf("لحم", "viande"),
        listOf("حوت", "سمك", "poisson"),
        listOf("تمر", "دقلة", "dattes"),
        listOf("عسل", "miel"),
        listOf("تونة", "thon", "thons"),
        listOf("سردين", "sardine", "sardines"),
        listOf("زيتون", "olive", "olives"),
        listOf("خيار", "concombre"),
        listOf("فلفل", "poivre"),
        listOf("كمون", "cumin"),
        listOf("قرفة", "cannelle"),
        listOf("قرنفل", "clou de girofle"),
        listOf("زنجبيل", "gingembre"),
        listOf("سمن", "smen"),
        listOf("عصير", "jus"),
        listOf("حلوى", "bonbon", "bonbons"),
        listOf("بسكويت", "biscuit", "biscuits"),
        listOf("شوكولاطة", "chocolat"),
        listOf("سائل غسيل", "omo"),
        listOf("ماء معدني", "eau minerale")
    )

    private val GROUP_OF: Map<String, Int> = buildMap {
        SYNONYM_GROUPS.forEachIndexed { index, group ->
            group.forEach { term ->
                val key = nameKey(term)
                if (key.isNotEmpty()) put(key, index)
            }
        }
    }

    fun groupId(key: String): Int? = GROUP_OF[key]

    fun itemKeys(item: ItemEntity): Set<String> = buildSet {
        val primary = item.normalizedName.ifBlank { nameKey(item.name) }
        if (primary.isNotBlank()) add(primary)
        aliasList(item.aliases).forEach { alias ->
            val key = nameKey(alias)
            if (key.isNotBlank()) add(key)
        }
    }

    fun matches(item: ItemEntity, queryKey: String): Boolean {
        if (queryKey.isBlank()) return false
        val keys = itemKeys(item)
        if (queryKey in keys) return true
        val g = GROUP_OF[queryKey] ?: return false
        if (keys.any { GROUP_OF[it] == g }) return true
        return GROUP_OF[item.normalizedName.ifBlank { nameKey(item.name) }] == g
    }

    /** Finds an existing item by typed name, alias, article-less form or French/Arabic synonym. */
    fun findItem(items: List<ItemEntity>, rawName: String?): ItemEntity? {
        if (rawName.isNullOrBlank()) return null
        val key = nameKey(rawName)
        if (key.isBlank()) return null
        items.firstOrNull { matches(it, key) }?.let { return it }
        // last resort: the stored name contains the query ("قهوة" -> "قهوة محمصة")
        return items.firstOrNull { item ->
            itemKeys(item).any { k -> key.length >= 3 && k.contains(key) }
                || (key.length >= 3 && item.name.isNotBlank() && normalize(item.name).contains(key))
        }
    }

    private fun tokensWithKeys(text: String): Set<String> = buildSet {
        normalize(text).split(' ').filter { it.isNotEmpty() }.forEach { token ->
            add(token)
            val stripped = nameKey(token)
            if (stripped.isNotEmpty()) add(stripped)
        }
    }

    /** Finds an existing item mentioned inside a longer sentence (e.g. "نشري القهوة"). */
    fun findItemInText(items: List<ItemEntity>, text: String): ItemEntity? {
        val textKey = normalize(text)
        if (textKey.isBlank()) return null
        val tokens = tokensWithKeys(text)
        // exact name/alias phrase first
        val direct = findItem(items, text)
        if (direct != null && itemKeys(direct).any { it == nameKey(text) || textKey == it }) return direct
        val sorted = items.sortedByDescending { nameKey(it.name).length }
        sorted.forEach { item ->
            val keys = itemKeys(item).filter { it.isNotBlank() }
            if (keys.any { k ->
                    val parts = k.split(' ').filter { it.isNotEmpty() }
                    parts.isNotEmpty() && parts.all { it in tokens }
                }
            ) return item
            val group = GROUP_OF[item.normalizedName.ifBlank { nameKey(item.name) }]
            if (group != null) {
                val groupKeys = SYNONYM_GROUPS[group].map { nameKey(it) }.filter { it.isNotBlank() }
                if (groupKeys.any { g -> g.split(' ').all { it in tokens } }) return item
            }
        }
        return null
    }

    /** True when the item, one of its aliases, or one of its synonym terms appears in [normalizedText]. */
    fun mentionedIn(item: ItemEntity, normalizedText: String): Boolean {
        if (normalizedText.isBlank()) return false
        val tokens = tokensWithKeys(normalizedText)
        val keys = (itemKeys(item) + synonymTermsOf(item)).filter { it.isNotBlank() }
        return keys.any { key ->
            val parts = key.split(' ').filter { it.isNotEmpty() }
            parts.isNotEmpty() && parts.all { it in tokens }
        }
    }

    private fun synonymTermsOf(item: ItemEntity): List<String> {
        val primary = item.normalizedName.ifBlank { nameKey(item.name) }
        val group = GROUP_OF[primary] ?: return emptyList()
        return SYNONYM_GROUPS[group].map { nameKey(it) }
    }

    fun shorten(text: String, max: Int = 120): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
