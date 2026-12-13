package com.scooter1084.texts.helpers

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.receivers.ReminderReceiver

data class Reminder(val id: Int, val threadId: Long, val who: String, val body: String, val at: Long, val fromNotification: Boolean = false)

/** "Remind me about this text later": a notification at a time the user picked. Kept on the phone only. */
class Reminders(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** [fromNotification]: set with "Remind in 1 hr" on a notification; opening the chat before then cancels it. */
    fun add(threadId: Long, who: String, body: String, at: Long, fromNotification: Boolean = false): Reminder {
        val id = prefs.getInt(KEY_NEXT_ID, FIRST_ID)
        val reminder = Reminder(id, threadId, who, body.take(MAX_BODY), at, fromNotification)
        val json = JSONObject()
            .put("threadId", threadId)
            .put("who", who)
            .put("body", reminder.body)
            .put("at", at)
            .put("fromNotification", fromNotification)
        prefs.edit().putString(KEY_REMINDER + id, json.toString()).putInt(KEY_NEXT_ID, id + 1).apply()
        schedule(reminder)
        return reminder
    }

    fun get(id: Int): Reminder? = try {
        prefs.getString(KEY_REMINDER + id, null)?.let { JSONObject(it) }?.let {
            Reminder(id, it.getLong("threadId"), it.optString("who"), it.optString("body"), it.getLong("at"), it.optBoolean("fromNotification"))
        }
    } catch (_: Exception) {
        null
    }

    fun all(): List<Reminder> = prefs.all.keys
        .filter { it.startsWith(KEY_REMINDER) }
        .mapNotNull { get(it.removePrefix(KEY_REMINDER).toIntOrNull() ?: return@mapNotNull null) }

    fun remove(id: Int) = prefs.edit().remove(KEY_REMINDER + id).apply()

    /**
     * The chat was opened: a "Remind in 1 hr" from its notification is no longer needed, and any
     * reminder already showing for this chat goes away. Reminders set inside the chat stay.
     */
    fun chatOpened(threadId: Long) {
        all().filter { it.threadId == threadId && it.fromNotification }.forEach {
            alarmManager().cancel(alarmIntent(it.id))
            remove(it.id)
        }
        val manager = context.notificationManager
        try {
            manager.activeNotifications
                .filter { it.notification.channelId == CHANNEL_ID && it.notification.extras.getLong(EXTRA_THREAD, -1L) == threadId }
                .forEach { manager.cancel(it.id) }
        } catch (_: Exception) {
        }
    }

    private fun alarmManager() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun alarmIntent(id: Int): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).putExtra(REMINDER_ID, id)
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Sets the alarms again, after the phone restarts or the app is updated. */
    fun rescheduleAll() = all().forEach { schedule(it) }

    private fun schedule(reminder: Reminder) {
        val alarmManager = alarmManager()
        val pendingIntent = alarmIntent(reminder.id)
        val at = maxOf(reminder.at, System.currentTimeMillis() + 1000)
        try {
            AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager, AlarmManager.RTC_WAKEUP, at, pendingIntent)
        } catch (_: SecurityException) {
            // exact alarms are switched off for the app: a few minutes late is better than never
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent)
        }
    }

    /** Shows the reminder. Tapping it opens the chat. */
    fun show(reminder: Reminder) {
        // a locked chat's text is never shown outside the chat; other reminders stay off the lock screen's text
        val flags = ChatFlags(context)
        val body = if (flags.isLocked(reminder.threadId) || reminder.body.isBlank()) context.getString(R.string.reminder_open_chat) else reminder.body
        val who = if (flags.isHidden(reminder.threadId)) context.getString(R.string.hidden_chat_sender) else reminder.who
        notify(NOTIFICATION_BASE + reminder.id, reminder.threadId, context.getString(R.string.reminder_title, who), body)
    }

    /** A reminder-style notification that opens the chat when tapped. Also used by "remind me if no reply". */
    fun notify(notificationId: Int, threadId: Long, title: String, body: String) {
        val manager = context.notificationManager
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH)
        manager.createNotificationChannel(channel)

        val open = Intent(context, ThreadActivity::class.java).putExtra(THREAD_ID, threadId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(context, notificationId, open, flags))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .addExtras(android.os.Bundle().apply { putLong(EXTRA_THREAD, threadId) })
            .build()
        try {
            manager.notify(notificationId, notification)
        } catch (_: SecurityException) {
            // notifications are switched off for the app
        }
    }

    companion object {
        const val REMINDER_ID = "reminder_id"
        private const val EXTRA_THREAD = "scooter_reminder_thread"
        private const val PREFS = "reminders"
        private const val KEY_REMINDER = "reminder_"
        private const val KEY_NEXT_ID = "next_id"
        private const val FIRST_ID = 1
        private const val MAX_BODY = 300
        private const val CHANNEL_ID = "scooter_reminders"
        private const val NOTIFICATION_BASE = 700_000
    }
}
