package com.mdx.ai

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mdx.ai.data.ChatMessage
import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemPayload
import com.mdx.ai.data.ItemStatus
import com.mdx.ai.data.MemoryFact
import com.mdx.ai.data.PendingNoteEntity
import com.mdx.ai.data.PersonaPreferences
import com.mdx.ai.data.ReminderEntity
import com.mdx.ai.data.ReminderRepeat
import com.mdx.ai.data.RestoreReport
import com.mdx.ai.data.ApiAction
import com.mdx.ai.data.VisionRequest
import com.mdx.ai.domain.ArabicText
import com.mdx.ai.domain.BackupCodec
import com.mdx.ai.domain.BasketDraft
import com.mdx.ai.domain.BasketMapper
import com.mdx.ai.domain.ClarifyKind
import com.mdx.ai.domain.GoodsBackup
import com.mdx.ai.domain.LocalCommandParser
import com.mdx.ai.domain.Numbers
import com.mdx.ai.domain.ParsedCommand
import com.mdx.ai.domain.ReminderPlanner
import com.mdx.ai.domain.ReminderTimeParser
import com.mdx.ai.domain.ReplyFormatter
import com.mdx.ai.vision.BasketImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ClarifyState(
    val kind: ClarifyKind,
    val contextName: String? = null,
    val priority: Int = 0
)

data class PendingDelete(val itemId: Long, val name: String)

data class SummarySlotConfig(val slot: Int, val label: String, val enabled: Boolean, val time: String)

data class MdxUiState(
    val messages: List<ChatMessage> = emptyList(),
    val items: List<ItemEntity> = emptyList(),
    val notes: List<PendingNoteEntity> = emptyList(),
    val reminders: List<ReminderEntity> = emptyList(),
    val facts: List<MemoryFact> = emptyList(),
    val thinking: Boolean = false,
    val listening: Boolean = false,
    val pendingDelete: PendingDelete? = null,
    val memoryConsent: Boolean = false,
    val voiceEnabled: Boolean = true,
    val summarySlots: List<SummarySlotConfig> = emptyList(),
    val notice: String? = null,
    val basketPhotoPath: String? = null,
    val basketDrafts: List<BasketDraft> = emptyList(),
    val basketBusy: Boolean = false,
    val basketReply: String? = null,
    val basketError: String? = null,
    val basketReminderText: String? = null,
    val basketNote: String = ""
) {
    val needed: List<ItemEntity> get() = items.filter { it.status == ItemStatus.NEEDED }
    val urgent: List<ItemEntity> get() = needed.filter { it.priority > 0 }
    val normal: List<ItemEntity> get() = needed.filter { it.priority <= 0 }
    val ordered: List<ItemEntity> get() = items.filter { it.status == ItemStatus.ORDERED }
    val available: List<ItemEntity> get() = items.filter { it.status == ItemStatus.AVAILABLE }
    val basketPending: Boolean get() = basketDrafts.isNotEmpty()
}

/**
 * Orchestrates the whole chat pipeline:
 * local parser first (always truthful, works offline) -> server AI only for sentences
 * the local parser cannot handle -> every returned action is validated and executed
 * locally before a confirmation is shown.
 */
class MdxViewModel(application: Application) : AndroidViewModel(application) {

    private val container = getApplication<MdxApp>().container
    private val goods = container.goodsRepository
    private val chat = container.chatRepository
    private val prefs = container.prefs
    private val scheduler = container.reminderScheduler

    /** Bumped when the basket is cleared, to invalidate in-flight photo recognition. */
    private var basketGeneration = 0

    private val _state = MutableStateFlow(MdxUiState())
    val state: StateFlow<MdxUiState> = _state.asStateFlow()

    /** Replies that should be read aloud (only after voice input, when voice is enabled). */
    private val _speech = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val speech: SharedFlow<String> = _speech.asSharedFlow()

    /** Only touched from the main thread (viewModelScope), one send at a time. */
    private var clarifyState: ClarifyState? = null

    init {
        refreshPrefs()
        viewModelScope.launch {
            val history = chat.loadHistory()
            _state.update { it.copy(messages = history) }
        }
        viewModelScope.launch { goods.observeItems().collect { list -> _state.update { it.copy(items = list) } } }
        viewModelScope.launch { goods.observeNotes().collect { list -> _state.update { it.copy(notes = list) } } }
        viewModelScope.launch { goods.observeReminders().collect { list -> _state.update { it.copy(reminders = list) } } }
        viewModelScope.launch { container.db.memory().observeAll().collect { list -> _state.update { it.copy(facts = list) } } }
    }

    // ------------------------------------------------------------------ prefs

    private fun refreshPrefs() {
        val slots = PersonaPreferences.DEFAULT_SUMMARY_TIMES.indices.map { slot ->
            SummarySlotConfig(
                slot = slot,
                label = PersonaPreferences.SLOT_LABELS[slot],
                enabled = prefs.summaryEnabled(slot),
                time = prefs.summaryTime(slot)
            )
        }
        _state.update {
            it.copy(
                memoryConsent = prefs.memoryConsent(),
                voiceEnabled = prefs.voiceEnabled(),
                summarySlots = slots
            )
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    fun setListening(value: Boolean) = _state.update { it.copy(listening = value) }

    fun setSummaryEnabled(slot: Int, enabled: Boolean) {
        prefs.setSummaryEnabled(slot, enabled)
        scheduler.scheduleAllSummaries()
        refreshPrefs()
    }

    fun setSummaryTime(slot: Int, raw: String): Boolean {
        val minutes = ReminderPlanner.parseMinutesOfDay(raw.trim(), -1)
        if (minutes < 0) {
            notice("الوقت ماشي صحيح. اكتبو كيما 06:30.")
            return false
        }
        prefs.setSummaryTime(slot, ReminderPlanner.formatMinutesOfDay(minutes))
        scheduler.scheduleAllSummaries()
        refreshPrefs()
        return true
    }

    fun setVoiceEnabled(enabled: Boolean) {
        prefs.setVoiceEnabled(enabled)
        refreshPrefs()
    }

    fun serverUrl(): String = prefs.serverUrl()

    fun serverToken(): String = prefs.serverToken()

    fun setServer(rawUrl: String, rawToken: String) {
        val typed = rawUrl.trim()
        val url = if (typed.isEmpty() || "://" in typed) typed else "http://$typed"
        if (url.isNotEmpty() && url.toHttpUrlOrNull() == null) {
            notice("عنوان السيرفر ماشي صحيح.")
            return
        }
        val token = rawToken.trim()
        if (token.any { it !in '!'..'~' }) {
            notice("الرمز السري خاصو حروف وأرقام لاتينية بلا فراغ.")
            return
        }
        prefs.setServer(url, token)
        notice("سجّلت إعدادات السيرفر.")
    }

    fun setMemoryConsent(enabled: Boolean) {
        prefs.setMemoryConsent(enabled)
        refreshPrefs()
    }

    fun notificationAsked(): Boolean = prefs.notificationAsked()

    fun markNotificationAsked() = prefs.setNotificationAsked()

    // ------------------------------------------------------------- chat input

    fun send(text: String, fromVoice: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty() || _state.value.thinking) return
        viewModelScope.launch {
            _state.update { it.copy(thinking = true) }
            var toSpeak: String? = null
            try {
                addMessage("user", clean)
                val reply = process(clean)
                addMessage("assistant", reply)
                if (fromVoice && prefs.voiceEnabled()) toSpeak = reply
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val fallback = "وقع مشكل. عاود جرّب."
                runCatching { addMessage("assistant", fallback) }
                if (fromVoice && prefs.voiceEnabled()) toSpeak = fallback
            } finally {
                _state.update { it.copy(thinking = false) }
            }
            toSpeak?.let { _speech.tryEmit(it) }
        }
    }

    private suspend fun addMessage(role: String, content: String) {
        val msg = ChatMessage(System.nanoTime(), role, content)
        chat.save(msg)
        _state.update { it.copy(messages = it.messages + msg) }
    }

    /** Clears the chat history only. Goods memory, notes and reminders stay untouched. */
    fun clearChat() {
        viewModelScope.launch {
            chat.clear()
            clarifyState = null
            _state.update { it.copy(messages = emptyList(), pendingDelete = null) }
        }
    }

    // ------------------------------------------------------------ main routing

    private suspend fun process(text: String): String {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val waiting = clarifyState
        if (waiting != null) {
            val resolved = resolveClarify(waiting, text, now, zone)
            clarifyState = null
            if (resolved != null) return resolved
        }
        val items = goods.allItems()
        val cmd = LocalCommandParser.parse(text, now, zone, items)
        return when (cmd) {
            is ParsedCommand.SmallTalk -> cmd.reply
            is ParsedCommand.AddItem -> executeAdd(cmd.name, cmd.quantity, cmd.unit, cmd.priority ?: 0, now)
            is ParsedCommand.MarkBought -> executeBought(cmd.name, cmd.quantity, cmd.unit, now, zone)
            is ParsedCommand.RequestDelete -> requestDelete(cmd.name, items)
            is ParsedCommand.ListNeeded -> ReplyFormatter.listNeededReply(goods.allItems())
            is ParsedCommand.Remind -> saveReminder(cmd.text, cmd.triggerAt, cmd.repeatRule, now, zone)
            is ParsedCommand.QueryLastBought -> executeLastBought(cmd.name, now, zone)
            is ParsedCommand.QueryDepletion -> executeDepletion(cmd.name, now)
            is ParsedCommand.Clarify -> {
                if (cmd.waitingFor != null) {
                    clarifyState = ClarifyState(cmd.waitingFor, cmd.contextName, 0)
                }
                cmd.question
            }
            ParsedCommand.Unknown -> askServer(text, now, zone)
        }
    }

    private suspend fun resolveClarify(waiting: ClarifyState, text: String, now: Long, zone: ZoneId): String? {
        return when (waiting.kind) {
            ClarifyKind.QUANTITY_ADD -> {
                val name = waiting.contextName ?: return null
                val answer = LocalCommandParser.quantityAnswer(text) ?: return null
                executeAdd(name, answer.first, answer.second, waiting.priority, now)
            }
            ClarifyKind.QUANTITY_BUY -> {
                val name = waiting.contextName ?: return null
                val answer = LocalCommandParser.quantityAnswer(text) ?: return null
                executeBought(name, answer.first, answer.second, now, zone)
            }
            ClarifyKind.REMINDER_TIME -> {
                val result = ReminderTimeParser.parse(ArabicText.words(text), now, zone)
                val trigger = result.triggerAt ?: return null
                val textForReminder = waiting.contextName?.takeIf { it.isNotBlank() } ?: result.text
                saveReminder(textForReminder, trigger, result.repeatRule, now, zone)
            }
            ClarifyKind.ITEM_NAME -> {
                val cmd = LocalCommandParser.parse(text, now, zone, goods.allItems())
                when (cmd) {
                    is ParsedCommand.AddItem -> executeAdd(cmd.name, cmd.quantity, cmd.unit, cmd.priority ?: waiting.priority, now)
                    ParsedCommand.Unknown -> {
                        val name = LocalCommandParser.parsePlainName(text) ?: return null
                        executeAdd(name, null, null, waiting.priority, now)
                    }
                    else -> null
                }
            }
            ClarifyKind.BOUGHT_ITEM -> {
                val cmd = LocalCommandParser.parse(text, now, zone, goods.allItems())
                when (cmd) {
                    is ParsedCommand.MarkBought -> executeBought(cmd.name, cmd.quantity, cmd.unit, now, zone)
                    ParsedCommand.Unknown -> {
                        val name = LocalCommandParser.parsePlainName(text) ?: return null
                        executeBought(name, null, null, now, zone)
                    }
                    else -> null
                }
            }
            ClarifyKind.DELETE_NAME -> {
                val cmd = LocalCommandParser.parse(text, now, zone, goods.allItems())
                when (cmd) {
                    is ParsedCommand.RequestDelete -> requestDelete(cmd.name, goods.allItems())
                    ParsedCommand.Unknown -> {
                        val name = LocalCommandParser.parsePlainName(text) ?: return null
                        requestDelete(name, goods.allItems())
                    }
                    else -> null
                }
            }
            ClarifyKind.LAST_BOUGHT_NAME -> {
                val name = LocalCommandParser.parsePlainName(text) ?: return null
                executeLastBought(name, now, zone)
            }
            ClarifyKind.DEPLETION_NAME -> {
                val name = LocalCommandParser.parsePlainName(text) ?: return null
                executeDepletion(name, now)
            }
        }
    }

    // ------------------------------------------------------------ local commands

    private suspend fun executeAdd(name: String, quantity: Double?, unit: String?, priority: Int, now: Long): String {
        val clean = name.trim()
        if (clean.isEmpty()) {
            clarifyState = ClarifyState(ClarifyKind.ITEM_NAME, null, priority)
            return "واش نزيد؟ قولي اسم السلعة."
        }
        if (clean.length > 200) return "الاسم طويل بزاف."
        if (quantity != null && (!quantity.isFinite() || quantity <= 0.0)) {
            return "الكمية خاصها تكون أكثر من صفر."
        }
        val res = goods.addOrBringNeeded(clean, quantity, unit?.trim()?.take(40)?.ifEmpty { null }, priority, now)
        prefs.setLastItemId(res.item.id)
        val qtyPart = ReplyFormatter.qtyText(res.item.quantity, res.item.unit)
        val tail = (if (qtyPart.isNotEmpty()) "، $qtyPart" else "") + (if (res.item.priority > 0) "، مستعجلة" else "")
        return when {
            res.created || res.becameNeeded -> "سجّلت: ${res.item.name}$tail."
            res.changed -> "بدّلت: ${res.item.name}$tail."
            else -> "راه مسجّل: ${res.item.name}$tail."
        }
    }

    private suspend fun executeBought(name: String?, quantity: Double?, unit: String?, now: Long, zone: ZoneId): String {
        val items = goods.allItems()
        val item: ItemEntity? = if (name != null) {
            ArabicText.findItem(items, name)
        } else {
            val last = prefs.lastItemId().takeIf { it > 0 }?.let { id ->
                items.firstOrNull { it.id == id && it.status != ItemStatus.AVAILABLE }
            }
            last ?: ReplyFormatter.sortNeeded(items).firstOrNull()
                ?: items.firstOrNull { it.status == ItemStatus.ORDERED }
        }
        if (item == null) {
            if (name != null) {
                clarifyState = ClarifyState(ClarifyKind.BOUGHT_ITEM)
                return "ما لقيتش \"$name\" في القائمة. قولي اسم سلعة أخرى ولا \"زيد $name\"."
            }
            clarifyState = ClarifyState(ClarifyKind.BOUGHT_ITEM)
            return "آش جبت؟ ما لقيتش سلعة مسجلة ناقصة."
        }
        if (quantity != null && (!quantity.isFinite() || quantity <= 0.0)) {
            return "الكمية خاصها تكون أكثر من صفر."
        }
        if (item.status == ItemStatus.AVAILABLE && quantity == null) {
            prefs.setLastItemId(item.id)
            val whenTxt = item.lastBoughtAt?.let { ReplyFormatter.formatPast(it, now, zone) }
            return if (whenTxt != null) "${item.name} راه مسجّل متوفر من $whenTxt."
            else "${item.name} راه مسجّل متوفر."
        }
        val updated = goods.markBoughtByName(item.name, quantity, unit?.trim()?.take(40)?.ifEmpty { null }, now, byId = item.id)
            ?: return "ما قدرتش نسجّل. عاود جرّب."
        prefs.setLastItemId(updated.id)
        val q = if (quantity != null) ReplyFormatter.qtyText(quantity, unit ?: updated.unit) else ""
        return if (q.isNotEmpty()) "مريح! سجّلت: جبت ${updated.name} ($q)." else "مريح! سجّلت: جبت ${updated.name}."
    }

    private suspend fun requestDelete(name: String, items: List<ItemEntity>): String {
        val item = ArabicText.findItem(items, name)
        if (item == null) return "ما لقيتش \"${name.trim()}\" في القائمة."
        _state.update { it.copy(pendingDelete = PendingDelete(item.id, item.name)) }
        return "متأكد تحب تنحّي \"${item.name}\" من القائمة؟"
    }

    private suspend fun saveReminder(text: String, triggerAt: Long, repeatRule: String, now: Long, zone: ZoneId): String {
        if (triggerAt <= now) return "وقت التذكير راه فات. قولي وقت آخر."
        if (triggerAt > now + MAX_REMINDER_AHEAD_MILLIS) return "وقت التذكير بعيد بزاف."
        val clean = text.trim().ifEmpty { "تذكير" }.take(300)
        val itemId = ArabicText.findItemInText(goods.allItems(), clean)?.id
        val rule = if (repeatRule in ReminderRepeat.ALL) repeatRule else ReminderRepeat.NONE
        val reminder = goods.addReminder(clean, triggerAt, rule, itemId, now)
        scheduler.scheduleReminder(reminder)
        return ReplyFormatter.savedReminderConfirm(clean, triggerAt, rule, now, zone)
    }

    private suspend fun executeLastBought(name: String?, now: Long, zone: ZoneId): String {
        val items = goods.allItems()
        val item: ItemEntity? = if (name != null) {
            ArabicText.findItem(items, name)
        } else {
            val last = prefs.lastItemId().takeIf { it > 0 }?.let { id -> items.firstOrNull { it.id == id } }
            last ?: items.firstOrNull { it.lastBoughtAt != null }
        }
        if (item == null) {
            if (name == null) {
                clarifyState = ClarifyState(ClarifyKind.LAST_BOUGHT_NAME)
                return "وقتاش جبت شنو؟ قولي اسم السلعة."
            }
            return "ما عنديش \"${name.trim()}\" في السجل."
        }
        prefs.setLastItemId(item.id)
        val at = item.lastBoughtAt ?: return "ما عنديش في السجل وقتاش جبت ${item.name} آخر مرة."
        return "آخر مرة جبت ${item.name}: ${ReplyFormatter.formatPast(at, now, zone)}."
    }

    private suspend fun executeDepletion(name: String?, now: Long): String {
        val items = goods.allItems()
        val item: ItemEntity? = if (name != null) {
            ArabicText.findItem(items, name)
        } else {
            val last = prefs.lastItemId().takeIf { it > 0 }?.let { id -> items.firstOrNull { it.id == id } }
            last ?: ReplyFormatter.sortNeeded(items).firstOrNull()
        }
        if (item == null) {
            if (name == null) {
                clarifyState = ClarifyState(ClarifyKind.DEPLETION_NAME)
                return "على أي سلعة؟ قولي اسمها."
            }
            return "ما عنديش معلومات على \"${name.trim()}\"."
        }
        prefs.setLastItemId(item.id)
        val count = goods.shortageCountSince(item.id, now - WINDOW_30_DAYS)
        return if (count >= 2) {
            "${item.name} يخلاص بزاف: تكرر النقص $count مرات في آخر 30 يوم."
        } else {
            "${item.name} ما يخلاصش بزاف: نقص $count مرة برك في آخر 30 يوم."
        }
    }

    // --------------------------------------------------------- server fallback

    private suspend fun askServer(text: String, now: Long, zone: ZoneId): String {
        val items = goods.allItems()
        val normalized = ArabicText.normalize(text)
        val relevant = items.filter { ArabicText.mentionedIn(it, normalized) }.take(20)
        val payload = relevant.map { item ->
            ItemPayload(
                name = item.name,
                quantity = item.quantity,
                unit = item.unit,
                supplier = item.supplier,
                priority = if (item.priority > 0) "urgent" else "normal",
                status = item.status,
                usualQuantity = item.usualQuantity,
                usualUnit = item.usualUnit,
                aliases = ArabicText.aliasList(item.aliases),
                lastBoughtAt = item.lastBoughtAt,
                lastNeededAt = item.lastNeededAt,
                shortageCount = goods.shortageCountSince(item.id, now - WINDOW_30_DAYS)
            )
        }
        val history = _state.value.messages
        val nowIso = OffsetDateTime.now(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val response = try {
            chat.requestAi(
                history = history,
                persona = "worker",
                memoryConsent = prefs.memoryConsent(),
                relevantItems = payload,
                nowIso = nowIso,
                timezone = zone.id
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (response == null) {
            goods.addPendingNote(text, now)
            return "ما قدرتش نوصل للسيرفر. سجّلت جملتك في \"للمراجعة\"."
        }
        val reply = response.reply?.trim().orEmpty().take(600)
        val actions = response.actions.orEmpty().take(6)
        if (actions.isEmpty()) {
            if (reply.isEmpty()) {
                goods.addPendingNote(text, now)
                return "ما فهمتش. سجّلتها في \"للمراجعة\"."
            }
            return reply
        }
        val lines = mutableListOf<String>()
        for (action in actions) {
            val outcome = executeApiAction(action, now, zone)
            if (outcome.line.isNotBlank()) lines += outcome.line
        }
        if (lines.isEmpty()) {
            if (reply.isNotEmpty()) return reply
            goods.addPendingNote(text, now)
            return "ما فهمتش. سجّلتها في \"للمراجعة\"."
        }
        return lines.joinToString(" ").take(600)
    }

    private data class ActionOutcome(val ok: Boolean, val line: String)

    private suspend fun executeApiAction(a: ApiAction, now: Long, zone: ZoneId): ActionOutcome {
        return when (a.type?.trim()?.lowercase(Locale.ROOT)) {
            "add" -> {
                val name = a.name?.trim().orEmpty()
                if (name.isEmpty() || name.length > 200) return ActionOutcome(false, "ما قدرتش نزيد: الاسم ناقص.")
                if (a.quantity != null && (!a.quantity.isFinite() || a.quantity <= 0.0)) {
                    return ActionOutcome(false, "ما قدرتش نزيد $name: الكمية ماشي صحيحة.")
                }
                val unit = a.unit?.trim()?.take(40)?.ifEmpty { null }
                val priority = if (isUrgent(a.priority)) 1 else 0
                val line = executeAdd(name, a.quantity, unit, priority, now)
                val saved = ArabicText.findItem(goods.allItems(), name)
                val supplier = a.supplier?.trim()?.take(120)?.ifEmpty { null }
                val extraAliases = a.aliases.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
                if (saved != null && (supplier != null || extraAliases.isNotEmpty())) {
                    val mergedAliases = (ArabicText.aliasList(saved.aliases) + extraAliases).distinct().joinToString("\n")
                    runCatching {
                        goods.updateFromEdit(
                            itemId = saved.id, newName = saved.name, aliases = mergedAliases,
                            quantity = saved.quantity, unit = saved.unit,
                            usualQuantity = saved.usualQuantity, usualUnit = saved.usualUnit,
                            supplier = supplier ?: saved.supplier, priority = saved.priority,
                            status = saved.status, now = now
                        )
                    }
                }
                ActionOutcome(true, line)
            }
            "update" -> {
                val name = a.name?.trim().orEmpty()
                if (name.isEmpty()) return ActionOutcome(false, "ما قدرتش نبدّل: الاسم ناقص.")
                val item = ArabicText.findItem(goods.allItems(), name)
                    ?: return ActionOutcome(false, "ما لقيتش \"$name\" في القائمة.")
                val qty = if (a.quantity != null) a.quantity else item.quantity
                if (qty != null && (!qty.isFinite() || qty < 0.0)) return ActionOutcome(false, "الكمية ماشي صحيحة.")
                val usualQ = if (a.usualQuantity != null) a.usualQuantity else item.usualQuantity
                if (usualQ != null && (!usualQ.isFinite() || usualQ < 0.0)) return ActionOutcome(false, "الكمية المعتادة ماشي صحيحة.")
                val status = a.status?.trim()?.takeIf { it in ItemStatus.ALL } ?: item.status
                val priority = when {
                    a.priority == null -> item.priority
                    isUrgent(a.priority) -> 1
                    a.priority.trim().lowercase(Locale.ROOT) in NORMAL_PRIORITY_WORDS -> 0
                    else -> item.priority
                }
                val mergedAliases = (
                    ArabicText.aliasList(item.aliases) + a.aliases.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
                    ).distinct().joinToString("\n")
                val supplier = if (a.supplier != null) a.supplier.trim().take(120).ifEmpty { null } else item.supplier
                val updated = try {
                    goods.updateFromEdit(
                        itemId = item.id, newName = item.name, aliases = mergedAliases,
                        quantity = qty, unit = a.unit?.trim()?.take(40) ?: item.unit,
                        usualQuantity = usualQ, usualUnit = a.usualUnit?.trim()?.take(40) ?: item.usualUnit,
                        supplier = supplier, priority = priority, status = status, now = now
                    )
                } catch (e: Exception) {
                    return ActionOutcome(false, "ما قدرتش نبدّل ${item.name}.")
                }
                prefs.setLastItemId(updated.id)
                ActionOutcome(true, "بدّلت: ${updated.name}.")
            }
            "mark_bought" -> {
                val name = a.name?.trim().orEmpty()
                if (name.isEmpty()) return ActionOutcome(false, "ما قدرتش نسجّل الشراء: الاسم ناقص.")
                val item = ArabicText.findItem(goods.allItems(), name)
                    ?: return ActionOutcome(false, "ما لقيتش \"$name\" في القائمة.")
                if (a.quantity != null && (!a.quantity.isFinite() || a.quantity <= 0.0)) {
                    return ActionOutcome(false, "الكمية ماشي صحيحة.")
                }
                val line = executeBought(item.name, a.quantity, a.unit?.trim()?.take(40)?.ifEmpty { null }, now, zone)
                ActionOutcome(true, line)
            }
            "delete" -> {
                val name = a.name?.trim().orEmpty()
                if (name.isEmpty()) return ActionOutcome(false, "ما قدرتش نحي: الاسم ناقص.")
                val item = ArabicText.findItem(goods.allItems(), name)
                    ?: return ActionOutcome(false, "ما لقيتش \"$name\" في القائمة.")
                _state.update { it.copy(pendingDelete = PendingDelete(item.id, item.name)) }
                ActionOutcome(true, "متأكد تحب تنحّي \"${item.name}\" من القائمة؟")
            }
            "list" -> ActionOutcome(true, ReplyFormatter.listNeededReply(goods.allItems()))
            "remind" -> {
                val triggerAt = a.triggerAt
                if (triggerAt == null || triggerAt <= now) {
                    return ActionOutcome(false, "التذكير ما عندوش وقت صالح.")
                }
                val text = a.text?.trim().orEmpty().ifEmpty { "تذكير" }
                val rule = a.repeat?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in ReminderRepeat.ALL } ?: ReminderRepeat.NONE
                ActionOutcome(true, saveReminder(text, triggerAt, rule, now, zone))
            }
            else -> ActionOutcome(false, "ما فهمتش العملية المطلوبة.")
        }
    }

    private fun isUrgent(priority: String?): Boolean =
        priority?.trim()?.lowercase(Locale.ROOT) in URGENT_PRIORITY_WORDS

    // -------------------------------------------------- delete confirmation

    fun confirmDelete() {
        val pending = _state.value.pendingDelete ?: return
        viewModelScope.launch {
            _state.update { it.copy(pendingDelete = null, thinking = true) }
            var toSpeak: String? = null
            try {
                val item = goods.itemById(pending.itemId)
                val reply = if (item == null) {
                    "السلعة راه ما كانتش في القائمة."
                } else {
                    goods.deleteItem(item.id)
                    if (prefs.lastItemId() == item.id) prefs.setLastItemId(0)
                    ReplyFormatter.deleteConfirm(item)
                }
                addMessage("assistant", reply)
                if (prefs.voiceEnabled()) toSpeak = reply
            } finally {
                _state.update { it.copy(thinking = false) }
            }
            toSpeak?.let { _speech.tryEmit(it) }
        }
    }

    fun cancelDelete() {
        if (_state.value.pendingDelete == null) return
        _state.update { it.copy(pendingDelete = null) }
        viewModelScope.launch {
            runCatching { addMessage("assistant", "ما نحّيتش حتى حاجة.") }
        }
    }

    // ------------------------------------------------------- list screen actions

    fun markBought(itemId: Long) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val updated = goods.markBoughtById(itemId, now) ?: return@launch
            prefs.setLastItemId(updated.id)
            val reply = "مريح! سجّلت: جبت ${updated.name}."
            runCatching { addMessage("assistant", reply) }
            if (prefs.voiceEnabled()) _speech.tryEmit(reply)
        }
    }

    fun markOrdered(itemId: Long) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = goods.markOrderedById(itemId, now) ?: return@launch
            prefs.setLastItemId(updated.id)
            runCatching { addMessage("assistant", ReplyFormatter.orderedConfirm(updated)) }
        }
    }

    fun bringNeeded(itemId: Long, urgent: Boolean = false) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val res = goods.bringNeededById(itemId, now, urgent) ?: return@launch
            prefs.setLastItemId(res.item.id)
            if (res.changed) {
                val qty = ReplyFormatter.qtyText(res.item.quantity, res.item.unit)
                val line = "رجعتها للناقص: ${res.item.name}" + (if (qty.isNotEmpty()) "، $qty" else "") +
                    (if (res.item.priority > 0) "، مستعجلة" else "") + "."
                runCatching { addMessage("assistant", line) }
            }
        }
    }

    fun requestDeleteItem(itemId: Long) {
        val item = _state.value.items.firstOrNull { it.id == itemId } ?: return
        _state.update { it.copy(pendingDelete = PendingDelete(item.id, item.name)) }
    }

    fun saveEdit(
        itemId: Long,
        name: String,
        aliases: String,
        quantity: Double?,
        unit: String,
        usualQuantity: Double?,
        usualUnit: String,
        supplier: String?,
        priority: Int,
        status: String
    ) {
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val updated = goods.updateFromEdit(
                    itemId = itemId, newName = name, aliases = aliases,
                    quantity = quantity, unit = unit, usualQuantity = usualQuantity, usualUnit = usualUnit,
                    supplier = supplier, priority = priority, status = status, now = now
                )
                runCatching { addMessage("assistant", "بدّلت: ${updated.name}.") }
            } catch (e: IllegalArgumentException) {
                notice(e.message ?: "ما قدرتش نبدّل.")
            } catch (_: Exception) {
                notice("ما قدرتش نبدّل.")
            }
        }
    }

    fun deleteNote(noteId: Long) {
        viewModelScope.launch { runCatching { goods.deletePendingNote(noteId) } }
    }

    fun shareText(): String = ReplyFormatter.shareText(_state.value.items)

    // --------------------------------------------------------------- photo basket

    fun onBasketPhoto(path: String?) {
        _state.update { it.copy(basketPhotoPath = path) }
    }

    fun updateBasketNote(note: String) {
        _state.update { it.copy(basketNote = note.trim()) }
    }

    fun addBasketDraft(draft: BasketDraft) {
        _state.update { it.copy(basketDrafts = it.basketDrafts + draft) }
    }

    fun updateBasketDraft(originalName: String, draft: BasketDraft) {
        _state.update {
            it.copy(basketDrafts = it.basketDrafts.map { existing -> if (existing.name == originalName) draft else existing })
        }
    }

    fun removeBasketDraft(name: String) {
        _state.update { it.copy(basketDrafts = it.basketDrafts.filter { d -> d.name != name }) }
    }

    fun updateBasketReminderText(text: String) {
        _state.update { it.copy(basketReminderText = text) }
    }

    fun clearBasket() {
        basketGeneration++
        _state.update {
            it.copy(
                basketPhotoPath = null,
                basketDrafts = emptyList(),
                basketReply = null,
                basketReminderText = null,
                basketNote = ""
            )
        }
    }

    fun dismissBasketError() {
        _state.update { it.copy(basketError = null) }
    }

    /** Sends the staged photo to the server for recognition; only "add" actions become drafts. */
    fun recognizeBasketPhoto() {
        val path = _state.value.basketPhotoPath ?: return
        val generation = basketGeneration
        viewModelScope.launch {
            val request = buildVisionRequest(path)
            if (request == null) {
                _state.update { it.copy(basketError = "ما قدرتش نقرا الصورة.") }
                return@launch
            }
            _state.update { it.copy(basketBusy = true, basketError = null) }
            val response = try {
                container.visionRepository.recognizePhoto(request)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(basketBusy = false, basketError = "ما قدرتش نوصل للسيرفر.") }
                return@launch
            }
            if (generation != basketGeneration) return@launch
            val drafts = BasketMapper.fromActions(response.actions.orEmpty())
            val reminderText = response.reminderText?.trim()?.takeIf { it.isNotEmpty() }
                ?: BasketMapper.reminderMessage(drafts)
            _state.update {
                it.copy(
                    basketDrafts = drafts,
                    basketBusy = false,
                    basketReply = response.reply,
                    basketReminderText = reminderText,
                    basketError = null
                )
            }
        }
    }

    /** Adds every staged draft to the missing list (existing items are updated, not duplicated). */
    fun commitBasket() {
        val drafts = _state.value.basketDrafts
        if (drafts.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            for (draft in drafts) {
                goods.addOrBringNeeded(draft.name, draft.quantity, draft.unit, draft.priority, now)
            }
            _state.update { it.copy(basketDrafts = emptyList()) }
            notice("زيدت ${drafts.size} للناقص.")
        }
    }

    /** Saves the basket reminder: the message from the model (or built from the drafts) with a chosen time. */
    fun saveBasketReminder(triggerAt: Long, repeatRule: String = ReminderRepeat.NONE) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (triggerAt <= now || triggerAt > now + MAX_REMINDER_AHEAD_MILLIS) {
                notice("وقت التذكير ماشي صحيح.")
                return@launch
            }
            val text = _state.value.basketReminderText?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: BasketMapper.reminderMessage(_state.value.basketDrafts)
                ?: "تذكير"
            val reminder = goods.addReminder(text, triggerAt, repeatRule, null, now)
            scheduler.scheduleReminder(reminder)
            notice("سجّلت التذكير.")
        }
    }

    private suspend fun buildVisionRequest(path: String): VisionRequest? {
        val imageBase64 = withContext(Dispatchers.Default) {
            val bytes = runCatching { java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)) }.getOrNull()
                ?: return@withContext null
            val bitmap = BasketImages.prepareBytes(bytes) ?: return@withContext null
            BasketImages.toBase64(BasketImages.compress(bitmap))
        } ?: return null
        val zone = ZoneId.systemDefault()
        val nowIso = OffsetDateTime.now(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        // The server rejects more than 50 items.
        val items = goods.allItems()
            .sortedByDescending { it.lastNeededAt ?: 0L }
            .take(50)
            .map { it.toItemPayload() }
        return VisionRequest(
            imageBase64 = imageBase64,
            mime = "image/jpeg",
            note = _state.value.basketNote,
            items = items,
            now = nowIso,
            timezone = zone.id
        )
    }

    private suspend fun ItemEntity.toItemPayload(): ItemPayload {
        val now = System.currentTimeMillis()
        return ItemPayload(
            name = name,
            quantity = quantity,
            unit = unit,
            supplier = supplier,
            priority = if (priority > 0) "urgent" else "normal",
            status = status,
            usualQuantity = usualQuantity,
            usualUnit = usualUnit,
            aliases = ArabicText.aliasList(aliases),
            lastBoughtAt = lastBoughtAt,
            lastNeededAt = lastNeededAt,
            shortageCount = goods.shortageCountSince(id, now - WINDOW_30_DAYS)
        )
    }

    // ------------------------------------------------------- memory (personal)

    fun addFact(text: String) {
        viewModelScope.launch {
            try {
                chat.addMemory(text)
            } catch (e: IllegalArgumentException) {
                notice(e.message ?: "الجملة ماشي صالحة.")
            } catch (_: Exception) {
                notice("ما قدرتش نزيد.")
            }
        }
    }

    fun deleteFact(id: Long) {
        viewModelScope.launch { runCatching { chat.deleteMemory(id) } }
    }

    fun clearFacts() {
        viewModelScope.launch { runCatching { chat.clearMemory() } }
    }

    // ------------------------------------------------------------ backup/restore

    suspend fun buildBackup(): String = goods.exportBackup(System.currentTimeMillis())

    fun decodeBackup(json: String): Result<GoodsBackup> = runCatching { BackupCodec.decode(json) }

    suspend fun restoreBackup(json: String): Result<RestoreReport> = try {
        val report = goods.restoreBackup(json)
        prefs.setLastItemId(0)
        clarifyState = null
        _state.update { it.copy(pendingDelete = null) }
        scheduler.rescheduleAll()
        Result.success(report)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(IllegalArgumentException("ما قدرتش نرجّع النسخة الاحتياطية.", e))
    }

    companion object {
        private const val WINDOW_30_DAYS = 30L * 24L * 60L * 60L * 1000L
        private const val MAX_REMINDER_AHEAD_MILLIS = 730L * 24L * 60L * 60L * 1000L
        private val URGENT_PRIORITY_WORDS = setOf("urgent", "urgente", "high", "مستعجل", "مستعجلة", "مستعجله", "عاجل", "عاجلة", "عاجله")
        private val NORMAL_PRIORITY_WORDS = setOf("normal", "normale", "low", "عادي", "عادية", "عاديه")
    }
}

/** Parses a quantity typed in the edit dialog ("5", "٢٫٥", "خمسة"). Empty -> null; invalid -> NaN sentinel. */
fun parseQuantityInput(raw: String): Double? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    return Numbers.parse(ArabicText.normalize(clean))
}
