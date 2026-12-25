package com.mdx.ai.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.mdx.ai.data.GoodsRepository
import com.mdx.ai.data.PersonaPreferences
import com.mdx.ai.data.ReminderEntity
import com.mdx.ai.data.ReminderRepeat
import com.mdx.ai.domain.ReminderPlanner
import java.time.ZoneId

/** Schedules offline alarms for the three daily summaries and for user reminders. */
class ReminderScheduler(
    context: Context,
    private val prefs: PersonaPreferences,
    private val goods: GoodsRepository
) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun exactAlarmsAllowed(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alarmManager.canScheduleExactAlarms() else true

    private fun pendingIntent(requestCode: Int, intent: Intent): PendingIntent =
        PendingIntent.getBroadcast(
            appContext, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun alarmIntent(action: String, slot: Int = -1, reminderId: Long = -1L, snoozed: Boolean = false): Intent =
        Intent(appContext, ReminderReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderReceiver.EXTRA_SLOT, slot)
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderReceiver.EXTRA_SNOOZED, snoozed)
        }

    /** Exact when the system permits it, otherwise an inexact wake-up that still fires offline. */
    private fun setAlarmCompat(triggerAtMillis: Long, operation: PendingIntent) {
        try {
            if (exactAlarmsAllowed()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
        }
    }

    // ------------------------------------------------------------ daily summaries

    fun scheduleAllSummaries(nowMillis: Long = System.currentTimeMillis()) {
        val zone = ZoneId.systemDefault()
        for (slot in 0 until PersonaPreferences.DEFAULT_SUMMARY_TIMES.size) {
            if (!prefs.summaryEnabled(slot)) {
                cancelSummary(slot)
                continue
            }
            val minutes = ReminderPlanner.parseMinutesOfDay(
                prefs.summaryTime(slot),
                ReminderPlanner.parseMinutesOfDay(PersonaPreferences.DEFAULT_SUMMARY_TIMES[slot], 0)
            )
            val next = ReminderPlanner.nextDailyOccurrence(minutes / 60, minutes % 60, nowMillis, zone)
            scheduleSummaryDaily(slot, next)
        }
    }

    fun scheduleSummaryDaily(slot: Int, triggerAtMillis: Long) {
        val pi = pendingIntent(
            REQ_SUMMARY + slot,
            alarmIntent(ReminderReceiver.ACTION_SUMMARY, slot = slot, snoozed = false)
        )
        setAlarmCompat(triggerAtMillis, pi)
    }

    fun scheduleSummarySnooze(slot: Int, triggerAtMillis: Long) {
        val pi = pendingIntent(
            REQ_SUMMARY_SNOOZE + slot,
            alarmIntent(ReminderReceiver.ACTION_SUMMARY, slot = slot, snoozed = true)
        )
        setAlarmCompat(triggerAtMillis, pi)
    }

    fun cancelSummary(slot: Int) {
        val pi = pendingIntent(
            REQ_SUMMARY + slot,
            alarmIntent(ReminderReceiver.ACTION_SUMMARY, slot = slot, snoozed = false)
        )
        alarmManager.cancel(pi)
        pi.cancel()
    }

    fun cancelSummarySnooze(slot: Int) {
        val pi = pendingIntent(
            REQ_SUMMARY_SNOOZE + slot,
            alarmIntent(ReminderReceiver.ACTION_SUMMARY, slot = slot, snoozed = true)
        )
        alarmManager.cancel(pi)
        pi.cancel()
    }

    // ------------------------------------------------------------------ reminders

    fun scheduleReminder(reminder: ReminderEntity) {
        if (!reminder.enabled) { cancelReminder(reminder.id); return }
        val pi = pendingIntent(
            REQ_REMINDER + (reminder.id % 100_000L).toInt(),
            alarmIntent(ReminderReceiver.ACTION_REMINDER, reminderId = reminder.id, snoozed = false)
        )
        setAlarmCompat(reminder.triggerAt, pi)
    }

    fun scheduleReminderSnooze(reminderId: Long, triggerAtMillis: Long) {
        val pi = pendingIntent(
            REQ_REMINDER_SNOOZE + (reminderId % 100_000L).toInt(),
            alarmIntent(ReminderReceiver.ACTION_REMINDER, reminderId = reminderId, snoozed = true)
        )
        setAlarmCompat(triggerAtMillis, pi)
    }

    fun cancelReminder(reminderId: Long) {
        val pi = pendingIntent(
            REQ_REMINDER + (reminderId % 100_000L).toInt(),
            alarmIntent(ReminderReceiver.ACTION_REMINDER, reminderId = reminderId, snoozed = false)
        )
        alarmManager.cancel(pi)
        pi.cancel()
        cancelReminderSnooze(reminderId)
    }

    fun cancelReminderSnooze(reminderId: Long) {
        val pi = pendingIntent(
            REQ_REMINDER_SNOOZE + (reminderId % 100_000L).toInt(),
            alarmIntent(ReminderReceiver.ACTION_REMINDER, reminderId = reminderId, snoozed = true)
        )
        alarmManager.cancel(pi)
        pi.cancel()
    }

    /** Called on boot / clock change / app update: summaries re-armed, reminders advanced or dropped if missed. */
    suspend fun rescheduleAll() {
        scheduleAllSummaries()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        for (reminder in goods.allReminders()) {
            if (!reminder.enabled) {
                cancelReminder(reminder.id)
                continue
            }
            val next = ReminderPlanner.rescheduleOnBoot(reminder.triggerAt, reminder.repeatRule, now, zone)
            if (next == null) {
                goods.updateReminder(reminder.copy(enabled = false))
                cancelReminder(reminder.id)
            } else {
                if (next != reminder.triggerAt) goods.updateReminder(reminder.copy(triggerAt = next))
                scheduleReminder(reminder.copy(triggerAt = next))
            }
        }
    }

    /** Opens the system screen that lets the user allow exact alarms on Android 12+. */
    fun exactAlarmSettingsIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:${appContext.packageName}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else null

    companion object {
        private const val REQ_SUMMARY = 100
        private const val REQ_SUMMARY_SNOOZE = 150
        private const val REQ_REMINDER = 200
        private const val REQ_REMINDER_SNOOZE = 250
        const val REPEAT_DAILY = ReminderRepeat.DAILY
    }
}
