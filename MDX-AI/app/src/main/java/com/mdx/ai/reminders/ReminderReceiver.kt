package com.mdx.ai.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mdx.ai.MdxApp
import com.mdx.ai.data.ReminderRepeat
import com.mdx.ai.domain.ReminderPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Handles alarm fires and notification buttons completely offline:
 * summary, single reminder, "جبتها" and "ذكرني بعد ساعة".
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? MdxApp ?: return
        val container = app.container
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_SUMMARY -> handleSummary(context, container, intent)
                    ACTION_REMINDER -> handleReminder(context, container, intent)
                    ACTION_BOUGHT -> handleBought(context, container, intent)
                    ACTION_SNOOZE -> handleSnooze(context, container, intent)
                }
            } catch (_: Exception) {
                // Alarm receivers must never crash the app.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleSummary(context: Context, container: com.mdx.ai.AppContainer, intent: Intent) {
        val slot = intent.getIntExtra(EXTRA_SLOT, -1)
        if (slot !in 0 until com.mdx.ai.data.PersonaPreferences.DEFAULT_SUMMARY_TIMES.size) return
        val snoozed = intent.getBooleanExtra(EXTRA_SNOOZED, false)
        if (!container.prefs.summaryEnabled(slot)) return
        val items = container.goodsRepository.allItems()
        Notifications.postSummary(context, items, slot, snoozed)
        if (!snoozed) {
            val minutes = ReminderPlanner.parseMinutesOfDay(
                container.prefs.summaryTime(slot),
                ReminderPlanner.parseMinutesOfDay(com.mdx.ai.data.PersonaPreferences.DEFAULT_SUMMARY_TIMES[slot], 0)
            )
            val next = ReminderPlanner.nextDailyOccurrence(minutes / 60, minutes % 60, System.currentTimeMillis(), ZoneId.systemDefault())
            container.reminderScheduler.scheduleSummaryDaily(slot, next)
        }
    }

    private suspend fun handleReminder(context: Context, container: com.mdx.ai.AppContainer, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        if (id <= 0L) return
        val reminder = container.goodsRepository.reminderById(id) ?: return
        if (!reminder.enabled) return
        val itemName = reminder.itemId?.let { container.goodsRepository.itemById(it)?.name }
        Notifications.postReminder(context, reminder, itemName)
        if (intent.getBooleanExtra(EXTRA_SNOOZED, false)) return
        val now = System.currentTimeMillis()
        val next = ReminderPlanner.nextAfterFire(reminder.triggerAt, reminder.repeatRule, now, ZoneId.systemDefault())
        if (next == null) {
            container.goodsRepository.updateReminder(reminder.copy(enabled = false))
        } else {
            val updated = reminder.copy(triggerAt = next)
            container.goodsRepository.updateReminder(updated)
            container.reminderScheduler.scheduleReminder(updated)
        }
    }

    private suspend fun handleBought(context: Context, container: com.mdx.ai.AppContainer, intent: Intent) {
        val itemId = intent.getLongExtra(EXTRA_ITEM_ID, 0L)
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val now = System.currentTimeMillis()
        if (itemId > 0L) container.goodsRepository.markBoughtById(itemId, now)

        if (reminderId > 0L) {
            container.goodsRepository.reminderById(reminderId)?.let { reminder ->
                if (reminder.repeatRule == ReminderRepeat.NONE) {
                    if (reminder.enabled) container.goodsRepository.updateReminder(reminder.copy(enabled = false))
                    container.reminderScheduler.cancelReminder(reminder.id)
                } else if (reminder.enabled && reminder.triggerAt <= now) {
                    val next = ReminderPlanner.nextAfterFire(reminder.triggerAt, reminder.repeatRule, now, ZoneId.systemDefault())
                    if (next != null) {
                        val updated = reminder.copy(triggerAt = next)
                        container.goodsRepository.updateReminder(updated)
                        container.reminderScheduler.scheduleReminder(updated)
                    }
                }
            }
        }

        if (reminderId > 0L) container.reminderScheduler.cancelReminderSnooze(reminderId)

        // Summary notification: refresh it with whatever is still missing.
        val summarySlotDaily = if (notificationId in 1000..1002) notificationId - 1000 else -1
        val summarySlotSnooze = if (notificationId in 1100..1102) notificationId - 1100 else -1
        if (summarySlotDaily >= 0) {
            Notifications.postSummary(context, container.goodsRepository.allItems(), summarySlotDaily, snoozed = false)
        } else if (summarySlotSnooze >= 0) {
            Notifications.postSummary(context, container.goodsRepository.allItems(), summarySlotSnooze, snoozed = true)
        } else {
            Notifications.dismiss(context, notificationId)
        }
    }

    private suspend fun handleSnooze(context: Context, container: com.mdx.ai.AppContainer, intent: Intent) {
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        val slot = intent.getIntExtra(EXTRA_SLOT, -1)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val now = System.currentTimeMillis()
        val snoozeAt = ReminderPlanner.snooze(now)
        if (reminderId >= 0L) {
            container.goodsRepository.reminderById(reminderId)?.let { reminder ->
                if (reminder.repeatRule == ReminderRepeat.NONE) {
                    val updated = reminder.copy(triggerAt = snoozeAt, enabled = true)
                    container.goodsRepository.updateReminder(updated)
                    container.reminderScheduler.scheduleReminder(updated)
                } else {
                    container.reminderScheduler.scheduleReminderSnooze(reminder.id, snoozeAt)
                }
            }
        } else if (slot in 0 until com.mdx.ai.data.PersonaPreferences.DEFAULT_SUMMARY_TIMES.size) {
            container.reminderScheduler.scheduleSummarySnooze(slot, snoozeAt)
        }
        Notifications.dismiss(context, notificationId)
    }

    companion object {
        const val ACTION_SUMMARY = "com.mdx.ai.action.SUMMARY"
        const val ACTION_REMINDER = "com.mdx.ai.action.REMINDER"
        const val ACTION_BOUGHT = "com.mdx.ai.action.BOUGHT"
        const val ACTION_SNOOZE = "com.mdx.ai.action.SNOOZE"

        const val EXTRA_SLOT = "slot"
        const val EXTRA_REMINDER_ID = "reminder_id"
        const val EXTRA_ITEM_ID = "item_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_SNOOZED = "snoozed"
    }
}
