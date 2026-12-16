package com.scooter1084.texts.wear

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import org.json.JSONObject

/**
 * New texts, shown by the watch app itself (the phone hands each one over). Reply opens this app's reply
 * screen for that chat, so a reply still goes through Send and Undo. Swiping one away only hides it here:
 * the text stays unread on the phone.
 */
object TextNotifications {
    private const val CHANNEL = "new_texts"
    private const val CHANNEL_NO_BUZZ = "new_texts_no_buzz"
    private const val BUZZ_PREFIX = "new_texts_buzz_"
    /** At most this many buzz channels are kept; older ones are made again when needed. */
    private const val MOST_BUZZ_CHANNELS = 12
    const val EXTRA_THREAD = "thread"
    const val EXTRA_TITLE = "title"
    const val EXTRA_LOCKED = "locked"
    const val EXTRA_CAN_REPLY = "canReply"
    const val EXTRA_REPLY = "reply"
    private const val EXTRA_PHONE_TIME = "scooter_phone_time"
    private const val REQUEST_OPEN = 1
    private const val REQUEST_REPLY = 2
    private const val REQUEST_READ = 3

    /** True when this watch lets the app show notifications. */
    fun canShow(context: Context): Boolean {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return allowed && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun watchLocked(context: Context) = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Shows a new text from the phone. False when it couldn't be shown (so the phone sends its own instead). */
    fun show(context: Context, text: JSONObject): Boolean {
        if (!canShow(context)) return false
        val thread = text.optLong("thread")
        if (thread <= 0) return false
        val app = context.applicationContext
        // with the app lock on, a watch with no screen lock gets no words (the phone checks this too)
        val lockNeeded = text.optBoolean("appLock") && !watchLocked(app)
        val title = text.optString("title").ifBlank { app.getString(R.string.app_name) }
        val sender = text.optString("sender").ifBlank { title }
        val words = if (lockNeeded) app.getString(R.string.new_text_lock_needed) else text.optString("words")
        val locked = text.optBoolean("locked")
        val hidden = text.optBoolean("hidden")
        val canReply = text.optBoolean("canReply") && !locked && !hidden && !lockNeeded
        val time = text.optLong("time").takeIf { it > 0 } ?: System.currentTimeMillis()
        // the same buzz as on the phone: this chat's own, or the one picked for all texts
        val buzz = if (text.optBoolean("buzzOff")) {
            null
        } else {
            text.optJSONArray("buzz")?.let { list -> LongArray(list.length()) { list.optLong(it) } } ?: LongArray(0)
        }
        val channel = channelFor(app, buzz)

        val me = Person.Builder().setName(app.getString(R.string.me)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (text.optBoolean("group")) {
            style.setConversationTitle(title)
            style.setGroupConversation(true)
        }
        style.addMessage(words, time, Person.Builder().setName(sender).build())

        // a hidden chat isn't in the watch app's chat list: tapping its notification just opens the app
        val open = if (hidden) openApp(app) else openChat(app, thread, title, locked, canReply, reply = false)
        val builder = NotificationCompat.Builder(app, channel)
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
            .setSilent(text.optBoolean("silent"))
            .addExtras(Bundle().apply { putLong(EXTRA_PHONE_TIME, time) })
        if (canReply) {
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_scooter_chat,
                    app.getString(R.string.reply),
                    openChat(app, thread, title, locked, canReply, reply = true),
                ).build()
            )
        }
        if (!lockNeeded) {
            val read = Intent(app, MarkReadReceiver::class.java).putExtra(EXTRA_THREAD, thread)
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_scooter_chat,
                    app.getString(R.string.mark_as_read),
                    PendingIntent.getBroadcast(app, REQUEST_READ + thread.hashCode() * 4, read, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
                ).build()
            )
        }
        return try {
            NotificationManagerCompat.from(app).notify(thread.hashCode(), builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** The chat was read on the phone: its notification goes, unless a newer text came after [upTo]. */
    fun cancel(context: Context, thread: Long, upTo: Long) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val id = thread.hashCode()
        val showing = manager.activeNotifications.firstOrNull { it.id == id } ?: return
        if (showing.notification.extras.getLong(EXTRA_PHONE_TIME, 0L) <= upTo) manager.cancel(id)
    }

    fun cancelNow(context: Context, thread: Long) {
        NotificationManagerCompat.from(context).cancel(thread.hashCode())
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

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return PendingIntent.getActivity(context, REQUEST_OPEN, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun openChat(context: Context, thread: Long, title: String, locked: Boolean, canReply: Boolean, reply: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(EXTRA_THREAD, thread)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_LOCKED, locked)
            .putExtra(EXTRA_CAN_REPLY, canReply)
            .putExtra(EXTRA_REPLY, reply)
        val request = (if (reply) REQUEST_REPLY else REQUEST_OPEN) + thread.hashCode() * 4
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
