package com.scooter1084.texts.helpers

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.ensureBackgroundThread
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.extensions.BlockedSender
import com.scooter1084.texts.extensions.blockedSender
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.updateConversationArchivedStatus
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.receivers.ReminderReceiver
import com.scooter1084.texts.watch.WatchLink

data class Reminder(
    val id: Int,
    val threadId: Long,
    val who: String,
    val body: String,
    val at: Long,
    val fromNotification: Boolean = false,
    /** The text "Remind me" was tapped on (0 when it isn't known: set inside a chat, or before this was kept). */
    val messageId: Long = 0L,
    val isMms: Boolean = false,
    val address: String = "",
    val groupLabel: String = "",
)

/** "Remind me about this text later": a notification at a time the user picked. Kept on the phone only. */
class Reminders(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * [fromNotification]: set with "Remind me" on a text's notification ([messageId] and the rest say which text);
     * opening the chat before then cancels it.
     */
    fun add(
        threadId: Long,
        who: String,
        body: String,
        at: Long,
        fromNotification: Boolean = false,
        messageId: Long = 0L,
        isMms: Boolean = false,
        address: String = "",
        groupLabel: String = "",
    ): Reminder {
        val id = prefs.getInt(KEY_NEXT_ID, FIRST_ID)
        val reminder = Reminder(id, threadId, who, body.take(MAX_BODY), at, fromNotification, messageId, isMms, address, groupLabel)
        val json = JSONObject()
            .put("threadId", threadId)
            .put("who", who)
            .put("body", reminder.body)
            .put("at", at)
            .put("fromNotification", fromNotification)
            .put("messageId", messageId)
            .put("isMms", isMms)
            .put("address", address)
            .put("groupLabel", groupLabel)
        prefs.edit().putString(KEY_REMINDER + id, json.toString()).putInt(KEY_NEXT_ID, id + 1).apply()
        schedule(reminder)
        return reminder
    }

    fun get(id: Int): Reminder? = try {
        prefs.getString(KEY_REMINDER + id, null)?.let { JSONObject(it) }?.let {
            Reminder(
                id, it.getLong("threadId"), it.optString("who"), it.optString("body"), it.getLong("at"), it.optBoolean("fromNotification"),
                it.optLong("messageId"), it.optBoolean("isMms"), it.optString("address"), it.optString("groupLabel"),
            )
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
     * reminder already showing for this chat goes away. Reminders set inside the chat stay. Done off the screen's
     * thread (reading the saved reminders and the notifications showing takes a moment), so the chat opens at once.
     */
    fun chatOpened(threadId: Long) {
        ensureBackgroundThread {
            try {
                all().filter { it.threadId == threadId && it.fromNotification }.forEach {
                    alarmManager().cancel(alarmIntent(it.id))
                    remove(it.id)
                }
            } catch (_: Exception) {
            }
            val manager = context.notificationManager
            try {
                manager.activeNotifications
                    .filter { it.notification.channelId == CHANNEL_ID && it.notification.extras.getLong(EXTRA_THREAD, -1L) == threadId }
                    .forEach { manager.cancel(it.id) }
            } catch (_: Exception) {
            }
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

    /**
     * A "Remind me" from a text's notification comes back as if the text just came in: it is unread again, and the
     * chat gets its usual notification (its own sound and buzz, Reply, Read it, Mark as read, and the watch's card),
     * with every text in it not read yet. Not on the main thread; [done] runs once the notification is up. False
     * (and [done] not run) when it can't: the text was deleted, the chat is quiet or in Spam, or the reminder is
     * from before the text was kept. Then the plain reminder shows instead, so it's never lost.
     */
    fun showAsNewText(reminder: Reminder, done: () -> Unit): Boolean {
        if (!reminder.fromNotification || reminder.messageId <= 0L) return false
        val threadId = reminder.threadId
        val flags = ChatFlags(context)
        // a quiet chat's texts come in without a notification: its reminder still shows, the plain way. So does one
        // from someone blocked since.
        if (flags.isMuted(threadId) || flags.isSpam(threadId)) return false
        if (reminder.address.isNotBlank() && context.blockedSender(reminder.address) == BlockedSender.BLOCKED) return false
        // the chat is open on the screen: the text is right there (nothing to show, and it isn't marked unread)
        if (OpenChat.isOpen(threadId)) {
            Handler(Looper.getMainLooper()).post { done() }
            return true
        }
        val texts = try {
            context.getMessages(threadId, includeScheduledMessages = false, limit = CardTexts.LOOK_BACK)
        } catch (_: Exception) {
            return false
        }
        // further back than the newest few: the app's own copy of it
        val inWindow = texts.firstOrNull { it.id == reminder.messageId && it.isMMS == reminder.isMms }
        val reminded = inWindow ?: try {
            context.messagesDB.getMessageWithId(reminder.messageId)?.takeIf { it.threadId == threadId && it.isMMS == reminder.isMms }
        } catch (_: Exception) {
            null
        } ?: return false
        // like it just came in: unread again (only this text; the others stay as they are)
        if (reminded.read || inWindow == null) markUnread(reminded)
        // and its chat comes back from the archive, as for any new text
        try {
            if (context.shouldUnarchive()) context.updateConversationArchivedStatus(threadId, false)
        } catch (_: Exception) {
        }
        // the chat's newest text not read yet goes last on the card, so the texts stay in order
        val newest = (texts.filter { !CardTexts.isMine(it.type) && !it.read } + reminded)
            .maxByOrNull { it.date } ?: reminded
        val isReminded = newest === reminded
        val address = if (isReminded) reminder.address.ifBlank { newest.senderPhoneNumber } else newest.senderPhoneNumber
        val who = if (isReminded) reminder.who.ifBlank { newest.senderName } else newest.senderName.ifBlank { address }
        // the words the notification showed (a voice note or file says what came); a locked or hidden chat's words
        // are kept off it all the same
        val body = if (isReminded) reminder.body.ifBlank { newest.body } else newest.body
        val group = reminder.groupLabel.ifBlank { null }
        val helper = context.notificationHelper
        val card = try {
            helper.lookUpCard(threadId, newest.id, newest.isMMS, body, address, group = group != null)
        } catch (_: Throwable) {
            null
        }
        refreshConversations()
        refreshMessages()
        Handler(Looper.getMainLooper()).post {
            try {
                // the chat is open on the screen: it's right there (no pop-up, sound or buzz)
                if (!OpenChat.isOpen(threadId)) {
                    helper.showMessageNotification(
                        messageId = newest.id,
                        isMms = newest.isMMS,
                        address = address,
                        body = body,
                        threadId = threadId,
                        // the person's photo, like a new text (none for a locked, hidden or group chat)
                        bitmap = card?.contactPhoto,
                        sender = who,
                        groupLabel = group,
                        card = card,
                    )
                }
                UnreadWidget.update(context)
            } catch (e: Throwable) {
                ReceiveProblems.note(context, "reminder-as-text", e)
                // the full notification failed: the plain reminder instead
                try {
                    show(reminder)
                } catch (_: Throwable) {
                }
            } finally {
                done()
            }
        }
        return true
    }

    /** One text unread again: on the phone, in the app's own copy, and its chat in the chat list and on the watch. */
    private fun markUnread(message: Message) {
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
        }
        try {
            val uri = if (message.isMMS) Telephony.Mms.CONTENT_URI else Telephony.Sms.CONTENT_URI
            context.contentResolver.update(uri, values, "${Telephony.Sms._ID} = ?", arrayOf(message.id.toString()))
        } catch (_: Exception) {
        }
        try {
            context.messagesDB.markUnread(message.id)
            context.conversationsDB.markUnread(message.threadId)
        } catch (_: Exception) {
        }
        WatchLink.unreadChanged(context)
    }

    /** Shows the reminder. Tapping it opens the chat. */
    fun show(reminder: Reminder) {
        // a hidden chat's reminder never says who it is from; notify() keeps a locked or hidden chat's words out
        val flags = ChatFlags(context)
        val body = if (flags.isLocked(reminder.threadId) || reminder.body.isBlank()) context.getString(R.string.reminder_open_chat) else reminder.body
        val who = if (flags.isHidden(reminder.threadId)) context.getString(R.string.hidden_chat_sender) else reminder.who
        notify(NOTIFICATION_BASE + reminder.id, reminder.threadId, context.getString(R.string.reminder_title, who), body)
    }

    /**
     * A reminder-style notification that opens the chat when tapped. Also used by "remind me if no reply".
     * It follows the same rules as a text's notification: a locked or hidden chat's words never show, the
     * pop-up banner shows only what "On pop-ups and the lock screen, show" allows and goes after about 2
     * seconds, and the lock screen gets its own copy.
     */
    fun notify(notificationId: Int, threadId: Long, title: String, body: String) {
        val manager = context.notificationManager
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH)
        manager.createNotificationChannel(channel)

        val texts = NotificationHelper(context)
        val chatFlags = ChatFlags(context)
        val isHidden = chatFlags.isHidden(threadId)
        val openTheChat = context.getString(R.string.reminder_open_chat)
        val shownBody = if (chatFlags.isLocked(threadId) || isHidden) openTheChat else body
        val open = Intent(context, ThreadActivity::class.java).putExtra(THREAD_ID, threadId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(title)
            .setContentText(shownBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shownBody))
            .setContentIntent(PendingIntent.getActivity(context, notificationId, open, flags))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setGroup(texts.bannerGroup(notificationId))
            .addExtras(android.os.Bundle().apply { putLong(EXTRA_THREAD, threadId) })
        // "Who only": the title (who it is about) and "Open the chat to see it"; "Nothing": just "Reminder"
        val nothing = context.getString(R.string.reminder_private_title)
        val bannerShows = context.config.lockScreenVisibilitySetting
        if (bannerShows != LOCK_SCREEN_SENDER_MESSAGE) {
            builder.setCustomHeadsUpContentView(texts.bannerView(bannerShows, if (isHidden) null else title, openTheChat, nothing))
        }
        // with the app lock on, it stays off the watch, like texts (the watch can't ask for the lock)
        if (context.config.isAppPasswordProtectionOn) builder.setLocalOnly(true)
        texts.setLockScreenCopy(builder, CHANNEL_ID, texts.lockScreenShows(threadId, chatFlags), title, openTheChat, nothing)
        try {
            manager.notify(notificationId, builder.build())
            texts.endBannerSoon(notificationId, builder)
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
