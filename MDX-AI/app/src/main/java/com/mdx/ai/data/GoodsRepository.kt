package com.mdx.ai.data

import androidx.room.withTransaction
import com.mdx.ai.domain.ArabicText
import com.mdx.ai.domain.BackupCodec
import kotlinx.coroutines.flow.Flow

data class UpsertResult(
    val item: ItemEntity,
    val created: Boolean,
    val changed: Boolean,
    val becameNeeded: Boolean,
    val addedAlias: Boolean
)

data class RestoreReport(val items: Int, val events: Int, val reminders: Int, val notes: Int)

/**
 * Single source of truth for the goods memory: items, their real history,
 * local reminders, pending notes ("للمراجعة") and backup/restore.
 */
class GoodsRepository(private val db: ChatDatabase) {
    private val itemDao = db.items()
    private val eventDao = db.itemEvents()
    private val reminderDao = db.reminders()
    private val noteDao = db.pendingNotes()

    fun observeItems(): Flow<List<ItemEntity>> = itemDao.observeAll()
    fun observeReminders(): Flow<List<ReminderEntity>> = reminderDao.observeAll()
    fun observeNotes(): Flow<List<PendingNoteEntity>> = noteDao.observeAll()

    suspend fun allItems(): List<ItemEntity> = itemDao.getAll()
    suspend fun allEvents(): List<ItemEventEntity> = eventDao.getAll()
    suspend fun allReminders(): List<ReminderEntity> = reminderDao.getAll()
    suspend fun allEnabledReminders(): List<ReminderEntity> = reminderDao.getEnabled()
    suspend fun allNotes(): List<PendingNoteEntity> = noteDao.getAll()
    suspend fun itemById(id: Long): ItemEntity? = itemDao.getById(id)
    suspend fun eventsForItem(id: Long): List<ItemEventEntity> = eventDao.forItem(id)
    suspend fun reminderById(id: Long): ReminderEntity? = reminderDao.getById(id)
    suspend fun findItem(name: String?): ItemEntity? = ArabicText.findItem(allItems(), name)
    suspend fun findItemInText(text: String): ItemEntity? = ArabicText.findItemInText(allItems(), text)

    // ------------------------------------------------------------------ items

    /** Add a new item, or update/bring back an existing one to "ناقص" without duplicating it. */
    suspend fun addOrBringNeeded(
        nameInput: String,
        quantity: Double?,
        unit: String?,
        priority: Int?,
        now: Long
    ): UpsertResult {
        val cleanName = nameInput.trim()
        require(cleanName.isNotEmpty()) { "اسم السلعة خاوي." }
        return db.withTransaction {
            val existing = ArabicText.findItem(itemDao.getAll(), cleanName)
            if (existing == null) {
                val key = ArabicText.nameKey(cleanName).ifBlank { ArabicText.normalize(cleanName) }
                val unitClean = unit?.trim().orEmpty()
                val entity = ItemEntity(
                    name = cleanName,
                    normalizedName = key,
                    quantity = quantity,
                    unit = unitClean,
                    usualQuantity = quantity,
                    usualUnit = unitClean,
                    priority = if ((priority ?: 0) > 0) 1 else 0,
                    status = ItemStatus.NEEDED,
                    createdAt = now,
                    updatedAt = now,
                    lastNeededAt = now
                )
                val id = itemDao.insert(entity)
                val saved = entity.copy(id = id)
                eventDao.insert(
                    ItemEventEntity(
                        itemId = id, itemName = saved.name, type = ItemEventType.NEEDED,
                        quantity = saved.quantity, unit = saved.unit, createdAt = now
                    )
                )
                UpsertResult(saved, created = true, changed = true, becameNeeded = true, addedAlias = false)
            } else {
                var aliases = existing.aliases
                var aliasAdded = false
                val typedKey = ArabicText.nameKey(cleanName)
                if (typedKey.isNotBlank() && typedKey != existing.normalizedName && cleanName != existing.name) {
                    val existingAliasKeys = ArabicText.aliasList(aliases).map { ArabicText.nameKey(it) }
                    if (typedKey !in existingAliasKeys) {
                        aliases = (ArabicText.aliasList(aliases) + cleanName).joinToString("\n")
                        aliasAdded = true
                    }
                }
                var qty = existing.quantity
                var unitVal = existing.unit
                var usualQ = existing.usualQuantity
                var usualU = existing.usualUnit
                if (quantity != null) {
                    qty = quantity
                    val u = unit?.trim()
                    if (!u.isNullOrBlank()) unitVal = u
                    usualQ = quantity
                    if (!u.isNullOrBlank()) usualU = u else if (usualU.isBlank()) usualU = unitVal
                } else if (qty == null && usualQ != null) {
                    qty = usualQ
                    if (unitVal.isBlank()) unitVal = usualU
                }
                if (usualQ == null && qty != null) {
                    usualQ = qty
                    if (usualU.isBlank()) usualU = unitVal
                }
                var prio = existing.priority
                if (priority != null && priority > prio) prio = priority
                var status = existing.status
                var lastNeeded = existing.lastNeededAt
                var becameNeeded = false
                if (status != ItemStatus.NEEDED) {
                    status = ItemStatus.NEEDED
                    lastNeeded = now
                    becameNeeded = true
                    if (qty == null && usualQ != null) qty = usualQ
                }
                val changed = aliasAdded || becameNeeded || qty != existing.quantity ||
                    unitVal != existing.unit || usualQ != existing.usualQuantity ||
                    usualU != existing.usualUnit || prio != existing.priority
                if (!changed) {
                    UpsertResult(existing, created = false, changed = false, becameNeeded = false, addedAlias = false)
                } else {
                    val updated = existing.copy(
                        aliases = aliases, quantity = qty, unit = unitVal,
                        usualQuantity = usualQ, usualUnit = usualU, priority = prio,
                        status = status, lastNeededAt = lastNeeded, updatedAt = now
                    )
                    itemDao.update(updated)
                    if (becameNeeded) {
                        eventDao.insert(
                            ItemEventEntity(
                                itemId = updated.id, itemName = updated.name, type = ItemEventType.NEEDED,
                                quantity = updated.quantity, unit = updated.unit, createdAt = now
                            )
                        )
                    }
                    UpsertResult(updated, created = false, changed = true, becameNeeded = becameNeeded, addedAlias = aliasAdded)
                }
            }
        }
    }

    /** "جبت السكر" (or null when the name is not in the list). */
    suspend fun markBoughtByName(name: String, quantity: Double?, unit: String?, now: Long, byId: Long? = null): ItemEntity? =
        db.withTransaction {
            val item = if (byId != null) itemDao.getById(byId) else ArabicText.findItem(itemDao.getAll(), name)
            item?.let { markBoughtInternal(it, quantity, unit, now, name.takeIf { byId == null }) }
        }

    suspend fun markBoughtById(id: Long, now: Long): ItemEntity? =
        db.withTransaction {
            itemDao.getById(id)?.let { markBoughtInternal(it, null, null, now, null) }
        }

    private suspend fun markBoughtInternal(
        item: ItemEntity,
        quantity: Double?,
        unit: String?,
        now: Long,
        typedName: String?
    ): ItemEntity {
        var aliases = item.aliases
        if (typedName != null) {
            val typedKey = ArabicText.nameKey(typedName)
            if (typedKey.isNotBlank() && typedKey != item.normalizedName && typedName.trim() != item.name) {
                val existingAliasKeys = ArabicText.aliasList(aliases).map { ArabicText.nameKey(it) }
                if (typedKey !in existingAliasKeys) aliases = (ArabicText.aliasList(aliases) + typedName.trim()).joinToString("\n")
            }
        }
        var newQty = item.quantity
        var newUnit = item.unit
        var usualQ = item.usualQuantity
        var usualU = item.usualUnit
        if (quantity != null) {
            newQty = quantity
            val u = unit?.trim()
            if (!u.isNullOrBlank()) newUnit = u
            usualQ = quantity
            if (!u.isNullOrBlank()) usualU = u else if (usualU.isBlank()) usualU = newUnit
        }
        if (usualQ == null && newQty != null) {
            usualQ = newQty
            if (usualU.isBlank()) usualU = newUnit
        }
        val updated = item.copy(
            aliases = aliases, quantity = newQty, unit = newUnit,
            usualQuantity = usualQ, usualUnit = usualU,
            status = ItemStatus.AVAILABLE, lastBoughtAt = now, updatedAt = now
        )
        itemDao.update(updated)
        eventDao.insert(
            ItemEventEntity(
                itemId = updated.id, itemName = updated.name, type = ItemEventType.BOUGHT,
                quantity = updated.quantity, unit = updated.unit, createdAt = now
            )
        )
        return updated
    }

    /** "طلبتها" — mark the item as ordered from the supplier. */
    suspend fun markOrderedByName(name: String, now: Long): ItemEntity? =
        db.withTransaction {
            val item = ArabicText.findItem(itemDao.getAll(), name) ?: return@withTransaction null
            markOrderedInternal(item, now)
        }

    suspend fun markOrderedById(id: Long, now: Long): ItemEntity? =
        db.withTransaction { itemDao.getById(id)?.let { markOrderedInternal(it, now) } }

    private suspend fun markOrderedInternal(item: ItemEntity, now: Long): ItemEntity {
        val wasOrdered = item.status == ItemStatus.ORDERED
        val updated = item.copy(status = ItemStatus.ORDERED, updatedAt = now)
        itemDao.update(updated)
        if (!wasOrdered) {
            eventDao.insert(
                ItemEventEntity(
                    itemId = updated.id, itemName = updated.name, type = ItemEventType.ORDERED,
                    quantity = updated.quantity, unit = updated.unit, createdAt = now
                )
            )
        }
        return updated
    }

    /** Bring an item back to "ناقص" (from UI or "جبتها" -> "رجعت خلاص"). */
    suspend fun bringNeededById(id: Long, now: Long, urgent: Boolean = false): UpsertResult? =
        db.withTransaction {
            val item = itemDao.getById(id) ?: return@withTransaction null
            val became = item.status != ItemStatus.NEEDED
            var updated = item
            if (became) {
                val fallbackQty = item.quantity ?: item.usualQuantity
                val fallbackUnit = if (item.quantity == null && item.usualQuantity != null && item.unit.isBlank()) item.usualUnit else item.unit
                updated = item.copy(
                    quantity = fallbackQty, unit = fallbackUnit,
                    status = ItemStatus.NEEDED, lastNeededAt = now, updatedAt = now
                )
            }
            if (urgent && updated.priority == 0) {
                updated = updated.copy(priority = 1, updatedAt = now)
            }
            if (updated != item) {
                itemDao.update(updated)
                if (became) {
                    eventDao.insert(
                        ItemEventEntity(
                            itemId = updated.id, itemName = updated.name, type = ItemEventType.NEEDED,
                            quantity = updated.quantity, unit = updated.unit, createdAt = now
                        )
                    )
                }
            }
            UpsertResult(updated, created = false, changed = updated != item, becameNeeded = became, addedAlias = false)
        }

    suspend fun deleteItem(id: Long) {
        db.withTransaction {
            eventDao.deleteForItem(id)
            reminderDao.deleteForItem(id)
            itemDao.delete(id)
        }
    }

    /**
     * Manual edit from the "تعديل" dialog. Handles status transitions by recording real events:
     * NEEDED logs a shortage, AVAILABLE logs a purchase, ORDERED logs an order.
     */
    suspend fun updateFromEdit(
        itemId: Long,
        newName: String,
        aliases: String,
        quantity: Double?,
        unit: String,
        usualQuantity: Double?,
        usualUnit: String,
        supplier: String?,
        priority: Int,
        status: String,
        now: Long
    ): ItemEntity {
        val cleanName = newName.trim()
        require(cleanName.isNotEmpty()) { "اسم السلعة خاوي." }
        return db.withTransaction {
            val original = itemDao.getById(itemId) ?: throw IllegalArgumentException("السلعة ماشي موجودة.")
            val key = ArabicText.nameKey(cleanName).ifBlank { ArabicText.normalize(cleanName) }
            val duplicate = ArabicText.findItem(itemDao.getAll().filter { it.id != itemId }, cleanName)
            if (duplicate != null) throw IllegalArgumentException("كاين سلعة أخرى بنفس الاسم: ${duplicate.name}.")
            val aliasList = ArabicText.aliasList(aliases).toMutableList()
            if (ArabicText.nameKey(original.name) != key && cleanName != original.name && original.name !in aliasList) {
                aliasList.add(0, original.name)
            }
            val newStatus = if (status in ItemStatus.ALL) status else original.status
            var lastBought = original.lastBoughtAt
            var lastNeeded = original.lastNeededAt
            var eventType: String? = null
            if (newStatus != original.status) {
                when (newStatus) {
                    ItemStatus.NEEDED -> { lastNeeded = now; eventType = ItemEventType.NEEDED }
                    ItemStatus.AVAILABLE -> { lastBought = now; eventType = ItemEventType.BOUGHT }
                    ItemStatus.ORDERED -> eventType = ItemEventType.ORDERED
                }
            }
            val updated = original.copy(
                name = cleanName,
                normalizedName = key,
                aliases = aliasList.joinToString("\n"),
                quantity = quantity,
                unit = unit.trim(),
                usualQuantity = usualQuantity,
                usualUnit = usualUnit.trim(),
                supplier = supplier?.trim()?.takeIf { it.isNotEmpty() },
                priority = if (priority > 0) 1 else 0,
                status = newStatus,
                updatedAt = now,
                lastBoughtAt = lastBought,
                lastNeededAt = lastNeeded
            )
            itemDao.update(updated)
            eventType?.let { type ->
                eventDao.insert(
                    ItemEventEntity(
                        itemId = updated.id, itemName = updated.name, type = type,
                        quantity = updated.quantity, unit = updated.unit, createdAt = now
                    )
                )
            }
            updated
        }
    }

    /** Real count of recorded shortages since [sinceMillis] (used for "واش يخلاص بزاف؟"). */
    suspend fun shortageCountSince(itemId: Long, sinceMillis: Long): Int =
        eventDao.forItem(itemId).count { it.type == ItemEventType.NEEDED && it.createdAt >= sinceMillis }

    // -------------------------------------------------------------- reminders

    suspend fun addReminder(text: String, triggerAt: Long, repeatRule: String, itemId: Long?, now: Long): ReminderEntity {
        val entity = ReminderEntity(
            itemId = itemId,
            text = text.trim().ifEmpty { "تذكير" }.take(500),
            triggerAt = triggerAt,
            repeatRule = if (repeatRule in ReminderRepeat.ALL) repeatRule else ReminderRepeat.NONE,
            enabled = true,
            createdAt = now
        )
        val id = reminderDao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun updateReminder(reminder: ReminderEntity) = reminderDao.update(reminder)
    suspend fun deleteReminder(id: Long) = reminderDao.delete(id)

    // ----------------------------------------------------------- pending notes

    suspend fun addPendingNote(text: String, now: Long): PendingNoteEntity {
        val clean = text.trim().take(500)
        val entity = PendingNoteEntity(text = clean, createdAt = now)
        val id = noteDao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun deletePendingNote(id: Long) = noteDao.delete(id)

    // ------------------------------------------------------------ backup file

    suspend fun exportBackup(now: Long): String = db.withTransaction {
        BackupCodec.encode(
            items = itemDao.getAll(),
            events = eventDao.getAll(),
            reminders = reminderDao.getAll(),
            notes = noteDao.getAll(),
            exportedAt = now
        )
    }

    suspend fun restoreBackup(json: String): RestoreReport {
        val backup = BackupCodec.decode(json) // validate before touching the DB
        return db.withTransaction {
            eventDao.deleteAll()
            reminderDao.deleteAll()
            noteDao.clear()
            itemDao.deleteAll()
            itemDao.insertAll(backup.items)
            eventDao.insertAll(backup.events.map { it.copy(id = 0) })
            reminderDao.insertAll(backup.reminders.map { it.copy(id = 0) })
            noteDao.insertAll(backup.notes.map { it.copy(id = 0) })
            RestoreReport(
                items = backup.items.size,
                events = backup.events.size,
                reminders = backup.reminders.size,
                notes = backup.notes.size
            )
        }
    }
}
