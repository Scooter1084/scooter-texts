package com.scooter1084.texts.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.os.BundleCompat

/**
 * The new-text cards. Everything on a card comes from the Scooter Texts watch app, which decides what may show (a
 * locked chat's words never come here) and hands over its own buttons: tapping the card opens the chat in Scooter
 * Texts, Reply opens Scooter Texts' reply screen (so a reply still goes through Send and Undo), and Mark as read asks
 * the phone. Swiping a card away only hides it: the text stays unread on the phone.
 */
object Cards {
    // The names below are the same in the Scooter Texts watch app (ScooterAlerts.kt).
    const val METHOD_CAN_SHOW = "canShow"
    const val METHOD_SHOW = "show"
    const val METHOD_CANCEL = "cancel"
    const val METHOD_CANCEL_NOW = "cancelNow"
    const val KEY_OK = "ok"
    const val KEY_ID = "id"
    const val KEY_TITLE = "title"
    const val KEY_SENDER = "sender"
    const val KEY_WORDS = "words"
    const val KEY_GROUP = "group"
    const val KEY_TIME = "time"
    const val KEY_SILENT = "silent"
    const val KEY_BUZZ_OFF = "buzzOff"
    const val KEY_BUZZ = "buzz"
    const val KEY_OPEN = "open"
    const val KEY_REPLY = "reply"
    const val KEY_READ = "read"
    const val KEY_UP_TO = "upTo"

    private const val CHANNEL = "new_texts"
    private const val CHANNEL_NO_BUZZ = "new_texts_no_buzz"
    private const val BUZZ_PREFIX = "new_texts_buzz_"
    /** At most this many buzz channels are kept; older ones are made again when needed. */
    private const val MOST_BUZZ_CHANNELS = 12
    private const val EXTRA_PHONE_TIME = "scooter_phone_time"

    /** True when this watch lets Scooter Alerts show cards. */
    fun canShow(context: Context): Boolean {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return allowed && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Shows a new text. False when it couldn't be shown (then Scooter Texts shows it another way). */
    fun show(context: Context, card: Bundle): Boolean {
        if (!canShow(context)) return false
        val open = BundleCompat.getParcelable(card, KEY_OPEN, PendingIntent::class.java) ?: return false
        val reply = BundleCompat.getParcelable(card, KEY_REPLY, PendingIntent::class.java)
        val read = BundleCompat.getParcelable(card, KEY_READ, PendingIntent::class.java)
        val title = card.getString(KEY_TITLE).orEmpty().ifBlank { context.getString(R.string.scooter_texts) }
        val sender = card.getString(KEY_SENDER).orEmpty().ifBlank { title }
        val words = card.getString(KEY_WORDS).orEmpty()
        val time = card.getLong(KEY_TIME).takeIf { it > 0 } ?: System.currentTimeMillis()
        // the same buzz as on the phone: the chat's own, the one picked for all texts, or none
        val buzz = if (card.getBoolean(KEY_BUZZ_OFF)) null else card.getLongArray(KEY_BUZZ) ?: LongArray(0)

        val me = Person.Builder().setName(context.getString(R.string.me)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (card.getBoolean(KEY_GROUP)) {
            style.setConversationTitle(title)
            style.setGroupConversation(true)
        }
        style.addMessage(words, time, Person.Builder().setName(sender).build())

        val builder = NotificationCompat.Builder(context, channelFor(context, buzz))
            .setSmallIcon(R.drawable.ic_scooter_chat)
            .setContentTitle(title)
            .setContentText(words)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(time)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setSilent(card.getBoolean(KEY_SILENT))
            .addExtras(Bundle().apply { putLong(EXTRA_PHONE_TIME, time) })
        if (reply != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_scooter_chat, context.getString(R.string.reply), reply).build())
        }
        if (read != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_scooter_chat, context.getString(R.string.mark_as_read), read).build())
        }
        return try {
            NotificationManagerCompat.from(context).notify(card.getInt(KEY_ID), builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** The chat was read on the phone: its card goes, unless a newer text came after [upTo]. */
    fun cancel(context: Context, id: Int, upTo: Long) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val showing = manager.activeNotifications.firstOrNull { it.id == id } ?: return
        if (showing.notification.extras.getLong(EXTRA_PHONE_TIME, 0L) <= upTo) manager.cancel(id)
    }

    fun cancelNow(context: Context, id: Int) {
        NotificationManagerCompat.from(context).cancel(id)
    }

    /**
     * The channel for a buzz. Android never lets an app change a channel's buzz, so each buzz gets its own: the
     * watch's own buzz (empty), no buzz (null), or a pattern from the phone.
     */
    private fun channelFor(context: Context, buzz: LongArray?): String {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return CHANNEL
        val id = when {
            buzz == null -> CHANNEL_NO_BUZZ
            buzz.isEmpty() -> CHANNEL
            else -> BUZZ_PREFIX + buzz.joinToString("_")
        }
        if (manager.getNotificationChannel(id) != null) return id
        if (id.startsWith(BUZZ_PREFIX)) {
            // keep only a handful of buzz channels around
            manager.notificationChannels.filter { it.id.startsWith(BUZZ_PREFIX) }
                .dropLast(MOST_BUZZ_CHANNELS - 1)
                .forEach { manager.deleteNotificationChannel(it.id) }
        }
        val name = context.getString(if (id == CHANNEL) R.string.channel_new_texts else R.string.channel_new_texts_own_buzz)
        val channel = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)
        when {
            buzz == null -> channel.enableVibration(false)
            buzz.isEmpty() -> channel.enableVibration(true)
            else -> {
                channel.enableVibration(true)
                channel.vibrationPattern = buzz
            }
        }
        manager.createNotificationChannel(channel)
        return id
    }
}
