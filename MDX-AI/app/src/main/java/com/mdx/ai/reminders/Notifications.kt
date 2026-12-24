package com.mdx.ai.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mdx.ai.MainActivity
import com.mdx.ai.R
import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ReminderEntity
import com.mdx.ai.domain.ReplyFormatter

/** Local notifications only: no internet, no server, survive reboot through alarms. */
object Notifications {
    const val CHANNEL_REMINDERS = "mdx_reminders"
    const val CHANNEL_SUMMARY = "mdx_summary"
    const val EXTRA_OPEN_TAB = "open_tab"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val summary = NotificationChannel(
            CHANNEL_SUMMARY, "ملخص النواقص", NotificationManager.IMPORTANCE_HIGH
        ).apply { description = "ملخص السلع الناقصة في 2:30، 12:00 و18:00" }
        val reminders = NotificationChannel(
            CHANNEL_REMINDERS, "التذكيرات", NotificationManager.IMPORTANCE_HIGH
        ).apply { description = "تذكيرات الشراء والطلبات" }
        manager.createNotificationChannel(summary)
        manager.createNotificationChannel(reminders)
    }

    fun summaryNotificationId(slot: Int, snoozed: Boolean): Int = if (snoozed) 1100 + slot else 1000 + slot
    fun reminderNotificationId(reminderId: Long): Int = 2000 + (reminderId % 100_000L).toInt()

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 900,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_TAB, "missing")
            },
            FLAGS
        )

    private fun broadcast(context: Context, requestCode: Int, action: String, configure: Intent.() -> Unit): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            this.action = action
            configure()
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, FLAGS)
    }

    fun dismiss(context: Context, notificationId: Int) {
        if (notificationId >= 0) cancel(context, notificationId)
    }

    private fun cancel(context: Context, notificationId: Int) {
        try {
            NotificationManagerCompat.from(context).cancel(notificationId)
        } catch (_: SecurityException) {
        }
    }

    private fun notify(context: Context, notificationId: Int, builder: NotificationCompat.Builder) {
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return
        try {
            compat.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Notifications permission revoked between check and notify.
        }
    }

    /** Posts the missing-items summary. Does nothing when there is nothing missing. */
    fun postSummary(context: Context, items: List<ItemEntity>, slot: Int, snoozed: Boolean) {
        val needed = ReplyFormatter.sortNeeded(items)
        if (needed.isEmpty()) {
            dismiss(context, summaryNotificationId(slot, snoozed))
            dismiss(context, summaryNotificationId(slot, !snoozed))
            return
        }
        val notificationId = summaryNotificationId(slot, snoozed)
        val urgent = needed.count { it.priority > 0 }
        val title = if (urgent > 0) "الناقص: ${needed.size} (منهم $urgent مستعجل)" else "الناقص: ${needed.size} سلعة"
        val lines = ReplyFormatter.summaryLines(needed)
        val big = lines.joinToString("\n")

        val builder = NotificationCompat.Builder(context, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFB00020.toInt())
            .setContentTitle(title)
            .setContentText(lines.firstOrNull() ?: "")
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))

        // "جبتها" for up to the first 3 items (urgent first).
        needed.take(3).forEachIndexed { index, item ->
            val pi = broadcast(context, 3100 + slot * 10 + index, ReminderReceiver.ACTION_BOUGHT) {
                putExtra(ReminderReceiver.EXTRA_ITEM_ID, item.id)
                putExtra(ReminderReceiver.EXTRA_REMINDER_ID, -1L)
                putExtra(ReminderReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            val label = "جبتها: " + item.name.take(18)
            builder.addAction(0, label, pi)
        }
        val snoozePi = broadcast(context, 3200 + slot, ReminderReceiver.ACTION_SNOOZE) {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, -1L)
            putExtra(ReminderReceiver.EXTRA_SLOT, slot)
            putExtra(ReminderReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        builder.addAction(0, "ذكرني بعد ساعة", snoozePi)
        notify(context, notificationId, builder)
    }

    /** Posts a single user reminder with "جبتها" and "ذكرني بعد ساعة" buttons. */
    fun postReminder(context: Context, reminder: ReminderEntity, itemName: String?) {
        val notificationId = reminderNotificationId(reminder.id)
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFB00020.toInt())
            .setContentTitle("تذكير: ${reminder.text}")
            .setContentText(if (itemName != null) "السلعة: $itemName" else "MDX فكّرك.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.text + if (itemName != null) "\nالسلعة: $itemName" else ""))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))

        val boughtPi = broadcast(context, 3300 + (reminder.id % 1000L).toInt(), ReminderReceiver.ACTION_BOUGHT) {
            putExtra(ReminderReceiver.EXTRA_ITEM_ID, reminder.itemId ?: 0L)
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(ReminderReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val snoozePi = broadcast(context, 3400 + (reminder.id % 1000L).toInt(), ReminderReceiver.ACTION_SNOOZE) {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(ReminderReceiver.EXTRA_SLOT, -1)
            putExtra(ReminderReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        builder.addAction(0, "جبتها", boughtPi)
        builder.addAction(0, "ذكرني بعد ساعة", snoozePi)
        notify(context, notificationId, builder)
    }
}
