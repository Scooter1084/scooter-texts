package com.scooter1084.texts.helpers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.models.Message

/**
 * A scheduled text that is badly late (the phone was off when it was due) is not sent by surprise.
 * It stays in the chat as a scheduled text, and a notification says so, once.
 */
object LateScheduledText {
    private const val LATE_LIMIT_MILLIS = 15 * 60 * 1000L
    private const val CHANNEL_ID = "scooter_late_scheduled"
    private const val PREFS = "late_scheduled"
    private const val KEY_TOLD = "told"
    private const val NOTIFICATION_BASE = 800_000
    private const val NOTIFICATION_SPREAD = 100_000

    fun isTooLate(message: Message, now: Long = System.currentTimeMillis()) = isTooLate(message.millis(), now)

    fun isTooLate(dueMillis: Long, now: Long) = now - dueMillis > LATE_LIMIT_MILLIS

    fun tell(context: Context, message: Message) =
        show(context, message, message.id.toString(), R.string.late_scheduled_title, R.string.late_scheduled_body)

    /**
     * The app stopped part-way through sending it: it may or may not have gone, so it isn't sent again by itself.
     * It stays in the chat as a scheduled text, and a notification asks the user to check the chat, once.
     */
    fun tellMaybeSent(context: Context, message: Message) =
        show(context, message, "maybe_${message.id}", R.string.scheduled_check_title, R.string.scheduled_check_body)

    private fun show(context: Context, message: Message, key: String, title: Int, text: Int) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val told = prefs.getStringSet(KEY_TOLD, emptySet()).orEmpty()
            if (key in told) return
            prefs.edit().putStringSet(KEY_TOLD, told + key).apply()

            val manager = context.notificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.late_scheduled_channel),
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)

            val who = message.participants.joinToString { it.name.ifEmpty { it.phoneNumbers.firstOrNull()?.normalizedNumber.orEmpty() } }
            val id = NOTIFICATION_BASE + (message.id % NOTIFICATION_SPREAD).toInt().let { if (it < 0) -it else it }
            val open = Intent(context, ThreadActivity::class.java).putExtra(THREAD_ID, message.threadId)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val body = context.getString(text)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_messenger)
                .setColor(context.getProperPrimaryColor())
                .setContentTitle(context.getString(title, who))
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(PendingIntent.getActivity(context, id, open, flags))
                .setAutoCancel(true)
                .build()
            manager.notify(id, notification)
        } catch (_: Throwable) {
            // notifications are switched off for the app: the text is still in the chat
        }
    }
}
