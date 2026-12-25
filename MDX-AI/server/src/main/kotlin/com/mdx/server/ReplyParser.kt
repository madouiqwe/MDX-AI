package com.mdx.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.ZoneId
import java.util.Locale

/**
 * Turns the model's raw text into a validated [ChatResponse].
 *
 * - Accepts plain JSON, fenced JSON, or JSON wrapped in prose.
 * - Drops unknown action types and invalid fields instead of trusting them.
 * - Never returns an action claiming a completion that has no action:
 *   if the model claims "سجّلت..." without any action the reply is blanked so the
 *   app stores the sentence under "للمراجعة" instead of showing a false confirmation.
 */
object ReplyParser {

    private const val MAX_REPLY = 600
    private const val MAX_ACTIONS = 6
    private const val MAX_VISION_ACTIONS = 8
    private const val MAX_REMINDER_TEXT = 200
    private const val MAX_NAME = 200
    private const val MAX_TEXT = 300
    private const val MAX_UNIT = 40
    private const val MAX_SUPPLIER = 120
    private const val MAX_ALIASES = 10
    private const val MAX_DELAY_MINUTES = 730L * 24L * 60L
    private const val MAX_AHEAD_MILLIS = 730L * 24L * 60L * 60L * 1000L

    private val STATUSES = setOf("ناقص", "طلبته", "متوفر")

    private val URGENT_WORDS = setOf(
        "urgent", "urgente", "high", "مستعجل", "مستعجلة", "مستعجله", "عاجل", "عاجلة", "عاجله"
    )
    private val NORMAL_WORDS = setOf("normal", "normale", "low", "عادي", "عادية", "عاديه")

    private val DAILY_WORDS = setOf("daily", "day", "everyday", "every day", "يومي", "يوميا", "كل يوم")
    private val WEEKLY_WORDS = setOf("weekly", "week", "every week", "أسبوعي", "اسبوعي", "كل أسبوع")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

    /** Positive claims of a completed mutation; only valid when backed by an action. */
    private val CLAIM_REGEX = Regex(
        "(?:^|[\\s،,.!؟?\\n])(?:سجّ?لت|سجلت|زيدت|زدت|بدّ?لت|بدلت|حذفت|نحّ?يت|نحيت|طلبت|أضفت|اضفت|درت|دّيرت)\\s*[:：]"
    )
    private val CLAIM_LITERALS = listOf(
        "تم الحفظ", "تم حفظ", "تم التسجيل", "تم تسجيل", "تمت الإضافة", "تمت الاضافة",
        "تم الحذف", "تم حذف", "تم التعديل", "تم التبديل", "تمت الإضافة بنجاح",
        "سجّلتها", "سجلتها", "زيدتها", "أضفتها", "اضفتها", "حذفتها", "نحّيتها", "نحيتها",
        "بدلتها", "بدّلتها", "طلبتها"
    )

    fun parse(content: String, nowMillis: Long, zone: ZoneId): ChatResponse {
        val obj = extractObject(content) ?: return ChatResponse(reply = "", actions = emptyList())

        val reply = cleanReply(obj.str("reply") ?: obj.str("message") ?: obj.str("answer"))
        val rawActions: List<JsonElement> = when (val node = obj["actions"] ?: obj["action"]) {
            is JsonArray -> node.toList()
            is JsonObject -> listOf(node)
            else -> emptyList()
        }
        val actions = rawActions.asSequence()
            .mapNotNull { el -> (el as? JsonObject)?.let { normalizeAction(it, nowMillis, zone) } }
            .take(MAX_ACTIONS)
            .toList()

        if (actions.isEmpty()) {
            if (reply.isEmpty()) return ChatResponse(reply = "", actions = emptyList())
            if (claimsCompletion(reply)) return ChatResponse(reply = "", actions = emptyList())
        }
        return ChatResponse(reply = reply, actions = actions)
    }

    // --------------------------------------------------------------- vision parsing

    fun parseVision(content: String, nowMillis: Long, zone: ZoneId): VisionResponse {
        val obj = extractObject(content) ?: return VisionResponse(reply = "", actions = emptyList(), reminderText = null)

        val reply = cleanReply(obj.str("reply") ?: obj.str("message") ?: obj.str("answer"))
        val reminderText = cleanReminderText(obj.str("reminderText"))
        val rawActions: List<JsonElement> = when (val node = obj["actions"] ?: obj["action"]) {
            is JsonArray -> node.toList()
            is JsonObject -> listOf(node)
            else -> emptyList()
        }
        val actions = rawActions.asSequence()
            .mapNotNull { el -> (el as? JsonObject)?.let { normalizeVisionAction(it) } }
            .take(MAX_VISION_ACTIONS)
            .toList()

        if (actions.isEmpty() && (reply.isEmpty() || claimsCompletion(reply))) {
            return VisionResponse(reply = "", actions = emptyList(), reminderText = null)
        }
        return VisionResponse(reply = reply, actions = actions, reminderText = reminderText)
    }

    /** Vision answers only keep "add" actions; anything else is dropped, as are names longer than MAX_NAME. */
    private fun normalizeVisionAction(a: JsonObject): ApiAction? {
        val type = a.str("type")?.lowercase(Locale.ROOT) ?: return null
        if (type != "add") return null
        val name = a.str("name") ?: return null
        if (name.length > MAX_NAME) return null
        return ApiAction(
            type = "add",
            name = name,
            quantity = a.positive("quantity"),
            unit = a.str("unit")?.take(MAX_UNIT),
            supplier = a.str("supplier")?.take(MAX_SUPPLIER),
            priority = if (a.isUrgent()) "urgent" else "normal",
            aliases = a.aliases()
        )
    }

    private fun cleanReminderText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val flattened = raw.replace(Regex("\\s+"), " ").trim()
        val cleaned = flattened.take(MAX_REMINDER_TEXT).trim()
        return if (cleaned.isEmpty()) null else cleaned
    }

    // ------------------------------------------------------------- JSON hunting

    /** Finds the model's JSON object in raw text: plain, fenced, or embedded in prose. */
    private fun extractObject(content: String): JsonObject? {
        val text = content.trim()
        if (text.isEmpty()) return null

        fun tryParse(candidate: String): JsonObject? =
            runCatching { json.parseToJsonElement(candidate) }.getOrNull() as? JsonObject

        // 1) the whole (de-fenced) answer
        val stripped = stripFences(text)
        tryParse(stripped)?.let { return it }

        // 2) first balanced {...} starting at each '{' until one parses
        var from = 0
        while (true) {
            val start = stripped.indexOf('{', from)
            if (start < 0) break
            val candidate = balancedObjectAt(stripped, start)
            if (candidate != null) {
                tryParse(candidate)?.let { return it }
                from = start + 1
            } else {
                from = start + 1
            }
        }

        // 3) raw text in case fences were odd
        if (stripped != text) {
            val start = text.indexOf('{')
            if (start >= 0) balancedObjectAt(text, start)?.let { tryParse(it) }?.let { return it }
        }
        return null
    }

    private fun stripFences(text: String): String {
        var t = text.trim()
        if (t.startsWith("```")) {
            val firstNewline = t.indexOf('\n')
            t = if (firstNewline >= 0) t.substring(firstNewline + 1) else t.removePrefix("```")
            val end = t.lastIndexOf("```")
            if (end >= 0) t = t.substring(0, end)
        }
        return t.trim()
    }

    /** Balanced-brace extraction that respects strings and escapes. */
    private fun balancedObjectAt(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                    if (depth < 0) return null
                }
            }
        }
        return null
    }

    // --------------------------------------------------------------- reply text

    private fun cleanReply(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val flattened = raw.replace(Regex("\\s+"), " ").trim()
        return flattened.take(MAX_REPLY).trim()
    }

    private fun claimsCompletion(reply: String): Boolean {
        if (CLAIM_REGEX.containsMatchIn(reply)) return true
        return CLAIM_LITERALS.any { reply.contains(it) }
    }

    // ------------------------------------------------------------------ actions

    private fun normalizeAction(a: JsonObject, nowMillis: Long, zone: ZoneId): ApiAction? {
        val type = a.str("type")?.lowercase(Locale.ROOT) ?: return null
        return when (type) {
            "add" -> {
                val name = a.str("name")?.take(MAX_NAME) ?: return null
                ApiAction(
                    type = "add",
                    name = name,
                    quantity = a.positive("quantity"),
                    unit = a.str("unit")?.take(MAX_UNIT),
                    supplier = a.str("supplier")?.take(MAX_SUPPLIER),
                    priority = if (a.isUrgent()) "urgent" else "normal",
                    aliases = a.aliases()
                )
            }
            "update" -> {
                val name = a.str("name")?.take(MAX_NAME) ?: return null
                val action = ApiAction(
                    type = "update",
                    name = name,
                    quantity = a.nonNegative("quantity"),
                    unit = a.str("unit")?.take(MAX_UNIT),
                    supplier = a.str("supplier")?.take(MAX_SUPPLIER),
                    priority = a.priorityForUpdate(),
                    status = a.str("status")?.takeIf { it in STATUSES },
                    usualQuantity = a.nonNegative("usualQuantity"),
                    usualUnit = a.str("usualUnit")?.take(MAX_UNIT),
                    aliases = a.aliases()
                )
                val changesSomething = action.quantity != null || action.unit != null || action.supplier != null ||
                    action.priority != null || action.status != null || action.usualQuantity != null ||
                    action.usualUnit != null || action.aliases != null
                action.takeIf { changesSomething }
            }
            "mark_bought" -> {
                val name = a.str("name")?.take(MAX_NAME) ?: return null
                ApiAction(
                    type = "mark_bought",
                    name = name,
                    quantity = a.positive("quantity"),
                    unit = a.str("unit")?.take(MAX_UNIT)
                )
            }
            "delete" -> {
                val name = a.str("name")?.take(MAX_NAME) ?: return null
                ApiAction(type = "delete", name = name)
            }
            "list" -> ApiAction(type = "list")
            "remind" -> {
                val trigger = a.resolveTrigger(nowMillis, zone) ?: return null
                if (trigger <= nowMillis || trigger > nowMillis + MAX_AHEAD_MILLIS) return null
                ApiAction(
                    type = "remind",
                    text = a.str("text")?.take(MAX_TEXT) ?: "تذكير",
                    triggerAt = trigger,
                    repeat = a.repeatRule()
                )
            }
            else -> null
        }
    }

    private fun JsonObject.resolveTrigger(nowMillis: Long, zone: ZoneId): Long? {
        val direct = this["triggerAt"] ?: this["trigger_at"]
        val parsedDirect = when (direct) {
            is JsonPrimitive -> {
                val asNumber = if (direct.isString) direct.content.trim().toLongOrNull() else direct.contentOrNull?.toLongOrNull()
                when {
                    asNumber != null && asNumber > 0 -> asNumber
                    direct.isString -> TimeSupport.parseTrigger(direct.content, zone)
                    else -> null
                }
            }
            else -> null
        }
        if (parsedDirect != null) return parsedDirect

        val delayEl = this["delayMinutes"] ?: this["delay_minutes"]
        if (delayEl is JsonPrimitive) {
            val minutes = delayEl.content.trim().toDoubleOrNull()
            if (minutes != null && minutes.isFinite() && minutes > 0.0 && minutes <= MAX_DELAY_MINUTES) {
                return nowMillis + (minutes * 60_000.0).toLong()
            }
        }
        return null
    }

    private fun JsonObject.repeatRule(): String {
        val raw = str("repeat")?.lowercase(Locale.ROOT) ?: return "none"
        return when {
            raw in DAILY_WORDS -> "daily"
            raw in WEEKLY_WORDS -> "weekly"
            else -> "none"
        }
    }

    private fun JsonObject.str(key: String): String? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        return primitive.content.trim().takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.number(key: String): Double? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        val value = primitive.content.trim().replace(',', '.').toDoubleOrNull() ?: return null
        return value.takeIf { it.isFinite() }
    }

    private fun JsonObject.positive(key: String): Double? = number(key)?.takeIf { it > 0.0 }

    private fun JsonObject.nonNegative(key: String): Double? = number(key)?.takeIf { it >= 0.0 }

    private fun JsonObject.rawPriority(): String? {
        val primitive = this["priority"] as? JsonPrimitive ?: return null
        val text = primitive.content.trim().lowercase(Locale.ROOT)
        return text.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.isUrgent(): Boolean = rawPriority() in URGENT_WORDS

    private fun JsonObject.priorityForUpdate(): String? = when (rawPriority()) {
        null -> null
        in URGENT_WORDS -> "urgent"
        in NORMAL_WORDS -> "normal"
        else -> null
    }

    private fun JsonObject.aliases(): List<String>? {
        val arr = this["aliases"] as? JsonArray ?: return null
        val list = arr.asSequence()
            .mapNotNull { el -> (el as? JsonPrimitive)?.takeIf { it.isString }?.content }
            .map { it.trim().take(80) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_ALIASES)
            .toList()
        return list.ifEmpty { null }
    }
}
