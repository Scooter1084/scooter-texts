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

data class Reminder(val id: Int, val threadId: Long, val who: String, val body: String, val at: Long)

/** "Remind me about this text later": a notification at a time the user picked. Kept on the phone only. */
class Reminders(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun add(threadId: Long, who: String, body: String, at: Long): Reminder {
        val id = prefs.getInt(KEY_NEXT_ID, FIRST_ID)
        val reminder = Reminder(id, threadId, who, body.take(MAX_BODY), at)
        val json = JSONObject()
            .put("threadId", threadId)
            .put("who", who)
            .put("body", reminder.body)
            .put("at", at)
        prefs.edit().putString(KEY_REMINDER + id, json.toString()).putInt(KEY_NEXT_ID, id + 1).apply()
        schedule(reminder)
        return reminder
    }

    fun get(id: Int): Reminder? = try {
        prefs.getString(KEY_REMINDER + id, null)?.let { JSONObject(it) }?.let {
            Reminder(id, it.getLong("threadId"), it.optString("who"), it.optString("body"), it.getLong("at"))
        }
    } catch (_: Exception) {
        null
    }

    fun all(): List<Reminder> = prefs.all.keys
        .filter { it.startsWith(KEY_REMINDER) }
        .mapNotNull { get(it.removePrefix(KEY_REMINDER).toIntOrNull() ?: return@mapNotNull null) }

    fun remove(id: Int) = prefs.edit().remove(KEY_REMINDER + id).apply()

    /** Sets the alarms again, after the phone restarts or the app is updated. */
    fun rescheduleAll() = all().forEach { schedule(it) }

    private fun schedule(reminder: Reminder) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).putExtra(REMINDER_ID, reminder.id)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getBroadcast(context, reminder.id, intent, flags)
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
            .build()
        try {
            manager.notify(notificationId, notification)
        } catch (_: SecurityException) {
            // notifications are switched off for the app
        }
    }

    companion object {
        const val REMINDER_ID = "reminder_id"
        private const val PREFS = "reminders"
        private const val KEY_REMINDER = "reminder_"
        private const val KEY_NEXT_ID = "next_id"
        private const val FIRST_ID = 1
        private const val MAX_BODY = 300
        private const val CHANNEL_ID = "scooter_reminders"
        private const val NOTIFICATION_BASE = 700_000
    }
}
