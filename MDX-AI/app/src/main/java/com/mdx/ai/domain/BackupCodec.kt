package com.mdx.ai.domain

import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemEventEntity
import com.mdx.ai.data.ItemEventType
import com.mdx.ai.data.ItemStatus
import com.mdx.ai.data.PendingNoteEntity
import com.mdx.ai.data.ReminderEntity
import com.mdx.ai.data.ReminderRepeat
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class GoodsBackup(
    val items: List<ItemEntity>,
    val events: List<ItemEventEntity>,
    val reminders: List<ReminderEntity>,
    val notes: List<PendingNoteEntity>
)

/** JSON backup of the goods memory + reminders + pending notes, stored as a file on the phone. */
object BackupCodec {
    const val FORMAT = "mdx-goods-backup"
    const val VERSION = 1

    private const val MAX_ITEMS = 5000
    private const val MAX_EVENTS = 50000
    private const val MAX_REMINDERS = 2000
    private const val MAX_NOTES = 2000

    fun encode(
        items: List<ItemEntity>,
        events: List<ItemEventEntity>,
        reminders: List<ReminderEntity>,
        notes: List<PendingNoteEntity>,
        exportedAt: Long
    ): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("exportedAt", exportedAt)

        root.put("items", JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("normalizedName", item.normalizedName)
                    put("aliases", item.aliases)
                    put("quantity", item.quantity ?: JSONObject.NULL)
                    put("unit", item.unit)
                    put("usualQuantity", item.usualQuantity ?: JSONObject.NULL)
                    put("usualUnit", item.usualUnit)
                    put("supplier", item.supplier ?: JSONObject.NULL)
                    put("priority", item.priority)
                    put("status", item.status)
                    put("createdAt", item.createdAt)
                    put("updatedAt", item.updatedAt)
                    put("lastBoughtAt", item.lastBoughtAt ?: JSONObject.NULL)
                    put("lastNeededAt", item.lastNeededAt ?: JSONObject.NULL)
                })
            }
        })
        root.put("events", JSONArray().apply {
            events.forEach { e ->
                put(JSONObject().apply {
                    put("itemId", e.itemId)
                    put("itemName", e.itemName)
                    put("type", e.type)
                    put("quantity", e.quantity ?: JSONObject.NULL)
                    put("unit", e.unit)
                    put("createdAt", e.createdAt)
                })
            }
        })
        root.put("reminders", JSONArray().apply {
            reminders.forEach { r ->
                put(JSONObject().apply {
                    put("itemId", r.itemId ?: JSONObject.NULL)
                    put("text", r.text)
                    put("triggerAt", r.triggerAt)
                    put("repeatRule", r.repeatRule)
                    put("enabled", r.enabled)
                    put("createdAt", r.createdAt)
                })
            }
        })
        root.put("notes", JSONArray().apply {
            notes.forEach { n ->
                put(JSONObject().apply {
                    put("text", n.text)
                    put("createdAt", n.createdAt)
                })
            }
        })
        return root.toString(2)
    }

    fun decode(json: String): GoodsBackup {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw IllegalArgumentException("ملف النسخ الاحتياطي ماشي صالح.", e)
        }
        if (root.optString("format") != FORMAT) throw IllegalArgumentException("هذا الملف ماشي نسخة احتياطية تاع MDX.")
        val version = root.optInt("version", -1)
        if (version !in 1..VERSION) throw IllegalArgumentException("نسخة الملف ما تدعمهاش هاذ النسخة.")
        val exportedAt = root.optLong("exportedAt", 0L)
        // org.json's optString turns JSON null into the literal text "null"; read text safely instead.
        fun text(o: JSONObject, key: String, default: String = ""): String =
            if (!o.has(key) || o.isNull(key)) default else o.optString(key, default)

        val itemsArr = root.optJSONArray("items") ?: throw IllegalArgumentException("الملف ناقص فيه السلع.")
        if (itemsArr.length() > MAX_ITEMS) throw IllegalArgumentException("الملف كبير بزاف.")
        val items = mutableListOf<ItemEntity>()
        val ids = mutableSetOf<Long>()
        for (i in 0 until itemsArr.length()) {
            val o = itemsArr.optJSONObject(i) ?: throw IllegalArgumentException("سلعة غير صالحة في الملف.")
            val name = text(o, "name").trim()
            if (name.isEmpty() || name.length > 200) throw IllegalArgumentException("سلعة بلا اسم صالح في الملف.")
            val id = o.optLong("id", 0L)
            if (id <= 0L || !ids.add(id)) throw IllegalArgumentException("معرّف سلعة غير صالح في الملف.")
            val quantity = nullableDouble(o, "quantity")
            if (quantity != null && quantity < 0.0) throw IllegalArgumentException("كمية سالبة في الملف.")
            val usualQuantity = nullableDouble(o, "usualQuantity")
            if (usualQuantity != null && usualQuantity < 0.0) throw IllegalArgumentException("كمية سالبة في الملف.")
            val status = text(o, "status").let { if (it in ItemStatus.ALL) it else ItemStatus.NEEDED }
            val createdAt = o.optLong("createdAt", if (exportedAt > 0) exportedAt else System.currentTimeMillis())
            val normalized = text(o, "normalizedName").ifBlank { ArabicText.nameKey(name) }
            items += ItemEntity(
                id = id,
                name = name,
                normalizedName = normalized,
                aliases = text(o, "aliases"),
                quantity = quantity,
                unit = text(o, "unit"),
                usualQuantity = usualQuantity,
                usualUnit = text(o, "usualUnit"),
                supplier = text(o, "supplier").trim().ifEmpty { null },
                priority = if (o.optInt("priority", 0) > 0) 1 else 0,
                status = status,
                createdAt = createdAt,
                updatedAt = o.optLong("updatedAt", createdAt),
                lastBoughtAt = nullableLong(o, "lastBoughtAt"),
                lastNeededAt = nullableLong(o, "lastNeededAt")
            )
        }
        val byId = items.associateBy { it.id }

        val eventsArr = root.optJSONArray("events") ?: JSONArray()
        if (eventsArr.length() > MAX_EVENTS) throw IllegalArgumentException("الملف كبير بزاف.")
        val events = mutableListOf<ItemEventEntity>()
        for (i in 0 until eventsArr.length()) {
            val o = eventsArr.optJSONObject(i) ?: continue
            val itemId = o.optLong("itemId", 0L)
            val item = byId[itemId] ?: continue
            val type = text(o, "type").let {
                if (it == ItemEventType.NEEDED || it == ItemEventType.BOUGHT || it == ItemEventType.ORDERED) it else ItemEventType.NEEDED
            }
            events += ItemEventEntity(
                itemId = itemId,
                itemName = text(o, "itemName").ifBlank { item.name },
                type = type,
                quantity = nullableDouble(o, "quantity"),
                unit = text(o, "unit"),
                createdAt = o.optLong("createdAt", exportedAt)
            )
        }

        val remindersArr = root.optJSONArray("reminders") ?: JSONArray()
        if (remindersArr.length() > MAX_REMINDERS) throw IllegalArgumentException("الملف كبير بزاف.")
        val reminders = mutableListOf<ReminderEntity>()
        for (i in 0 until remindersArr.length()) {
            val o = remindersArr.optJSONObject(i) ?: continue
            val reminderText = text(o, "text").trim().ifEmpty { "تذكير" }
            val triggerAt = o.optLong("triggerAt", 0L)
            if (triggerAt <= 0L) continue
            val repeatRule = text(o, "repeatRule").let { if (it in ReminderRepeat.ALL) it else ReminderRepeat.NONE }
            val rawItemId = nullableLong(o, "itemId")
            reminders += ReminderEntity(
                itemId = rawItemId?.takeIf { byId.containsKey(it) },
                text = reminderText.take(500),
                triggerAt = triggerAt,
                repeatRule = repeatRule,
                enabled = o.optBoolean("enabled", true),
                createdAt = o.optLong("createdAt", exportedAt)
            )
        }

        val notesArr = root.optJSONArray("notes") ?: JSONArray()
        if (notesArr.length() > MAX_NOTES) throw IllegalArgumentException("الملف كبير بزاف.")
        val notes = mutableListOf<PendingNoteEntity>()
        for (i in 0 until notesArr.length()) {
            val o = notesArr.optJSONObject(i) ?: continue
            val noteText = text(o, "text").trim()
            if (noteText.isEmpty()) continue
            notes += PendingNoteEntity(text = noteText.take(500), createdAt = o.optLong("createdAt", exportedAt))
        }

        return GoodsBackup(items, events, reminders, notes)
    }

    private fun nullableDouble(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val d = o.optDouble(key, Double.NaN)
        if (d.isNaN() || d.isInfinite()) throw IllegalArgumentException("قيمة رقمية غير صالحة في الملف.")
        return d
    }

    private fun nullableLong(o: JSONObject, key: String): Long? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optLong(key, Long.MIN_VALUE)
        return if (v == Long.MIN_VALUE) null else v
    }
}
