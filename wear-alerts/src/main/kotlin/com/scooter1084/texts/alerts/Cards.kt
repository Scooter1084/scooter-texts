package com.scooter1084.texts.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import androidx.core.os.BundleCompat

/**
 * The new-text cards. Everything on a card comes from the Scooter Texts watch app, which decides what may show (a
 * locked chat's words never come here) and hands over its own buttons: tapping the card opens the chat in Scooter
 * Texts, Reply opens Scooter Texts' reply screen (so a reply still goes through Send and Undo), Read it reads the
 * card's texts out loud there, and Mark as read asks the phone. Each card has every text in that chat not read yet,
 * the person's picture, and pictures that came (Scooter Texts' own files, which it lets this app read). Swiping a card
 * away only hides it: the texts stay unread on the phone.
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
    const val KEY_SPEAK = "speak"
    const val KEY_LINES = "lines"
    const val KEY_LINE_SENDER = "sender"
    const val KEY_LINE_WORDS = "words"
    const val KEY_LINE_TIME = "time"
    const val KEY_LINE_MINE = "mine"
    const val KEY_LINE_PICTURE = "picture"
    const val KEY_PHOTO = "photo"
    const val KEY_REFRESH = "refresh"
    const val KEY_COLOR = "color"

    /** Scooter orange, when Scooter Texts doesn't say. */
    private const val ORANGE = 0xFFFF7B1C.toInt()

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

    /**
     * Shows a new-text card. False when it couldn't be shown (then Scooter Texts shows it another way). With
     * [KEY_REFRESH] it only updates a card already showing (its pictures came), quietly.
     */
    fun show(context: Context, card: Bundle): Boolean {
        if (!canShow(context)) return false
        val id = card.getInt(KEY_ID)
        val refresh = card.getBoolean(KEY_REFRESH)
        if (refresh) {
            // the card was swiped away or read meanwhile (or a newer text replaced it): it doesn't come back
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            val time = card.getLong(KEY_TIME)
            if (manager.activeNotifications.none { it.id == id && it.notification.extras.getLong(EXTRA_PHONE_TIME, 0L) == time }) return false
        }
        val open = BundleCompat.getParcelable(card, KEY_OPEN, PendingIntent::class.java) ?: return false
        val reply = BundleCompat.getParcelable(card, KEY_REPLY, PendingIntent::class.java)
        val read = BundleCompat.getParcelable(card, KEY_READ, PendingIntent::class.java)
        val speak = BundleCompat.getParcelable(card, KEY_SPEAK, PendingIntent::class.java)
        val photo = BundleCompat.getParcelable(card, KEY_PHOTO, Bitmap::class.java)
        val color = if (card.containsKey(KEY_COLOR)) card.getInt(KEY_COLOR) else ORANGE
        val title = card.getString(KEY_TITLE).orEmpty().ifBlank { context.getString(R.string.scooter_texts) }
        val sender = card.getString(KEY_SENDER).orEmpty().ifBlank { title }
        val words = card.getString(KEY_WORDS).orEmpty()
        val time = card.getLong(KEY_TIME).takeIf { it > 0 } ?: System.currentTimeMillis()
        val group = card.getBoolean(KEY_GROUP)
        // the same buzz as on the phone: the chat's own, the one picked for all texts, or none
        val buzz = if (card.getBoolean(KEY_BUZZ_OFF)) null else card.getLongArray(KEY_BUZZ) ?: LongArray(0)

        val me = Person.Builder().setName(context.getString(R.string.me)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (group) {
            style.setConversationTitle(colored(title, color))
            style.setGroupConversation(true)
        }
        val face = photo?.let { IconCompat.createWithBitmap(it) }
        val people = HashMap<String, Person>()
        fun person(name: String) = people.getOrPut(name) {
            Person.Builder()
                .setName(colored(name, color))
                .setKey(name)
                .apply { if (!group && face != null) setIcon(face) }
                .build()
        }
        // every text not read yet, oldest first (an older Scooter Texts sends just the newest)
        val lines = BundleCompat.getParcelableArrayList(card, KEY_LINES, Bundle::class.java).orEmpty()
        var newest = words
        if (lines.isEmpty()) {
            style.addMessage(NotificationCompat.MessagingStyle.Message(words, time, person(sender)))
        } else {
            lines.forEach { line ->
                val lineWords = line.getString(KEY_LINE_WORDS).orEmpty()
                val who = if (line.getBoolean(KEY_LINE_MINE)) null else person(line.getString(KEY_LINE_SENDER).orEmpty().ifBlank { sender })
                val message = NotificationCompat.MessagingStyle.Message(lineWords, line.getLong(KEY_LINE_TIME).takeIf { it > 0 } ?: time, who)
                BundleCompat.getParcelable(line, KEY_LINE_PICTURE, Uri::class.java)?.let { message.setData("image/jpeg", it) }
                style.addMessage(message)
                newest = lineWords
            }
        }

        val builder = NotificationCompat.Builder(context, channelFor(context, buzz))
            .setSmallIcon(R.drawable.ic_scooter_chat)
            .setColor(color)
            .setLargeIcon(photo)
            .setContentTitle(colored(title, color))
            .setContentText(newest)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(time)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setSilent(card.getBoolean(KEY_SILENT) || refresh)
            .setOnlyAlertOnce(refresh)
            .addExtras(Bundle().apply { putLong(EXTRA_PHONE_TIME, time) })
        if (reply != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_reply, context.getString(R.string.reply), reply).build())
        }
        if (speak != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_read_it, context.getString(R.string.read_it), speak).build())
        }
        if (read != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_check, context.getString(R.string.mark_as_read), read).build())
        }
        return try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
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

    /** A name in Scooter orange and bold (a watch may show it plain). */
    private fun colored(text: String, color: Int): CharSequence = SpannableString(text).apply {
        setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
