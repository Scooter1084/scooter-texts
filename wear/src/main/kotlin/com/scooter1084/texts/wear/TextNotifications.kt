package com.scooter1084.texts.wear

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * New texts on the watch (the phone hands each one over, with every text in that chat not read yet). Scooter Alerts
 * shows the card when it's on the watch (see [ScooterAlerts]); otherwise this app shows it. The card has the person's
 * picture, Scooter orange, any pictures that came, and Reply, Read it and Mark as read. Reply opens this app's reply
 * screen for that chat, so a reply still goes through Send and Undo. Read it reads the card's texts out loud.
 * Swiping a card away only hides it here: the texts stay unread on the phone.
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
    private const val REQUEST_SPEAK = 4
    private const val REQUEST_NOT_SENT = 5
    private const val REQUESTS = 8
    /** Mixed into a chat's card number for its "Not sent" card, so the two don't replace each other. */
    private const val NOT_SENT_MARK = 0x4E530000
    /** Scooter orange, for the card's names and its color. */
    const val ORANGE = 0xFFFF7B1C.toInt()
    /** A card's pictures are kept this long. */
    private const val KEEP_PICTURES_MILLIS = 2 * 24 * 60 * 60 * 1000L
    private const val PICTURE_QUALITY = 85

    /** Getting a card's pictures from the phone happens after the card is up, so the buzz isn't held back. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One text on a card. */
    data class Line(
        val id: Long,
        val sender: String,
        val words: String,
        val time: Long,
        val mine: Boolean,
        val media: String,
        val picture: Boolean,
    )

    /** A new-text card, as the phone handed it over. */
    data class Card(
        val thread: Long,
        val title: String,
        val sender: String,
        val words: String,
        val group: Boolean,
        val locked: Boolean,
        val hidden: Boolean,
        val canReply: Boolean,
        val lockNeeded: Boolean,
        val time: Long,
        val silent: Boolean,
        val buzz: LongArray?,
        /** Oldest first; never empty. */
        val lines: List<Line>,
        val photo: Bitmap?,
        val demo: Boolean,
    ) {
        val id get() = thread.hashCode()
    }

    /** True when new texts can show on this watch: in Scooter Alerts, or in this app's own notifications. */
    fun canShow(context: Context, fresh: Boolean = false): Boolean =
        ScooterAlerts.canShow(context, fresh) || canShowHere(context)

    /** True when this watch lets this app show its own notifications. */
    fun canShowHere(context: Context): Boolean {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return allowed && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun watchLocked(context: Context) = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Shows a new text from the phone. False when it couldn't be shown (so the phone sends its own instead). */
    fun show(context: Context, text: JSONObject): Boolean {
        val app = context.applicationContext
        val card = read(app, text) ?: return false
        val shownBy = post(app, card, emptyMap(), refresh = null) ?: return false
        // the card is up (and has buzzed): its pictures follow from the phone, without another buzz
        if (card.lines.any { it.picture }) getPictures(app, card, shownBy)
        return true
    }

    private fun read(app: Context, text: JSONObject): Card? {
        val thread = text.optLong("thread")
        if (thread <= 0) return null
        // with the app lock on, a watch with no screen lock gets no words (the phone checks this too)
        val lockNeeded = text.optBoolean("appLock") && !watchLocked(app)
        val title = text.optString("title").ifBlank { app.getString(R.string.app_name) }
        val sender = text.optString("sender").ifBlank { title }
        val words = if (lockNeeded) app.getString(R.string.new_text_lock_needed) else text.optString("words")
        val locked = text.optBoolean("locked")
        val hidden = text.optBoolean("hidden")
        val time = text.optLong("time").takeIf { it > 0 } ?: System.currentTimeMillis()
        // the same buzz as on the phone: this chat's own, or the one picked for all texts
        val buzz = if (text.optBoolean("buzzOff")) {
            null
        } else {
            text.optJSONArray("buzz")?.let { list -> LongArray(list.length()) { list.optLong(it) } } ?: LongArray(0)
        }
        // every text not read yet; a locked or hidden chat (or a watch the app lock keeps out) only says one came
        val given = if (lockNeeded || locked || hidden) {
            emptyList()
        } else {
            val list = text.optJSONArray("items")
            (0 until (list?.length() ?: 0)).mapNotNull { list?.optJSONObject(it) }.map {
                Line(
                    id = it.optLong("id"),
                    sender = it.optString("sender"),
                    words = it.optString("words"),
                    time = it.optLong("time").takeIf { t -> t > 0 } ?: time,
                    mine = it.optBoolean("mine"),
                    media = it.optString("media"),
                    picture = it.optBoolean("picture") && it.optLong("id") != 0L,
                )
            }.filter { it.words.isNotBlank() }
        }
        val lines = given.ifEmpty { listOf(Line(0L, sender, words, time, mine = false, media = "", picture = false)) }
        // the person's picture, only where their words may show
        val photo = if (hidden || locked || lockNeeded) null else decodePhoto(text.optString("photo"))
        val isTestBuild = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return Card(
            thread = thread,
            title = title,
            sender = sender,
            words = words,
            group = text.optBoolean("group"),
            locked = locked,
            hidden = hidden,
            canReply = text.optBoolean("canReply") && !locked && !hidden && !lockNeeded,
            lockNeeded = lockNeeded,
            time = time,
            silent = text.optBoolean("silent"),
            buzz = buzz,
            lines = lines,
            photo = photo,
            demo = isTestBuild && text.optBoolean("demo"),
        )
    }

    private fun decodePhoto(base64: String): Bitmap? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Shows [card] in Scooter Alerts, or here when it can't. [refresh]: only updates the card already showing there (true
     * for Scooter Alerts, false for this app), quietly. Gives who showed it (true: Scooter Alerts), or null if nobody did.
     */
    private fun post(app: Context, card: Card, pictures: Map<Long, Uri>, refresh: Boolean?): Boolean? {
        val id = card.id
        // a hidden chat isn't in the watch app's chat list: tapping its notification just opens the app
        val open = if (card.hidden) openApp(app) else openChat(app, card.thread, card.title, card.locked, card.canReply, reply = false)
        val replyIntent = if (card.canReply) openChat(app, card.thread, card.title, card.locked, card.canReply, reply = true) else null
        val readIntent = if (card.lockNeeded) {
            null
        } else {
            val read = Intent(app, MarkReadReceiver::class.java).putExtra(EXTRA_THREAD, card.thread)
            PendingIntent.getBroadcast(app, REQUEST_READ + id * REQUESTS, read, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val speakIntent = if (card.lockNeeded || card.locked || card.hidden) {
            null
        } else {
            val speak = ReadItActivity.intent(app, card.title, readAloud(app, card))
            PendingIntent.getActivity(app, REQUEST_SPEAK + id * REQUESTS, speak, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        // Scooter Alerts shows it when it can: then the text shows once, even with Scooter Texts off in Galaxy Wearable
        if (refresh != false) {
            val shown = ScooterAlerts.show(
                app, id, card.title, card.sender, card.words, card.group, card.time, card.silent || refresh == true, card.buzz,
                open, replyIntent, readIntent, speakIntent, card.lines, pictures, card.photo, refresh == true,
            )
            if (shown) {
                if (refresh == null) NotificationManagerCompat.from(app).cancel(id)
                return true
            }
            if (refresh == true) return null
        }
        if (!canShowHere(app)) return null
        val manager = app.getSystemService(NotificationManager::class.java)
        // only the same card, still showing: not one a newer text has replaced since
        if (refresh == false &&
            manager?.activeNotifications?.none { it.id == id && it.notification.extras.getLong(EXTRA_PHONE_TIME, 0L) == card.time } != false
        ) {
            return null
        }

        val builder = NotificationCompat.Builder(app, channelFor(app, card.buzz))
            .setSmallIcon(R.drawable.ic_scooter_chat)
            .setColor(ORANGE)
            .setLargeIcon(card.photo)
            .setContentTitle(orange(card.title))
            .setContentText(card.lines.last().words)
            .setStyle(style(app, card, pictures))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(card.time)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setSilent(card.silent || refresh == false)
            .setOnlyAlertOnce(refresh == false)
            .addExtras(Bundle().apply { putLong(EXTRA_PHONE_TIME, card.time) })
        if (replyIntent != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_reply, app.getString(R.string.reply), replyIntent).build())
        }
        if (speakIntent != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_read_it, app.getString(R.string.read_it), speakIntent).build())
        }
        if (readIntent != null) {
            builder.addAction(NotificationCompat.Action.Builder(R.drawable.ic_check, app.getString(R.string.mark_as_read), readIntent).build())
        }
        return try {
            NotificationManagerCompat.from(app).notify(id, builder.build())
            false
        } catch (_: SecurityException) {
            null
        }
    }

    /** The card's texts, oldest first: each person's name in orange, their picture, and any pictures that came. */
    private fun style(app: Context, card: Card, pictures: Map<Long, Uri>): NotificationCompat.MessagingStyle {
        val me = Person.Builder().setName(app.getString(R.string.me)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (card.group) {
            style.setConversationTitle(orange(card.title))
            style.setGroupConversation(true)
        }
        val face = card.photo?.let { IconCompat.createWithBitmap(it) }
        val people = HashMap<String, Person>()
        card.lines.forEach { line ->
            val who = if (line.mine) {
                null
            } else {
                val name = line.sender.ifBlank { card.sender }
                people.getOrPut(name) {
                    Person.Builder()
                        .setName(orange(name))
                        .setKey(name)
                        .apply { if (!card.group && face != null) setIcon(face) }
                        .build()
                }
            }
            val message = NotificationCompat.MessagingStyle.Message(line.words, line.time, who)
            pictures[line.id]?.let { message.setData("image/jpeg", it) }
            style.addMessage(message)
        }
        return style
    }

    /** What Read it says: who wrote, then their texts ("Mom says: … You said: …"). */
    fun readAloud(context: Context, card: Card): String {
        val out = StringBuilder()
        var lastWho: String? = null
        card.lines.forEach { line ->
            val who = if (line.mine) context.getString(R.string.you_said) else context.getString(R.string.says, line.sender.ifBlank { card.sender })
            if (out.isNotEmpty()) out.append(' ')
            if (who != lastWho) {
                out.append(who).append(' ')
                lastWho = who
            }
            out.append(sentence(line.words))
        }
        return out.toString()
    }

    /** A text with a full stop when it has none, so the voice pauses between texts. */
    private fun sentence(words: String): String {
        val trimmed = words.trim()
        return if (trimmed.isNotEmpty() && trimmed.last().isLetterOrDigit()) "$trimmed." else trimmed
    }

    /** Names in Scooter orange and bold (a watch may show them plain). */
    private fun orange(text: String): CharSequence = SpannableString(text).apply {
        setSpan(ForegroundColorSpan(ORANGE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Gets the card's pictures from the phone, then shows the card again with them, quietly. */
    private fun getPictures(app: Context, card: Card, shownByAlerts: Boolean) {
        background.launch {
            val pictures = LinkedHashMap<Long, Uri>()
            card.lines.filter { it.picture }.forEach { line ->
                val bitmap = try {
                    if (card.demo) PhoneMedia.demoPicture() else PhoneMedia.picture(app, card.thread, line.id, card = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // no phone nearby: the card keeps its words ("Photo")
                    null
                }
                if (bitmap != null) savePicture(app, card.thread, line.id, bitmap)?.let { pictures[line.id] = it }
            }
            if (pictures.isNotEmpty()) post(app, card, pictures, refresh = shownByAlerts)
        }
    }

    /** Saves a card's picture where the watch's card can show it (and lets Scooter Alerts show it too). */
    private fun savePicture(app: Context, thread: Long, id: Long, bitmap: Bitmap): Uri? = try {
        val dir = File(app.filesDir, "cards").apply { mkdirs() }
        val old = System.currentTimeMillis() - KEEP_PICTURES_MILLIS
        dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        val file = File(dir, "${thread}_$id.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.pictures", file)
        app.grantUriPermission(ScooterAlerts.packageName(app), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        uri
    } catch (_: Exception) {
        null
    }

    /** The chat was read on the phone: its notification goes, unless a newer text came after [upTo]. Not on the main thread. */
    fun cancel(context: Context, thread: Long, upTo: Long) {
        val id = thread.hashCode()
        ScooterAlerts.cancel(context, id, upTo)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val showing = manager.activeNotifications.firstOrNull { it.id == id } ?: return
        if (showing.notification.extras.getLong(EXTRA_PHONE_TIME, 0L) <= upTo) manager.cancel(id)
    }

    /** Not on the main thread (it asks Scooter Alerts too). */
    fun cancelNow(context: Context, thread: Long) {
        ScooterAlerts.cancelNow(context, thread.hashCode())
        NotificationManagerCompat.from(context).cancel(thread.hashCode())
        // its "Not sent" card too: the chat is open, where Try again is
        ScooterAlerts.cancelNow(context, notSentId(thread))
        NotificationManagerCompat.from(context).cancel(notSentId(thread))
    }

    private fun notSentId(thread: Long) = thread.hashCode() xor NOT_SENT_MARK

    /**
     * One of the user's texts didn't go (the phone said so): a card that opens its chat, where Try again puts the words
     * back in the draft. In Scooter Alerts when it can, else here. False when it couldn't be shown. [note]: other
     * words for it (the phone never confirmed it, so it may have gone).
     */
    fun showNotSent(context: Context, json: JSONObject, note: String? = null): Boolean {
        val app = context.applicationContext
        val thread = json.optLong("thread")
        // a text to someone new has no chat yet: only the user's own words about it ([note]) can still be told
        if (thread <= 0 && note == null) return false
        val name = json.optString("title").ifBlank { app.getString(R.string.app_name) }
        val locked = json.optBoolean("locked")
        val time = json.optLong("time").takeIf { it > 0 } ?: System.currentTimeMillis()
        val title = if (note == null) app.getString(R.string.not_sent_title) else name
        val words = note ?: app.getString(R.string.not_sent_card, name)
        val id = notSentId(if (thread > 0) thread else name.hashCode().toLong())
        val open = if (thread > 0) {
            openChat(app, thread, name, locked, canReply = !locked, reply = false, kind = REQUEST_NOT_SENT)
        } else {
            openApp(app)
        }
        // Scooter Alerts shows the person's name at the top, so "⚠️ Not sent" leads the words
        val cardWords = if (note == null) "$title. $words" else words
        val lines = listOf(Line(0L, name, cardWords, time, mine = false, media = "", picture = false))
        val shown = ScooterAlerts.show(
            app, id, title, name, cardWords, false, time, false, LongArray(0),
            open, null, null, null, lines, emptyMap(), null, false,
        )
        if (shown) return true
        if (!canShowHere(app)) return false
        val builder = NotificationCompat.Builder(app, channelFor(app, LongArray(0)))
            .setSmallIcon(R.drawable.ic_scooter_chat)
            .setColor(ORANGE)
            .setContentTitle(orange(title))
            .setContentText(words)
            .setStyle(NotificationCompat.BigTextStyle().bigText(words))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(time)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(open)
        return try {
            NotificationManagerCompat.from(app).notify(id, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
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

    private fun openChat(
        context: Context,
        thread: Long,
        title: String,
        locked: Boolean,
        canReply: Boolean,
        reply: Boolean,
        kind: Int = if (reply) REQUEST_REPLY else REQUEST_OPEN,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(EXTRA_THREAD, thread)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_LOCKED, locked)
            .putExtra(EXTRA_CAN_REPLY, canReply)
            .putExtra(EXTRA_REPLY, reply)
        val request = kind + thread.hashCode() * REQUESTS
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
