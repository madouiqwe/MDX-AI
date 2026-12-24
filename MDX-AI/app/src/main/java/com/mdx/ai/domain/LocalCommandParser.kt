package com.mdx.ai.domain

import com.mdx.ai.data.ItemEntity
import java.time.ZoneId

/** What the offline parser understood from one sentence. */
sealed interface ParsedCommand {
    /** Add a new item or bring an existing one back to "ناقص" with optional qty/unit/priority. */
    data class AddItem(
        val name: String,
        val quantity: Double? = null,
        val unit: String? = null,
        val priority: Int? = null
    ) : ParsedCommand

    /** "جبت السكر" — name is null when the user only said "جبتها". */
    data class MarkBought(
        val name: String?,
        val quantity: Double? = null,
        val unit: String? = null
    ) : ParsedCommand

    /** "نحّي الزيت" — the app must ask for confirmation before deleting. */
    data class RequestDelete(val name: String) : ParsedCommand

    data object ListNeeded : ParsedCommand

    data class Remind(val text: String, val triggerAt: Long, val repeatRule: String) : ParsedCommand

    data class QueryLastBought(val name: String?) : ParsedCommand
    data class QueryDepletion(val name: String?) : ParsedCommand

    /** Exactly one short question when the name or quantity is unclear. */
    data class Clarify(
        val question: String,
        val waitingFor: ClarifyKind? = null,
        val contextName: String? = null
    ) : ParsedCommand

    data class SmallTalk(val reply: String) : ParsedCommand

    /** "نحي" / "مسح" without a clear name: must ask exactly one question. */
    data object Unknown : ParsedCommand
}

/** What the app is waiting for after a one-question clarification. */
enum class ClarifyKind {
    QUANTITY_ADD,
    QUANTITY_BUY,
    ITEM_NAME,
    BOUGHT_ITEM,
    DELETE_NAME,
    REMINDER_TIME,
    LAST_BOUGHT_NAME,
    DEPLETION_NAME
}

/**
 * Offline parser for the market worker's Arabic / Algerian Darja / French.
 * Pure Kotlin: unit-testable without Android.
 */
object LocalCommandParser {
    const val PRIORITY_NORMAL = 0
    const val PRIORITY_URGENT = 1

    private val URGENT = setOf(
        "مستعجل", "مستعجله", "مستعجلين", "عاجل", "عاجله", "ضروري", "ضروريه",
        "urgent", "urgente", "urgemment", "vite", "سريع", "سريعه", "بسرعه"
    )

    private val ADD_VERBS = setOf("زيد", "ضيف", "اضف", "زود", "حط", "دير", "ajoute", "ajouter", "ajoutez", "add")

    private val BUY_VERBS = setOf(
        "جبت", "جبتو", "جبتها", "جبتهم", "جيبت", "جاب", "جابت", "جابو",
        "شريت", "شريتو", "شريتها", "شريتهم", "تسوقت",
        "لقيت", "لقيتو", "لقيتها", "لقيتهم", "وصل", "وصلت", "وصلني",
        "achete", "achetee", "achetes", "ai achete"
    )

    private val DELETE_VERBS = setOf(
        "نحي", "نحى", "حيد", "احذف", "حذف", "امسح", "مسح", "ازيل", "زيل",
        "supprime", "supprimer", "efface", "effacer", "enleve", "enlever"
    )

    private val NEEDED_WORDS = setOf("خلاص", "خلص", "نقص", "ناقص", "فني", "كمل", "fini")

    private val SHORTAGE_PHRASES = listOf("ما بقاش", "مابقاش", "ما بقاتش", "مبقاتش", "ما بقاو", "مابقاو")

    private val QUERY_STOP = setOf(
        "وقتاش", "وقتاه", "امتى", "متى", "وقت", "اخر", "مره", "مرة", "اخرمره",
        "جبت", "جبتو", "جبتها", "شريت", "شريتو", "لقيت", "تسوقت", "جاب",
        "واش", "راه", "راهي", "في", "علي", "الي", "اللي", "لي", "كان", "كانت",
        "يا", "اخي", "خويا", "من", "فضلك", "لو", "سمحت", "قولي", "باش", "هو", "هي", "بي"
    )

    private val DEPLETION_STOP = setOf(
        "واش", "يخلاص", "يخلص", "تخلاص", "تخلص", "بزاف", "ياسر", "هل", "شحال", "قداش", "كام",
        "راه", "راهي", "هاذي", "هذا", "السلعه", "سلعه", "ديما", "بصح", "زعما", "علي", "في", "يا", "اخي", "خويا"
    )

    private val DELETE_STOP = setOf(
        "من", "في", "القائمه", "القايمه", "الناقص", "علي", "يا", "اخي", "خويا", "لي", "لى",
        "فضلك", "لو", "سمحت", "سلعه", "السلعه", "هاذي", "هذا", "الان", "دروك", "تو", "باش"
    )

    private val BUY_STOP = setOf(
        "يا", "اخي", "خويا", "راه", "راهي", "الي", "اللي", "من", "فضلك", "لو", "سمحت",
        "اليوم", "دروك", "تو", "الان", "علي", "في", "واش", "بصح", "زعما", "باش", "كي", "توا"
    )

    private val ADD_NOISE = setOf(
        "للناقص", "للناقصه", "الناقص", "الناقصه", "القائمه", "القايمه", "في", "علي", "ل", "من",
        "يا", "اخي", "خويا", "راه", "راهي", "واش", "الان", "دروك", "تو", "توا", "بصح", "زعما",
        "السلعه", "سلعه", "هاذي", "هذا"
    )

    private val INTERROGATIVES = setOf(
        "واش", "كيفاش", "علاش", "شكون", "شنو", "وش", "قداش", "شحال", "هل", "وقتاش", "امتى", "متى", "علاه", "لماذا"
    )

    private val PRONOUN_TOKENS = setOf("ها", "ه", "هم", "هن", "هو", "هي", "جبتها", "جبتهم", "جبتو")

    private val RAW_UNITS = listOf(
        "كغ", "كيلو", "كيلوغرام", "كيلوغرامات", "kg", "kilo", "kilos",
        "غ", "غرام", "غرامات", "g", "gramme", "grammes",
        "لتر", "لترات", "litre", "litres", "ل",
        "شكارة", "شكاير", "شكائر", "أكياس", "كيس", "sac", "sacs",
        "كرطون", "كرطونات", "كرتون", "كراتين", "كرطونة", "carton", "cartons",
        "صندوق", "صناديق", "caisse", "caisses",
        "باطة", "باطات", "علبة", "علب", "boite", "boites",
        "حبة", "حبات", "pièce", "pieces", "pièce", "unite", "unites", "وحدة", "وحدات",
        "رزمة", "رزم", "ربطة", "ربطات", "باقة", "lot", "lots", "paquet", "paquets", "باكت", "باكتات",
        "قارورة", "قوارير", "bouteille", "bouteilles", "بيدون", "bidon", "bidons",
        "دلو", "دلاء", "سطل", "سطول", "seau", "seaux",
        "متر", "أمتار", "metre", "metres", "طن", "أطنان", "tonne", "tonnes",
        "صاك", "صكاك", "قفة", "قفف", "سلة", "سلال"
    )

    private val UNIT_WORDS: Set<String> = RAW_UNITS.map { ArabicText.normalize(it) }
        .filter { it.isNotBlank() && !it.contains(' ') }.toSet()

    /** Words that mean a full sentence (wish/verb/question), not a plain item name. */
    private val PLAIN_SENTENCE_STOP = setOf(
        "و", "او", "ثم", "بصح", "لا", "ما", "ماشي", "عن", "مع", "في", "علي", "من", "الى", "حتي",
        "قبل", "بعد", "لازم", "خاصني", "خاصنا", "نحتاج", "نحتاجو", "حاب", "حابه", "حب", "نشري",
        "نشتري", "نشريو", "نحوس", "نطلب", "نمشي", "نروح", "يروح", "راني", "راه", "راهي", "كان",
        "كانت", "اللي", "الذي", "باش", "كي", "وقت", "اذا", "لو", "ليت", "نتمنى", "حبيت", "نحب",
        "acheter", "besoin", "voudrais", "veux", "faut", "je", "tu", "il", "elle", "on", "nous", "vous"
    )

    private val GREETINGS = setOf(
        "سلام", "سلام عليكم", "السلام عليكم", "مرحبا", "اهلا", "صباح الخير", "مساء الخير",
        "صباح النور", "bonjour", "salut", "bonsoir", "hello", "hi"
    )

    private val GREETING_STARTS = listOf("سلام عليكم", "السلام عليكم", "صباح الخير", "مساء الخير", "صباح النور")

    private val THANKS = setOf(
        "شكرا", "شكرا بزاف", "merci", "merci bzaf", "بارك الله فيك", "يعطيك الصحه", "يعطيك العافيه", "صحيت"
    )

    private val IDENTITY_CUES = listOf("شكون انت", "من انت", "واش انت", "انسان انت", "robot", "who are you", "tu es qui")
    private val CAPABILITY_CUES = listOf("واش تقدر", "شنو تقدر", "كيفاش تعاوني", "واش تعرف دير", "شنو دير", "aide")

    // ------------------------------------------------------------------ public

    fun parse(
        text: String,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        items: List<ItemEntity> = emptyList()
    ): ParsedCommand {
        val words = ArabicText.words(text)
        if (words.isEmpty()) return ParsedCommand.Unknown
        val norms = words.map { it.norm }
        val joined = norms.joinToString(" ")
        if (joined.length <= 1) return ParsedCommand.Clarify("واش قلت؟ عاود قولي اسم السلعة.")

        smallTalk(joined, norms, words.size)?.let { return it }

        // ---- "وقتاش جبت السكر آخر مرة؟"
        val lastBoughtCue = norms.any { it in setOf("وقتاش", "وقتاه", "امتي", "متي") } ||
            joined.contains("اخر مره")
        val hasBuyWord = norms.any { it in BUY_VERBS } || joined.contains("جبت")
        if (lastBoughtCue && (hasBuyWord || joined.contains("اخر مره"))) {
            val name = cleanupName(words.filter { it.norm !in QUERY_STOP }.map { it.raw })
            return ParsedCommand.QueryLastBought(name.ifBlank { null })
        }

        // ---- "واش يخلاص بزاف؟" / "واش السكر يخلاص بزاف؟"
        val depletionVerb = norms.any { it in setOf("يخلاص", "يخلص", "تخلاص", "تخلص", "يخلاصنا") } ||
            joined.contains("يخلاص") || joined.contains("يخلص")
        if (depletionVerb && (norms.any { it in setOf("واش", "هل", "شحال", "قداش", "بزاف", "ياسر") } || joined.contains("بزاف"))) {
            val name = cleanupName(words.filter { it.norm !in DEPLETION_STOP }.map { it.raw })
            return ParsedCommand.QueryDepletion(name.ifBlank { null })
        }

        // ---- "واش ناقصنا؟"
        if (isListRequest(joined, norms)) return ParsedCommand.ListNeeded

        // ---- "فكرني غدوة على 6 تاع العشية نشري القهوة"
        if (norms.any { it in ReminderTimeParser.TRIGGERS }) {
            val result = ReminderTimeParser.parse(words, nowMillis, zone)
            val trigger = result.triggerAt
                ?: return ParsedCommand.Clarify("وقتاش تحب نفكرك؟", ClarifyKind.REMINDER_TIME, result.text)
            return ParsedCommand.Remind(result.text, trigger, result.repeatRule)
        }

        // ---- "نحّي الزيت"
        val deleteIdx = norms.indexOfFirst { it in DELETE_VERBS }
        if (deleteIdx >= 0) {
            val rest = words.filterIndexed { idx, w -> idx != deleteIdx && w.norm !in DELETE_STOP }
            val name = cleanupName(rest.map { it.raw })
            if (name.isBlank()) return ParsedCommand.Clarify("واش نحي؟ قولي اسم السلعة.", ClarifyKind.DELETE_NAME)
            return ParsedCommand.RequestDelete(name)
        }

        // ---- "جبت السكر" / "جبتها"
        val buyIdx = norms.indexOfFirst { it in BUY_VERBS }
        if (buyIdx >= 0) {
            val restWords = words.filterIndexed { idx, w -> idx != buyIdx && w.norm !in BUY_STOP }
            val restRaw = cleanupName(restWords.map { it.raw })
            if (restWords.isEmpty() || restRaw.isBlank() || nounsOnlyPronoun(restRaw)) {
                return ParsedCommand.MarkBought(null)
            }
            val ext = extract(restWords)
            if (ext.quantity == null && ext.ambiguous) {
                return if (ext.name.isBlank()) ParsedCommand.MarkBought(null)
                else ParsedCommand.Clarify("شحال جبت من ${ext.name}؟", ClarifyKind.QUANTITY_BUY, ext.name)
            }
            if (ext.name.isBlank()) {
                return if (ext.quantity != null) ParsedCommand.MarkBought(null, ext.quantity, ext.unit)
                else ParsedCommand.MarkBought(null)
            }
            return ParsedCommand.MarkBought(ext.name, ext.quantity, ext.unit)
        }

        // ---- add / shortage: "خلاص السكر", "زيد 10 كرطونات زيت، مستعجلة", "ما بقاش الزيت"
        val addVerbIdx = norms.indexOfFirst { it in ADD_VERBS }
        val neededIdx = norms.indexOfFirst { it in NEEDED_WORDS }
        val hasShortagePhrase = SHORTAGE_PHRASES.any { joined.contains(it) } ||
            (norms.contains("ما") && norms.any { it in setOf("بقاش", "بقاتش", "بقاو") })
        if (addVerbIdx >= 0 || neededIdx >= 0 || hasShortagePhrase) {
            val priority = if (norms.any { it in URGENT }) PRIORITY_URGENT else null
            val rest = words.filter { w ->
                w.norm !in ADD_VERBS && w.norm !in URGENT && w.norm !in NEEDED_WORDS && w.norm !in ADD_NOISE &&
                    w.norm !in setOf("ما", "بقاش", "بقاتش", "بقاو")
            }
            if (rest.isEmpty()) {
                return ParsedCommand.Clarify(
                    if (addVerbIdx >= 0) "واش نزيد؟ قولي اسم السلعة." else "واش خلاص؟ قولي اسم السلعة.",
                    ClarifyKind.ITEM_NAME
                )
            }
            val ext = extract(rest)
            if (ext.name.isBlank()) {
                return if (ext.quantity != null || ext.ambiguous) ParsedCommand.Clarify("واش اسم السلعة؟", ClarifyKind.ITEM_NAME)
                else ParsedCommand.Clarify("واش نزيد؟ قولي اسم السلعة.", ClarifyKind.ITEM_NAME)
            }
            if (ext.quantity == null && ext.ambiguous) {
                return ParsedCommand.Clarify("شحال من ${ext.name}؟", ClarifyKind.QUANTITY_ADD, ext.name)
            }
            return ParsedCommand.AddItem(ext.name, ext.quantity, ext.unit, priority)
        }

        // ---- plain addition: "سكر", "سكر 5 شكاير", "sucre 2 kg"
        if (norms.any { it in INTERROGATIVES }) return ParsedCommand.Unknown
        val priority = if (norms.any { it in URGENT }) PRIORITY_URGENT else null
        val rest = words.filter { it.norm !in URGENT }
        if (rest.isEmpty()) return ParsedCommand.Unknown
        if (rest.size > 5 || rest.any { it.norm in PLAIN_SENTENCE_STOP }) return ParsedCommand.Unknown
        val ext = extract(rest)
        if (ext.name.isBlank()) {
            return if (ext.quantity != null || ext.ambiguous) ParsedCommand.Clarify("واش اسم السلعة؟", ClarifyKind.ITEM_NAME)
            else ParsedCommand.Unknown
        }
        if (ext.quantity == null && ext.ambiguous) return ParsedCommand.Clarify("شحال من ${ext.name}؟", ClarifyKind.QUANTITY_ADD, ext.name)
        if (ArabicText.nameKey(ext.name).length <= 1) return ParsedCommand.Clarify("واش سميت السلعة؟", ClarifyKind.ITEM_NAME)
        return ParsedCommand.AddItem(ext.name, ext.quantity, ext.unit, priority)
    }

    /** If [text] is just an item name (answer to "على أي سلعة؟"), returns the typed name. */
    fun parsePlainName(text: String): String? {
        val words = ArabicText.words(text)
        if (words.isEmpty()) return null
        val norms = words.map { it.norm }
        val joined = norms.joinToString(" ")
        if (norms.any {
                it in ADD_VERBS || it in BUY_VERBS || it in DELETE_VERBS || it in NEEDED_WORDS ||
                    it in URGENT || it in ReminderTimeParser.TRIGGERS || it in INTERROGATIVES
            }
        ) return null
        if (SHORTAGE_PHRASES.any { joined.contains(it) }) return null
        val ext = extract(words)
        return ext.name.ifBlank { null }
    }

    /** Answer to "شحال من ...؟": extracts quantity (and unit) from the user's reply. */
    fun quantityAnswer(text: String): Pair<Double, String?>? {
        val words = ArabicText.words(text)
        if (words.isEmpty()) return null
        val ext = extract(words)
        val qty = ext.quantity ?: return null
        return qty to ext.unit
    }

    // ---------------------------------------------------------------- internals

    private fun smallTalk(joined: String, norms: List<String>, wordCount: Int): ParsedCommand.SmallTalk? {
        if (joined == "صباح الخير" || joined == "صباح النور") return ParsedCommand.SmallTalk("صباح النور! واش ناقص اليوم؟")
        if (joined == "مساء الخير" || joined == "bonsoir") return ParsedCommand.SmallTalk("مساء النور! واش ناقص؟")
        if (joined in GREETINGS || GREETING_STARTS.any { joined == it } ||
            (wordCount <= 3 && norms.firstOrNull() in setOf("سلام", "مرحبا", "اهلا", "bonjour", "salut", "hello"))
        ) return ParsedCommand.SmallTalk("سلام! واش ناقص اليوم؟")

        if (joined in THANKS) return ParsedCommand.SmallTalk("بلا مزية.")
        if (joined.contains("راك") || joined.contains("حالك") || joined in setOf("لاباس", "cv", "ca va", "ça va")) {
            return ParsedCommand.SmallTalk("راني لاباس. واش ناقص؟")
        }
        if (IDENTITY_CUES.any { joined.contains(ArabicText.normalize(it)) }) {
            return ParsedCommand.SmallTalk("أنا MDX، مساعد في المحل. ما نيش إنسان.")
        }
        if (CAPABILITY_CUES.any { joined.contains(ArabicText.normalize(it)) }) {
            return ParsedCommand.SmallTalk("نسجل السلع الناقصة، نعرض القائمة، ونفكرك. قول مثلا: خلاص السكر.")
        }
        return null
    }

    private fun isListRequest(joined: String, norms: List<String>): Boolean {
        val exact = setOf("الناقص", "list", "liste", "la liste", "المشتريات", "قائمة", "قائمه", "النواقص")
        if (joined in exact) return true
        val phrases = listOf(
            "واش ناقصنا", "واش ناقص", "شنو ناقص", "وش ناقص", "واش راه ناقص", "وش راه ناقص",
            "شحال ناقص", "قائمة الناقص", "قائمه الناقص", "قائمة المشتريات", "قائمه المشتريات",
            "عرض الناقص", "وريني الناقص", "ورني الناقص", "شوف الناقص", "الناقص تاعنا",
            "واش خاصنا", "واش نحتاجو", "واش نشريو", "واش لازم", "واش نزيدو", "شوف القائمة", "شوف القائمه"
        )
        return phrases.any { joined.contains(it) } || norms.any { it == "liste" || it == "list" }
    }

    private fun nounsOnlyPronoun(raw: String): Boolean {
        val tokens = ArabicText.words(raw)
        return tokens.isNotEmpty() && tokens.all { it.norm in PRONOUN_TOKENS }
    }

    private fun cleanupName(rawTokens: List<String>): String =
        rawTokens.asSequence()
            .map { ArabicText.stripEdge(it) }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()

    data class Extracted(
        val name: String,
        val quantity: Double?,
        val unit: String?,
        val ambiguous: Boolean
    )

    private fun numericOf(word: Word): Double? {
        val rawClean = ArabicText.asciiDigits(word.raw).trim().replace('٫', '.').replace(',', '.')
        if (Regex("^\\d+(\\.\\d+)?$").matches(rawClean)) rawClean.toDoubleOrNull()?.let { return it }
        val frac = Regex("^(\\d+)/(\\d+)$").matchEntire(rawClean)
        if (frac != null) {
            val a = frac.groupValues[1].toDoubleOrNull()
            val b = frac.groupValues[2].toDoubleOrNull()
            if (a != null && b != null && b != 0.0) return a / b
        }
        return Numbers.parse(word.norm)
    }

    /** "ونص" / "ونصف" / "و نص" right after a quantity: returns (extra token count, added value). */
    private fun halfExtra(words: List<Word>, from: Int): Pair<Int, Double>? {
        if (from < words.size && words[from].norm in setOf("ونص", "ونصف")) return 1 to 0.5
        if (from + 1 < words.size && words[from].norm == "و" && words[from + 1].norm in setOf("نص", "نصف")) return 2 to 0.5
        return null
    }

    /** Extracts "<qty> <unit> <name>" or "<name> <qty> <unit>" while keeping the typed name. */
    private fun extract(words: List<Word>): Extracted {
        var quantity: Double? = null
        var unit: String? = null
        var ambiguous = false
        val nameTokens = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val norm = w.norm
            if (quantity == null) {
                if (norm in Numbers.AMBIGUOUS) {
                    ambiguous = true
                    i++
                    continue
                }
                val halfOfUnit = if (norm in UNIT_WORDS) halfExtra(words, i + 1) else null
                if (halfOfUnit != null) {
                    quantity = 1.0 + halfOfUnit.second
                    unit = ArabicText.stripEdge(w.raw)
                    i += 1 + halfOfUnit.first
                    continue
                }
                val num = numericOf(w)
                val hasDigit = norm.any { it.isDigit() }
                val qualifies = num != null && (hasDigit || words.size > 1)
                if (qualifies) {
                    var value = num!!
                    var j = i + 1
                    val extra = halfExtra(words, j)
                    if (extra != null) {
                        value += extra.second
                        j += extra.first
                    }
                    if (j < words.size && words[j].norm in UNIT_WORDS) {
                        unit = ArabicText.stripEdge(words[j].raw)
                        j++
                    }
                    quantity = value
                    i = j
                    continue
                }
                nameTokens += w.raw
                i++
            } else {
                if (unit == null && norm in UNIT_WORDS) {
                    unit = ArabicText.stripEdge(w.raw)
                } else {
                    nameTokens += w.raw
                }
                i++
            }
        }
        return Extracted(
            name = cleanupName(nameTokens),
            quantity = quantity,
            unit = unit,
            ambiguous = ambiguous
        )
    }
}
