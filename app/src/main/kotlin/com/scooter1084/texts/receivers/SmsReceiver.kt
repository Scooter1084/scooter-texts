package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.SimpleContact
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import com.scooter1084.texts.extensions.BlockedSender
import com.scooter1084.texts.extensions.blockedSender
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.findStoredSms
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getNameAndPhotoFromPhoneNumber
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.getNotificationBitmap
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.getThreadIdOfSms
import com.scooter1084.texts.extensions.insertNewSMS
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.shouldTreatAsSpam
import com.scooter1084.texts.extensions.showReceivedMessageNotification
import com.scooter1084.texts.extensions.updateConversationArchivedStatus
import com.scooter1084.texts.extensions.userHasWrittenTo
import com.scooter1084.texts.helpers.ReceiverUtils.isMessageFilteredOut
import com.scooter1084.texts.helpers.AutoReply
import com.scooter1084.texts.helpers.ReceiveNotices
import com.scooter1084.texts.helpers.ReceiveProblems
import com.scooter1084.texts.helpers.SpamFilter
import com.scooter1084.texts.helpers.SpamNotice
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.models.Message

/**
 * A text arriving. As the phone's texting app, this is the only place it ever comes: if it isn't stored here,
 * it's gone. So it is stored first, before anything that could fail or take long (contacts, photos, blocked
 * numbers, spam checks, the notification), and nothing after that can stop it or crash the app. A text from a
 * blocked number is stored too, and its chat filed into Spam. If the phone won't store it at all, it is kept
 * by the app (see [RescuedTexts]) and shown in a notification, so it can still be read.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val appContext = context.applicationContext

        ensureBackgroundThread {
            try {
                receive(appContext, intent)
            } catch (e: Throwable) {
                ReceiveProblems.note(appContext, "sms-receive", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun receive(appContext: Context, intent: Intent) {
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isNullOrEmpty()) {
            ReceiveProblems.note(appContext, "sms-empty")
            return
        }

        // this is how it has always worked, but need to revisit this.
        // A text with no sender number is kept all the same, as the phone's own texting app does: in a chat of its
        // own, under a stand-in sender. It can't be answered: the stand-in has letters in it, so Reply, an automatic
        // reply and the chat's send box are never offered for it (see isShortCodeWithLetters).
        val address = parts.last().originatingAddress.orEmpty().ifBlank {
            ReceiveProblems.note(appContext, "sms-no-sender")
            UNKNOWN_SENDER
        }
        val subject = parts.last().pseudoSubject.orEmpty()
        val status = parts.last().status
        val body = buildString { parts.forEach { append(it.messageBody.orEmpty()) } }

        val date = System.currentTimeMillis()
        // 0 when the phone can't say; it then files the text in the right chat itself (read back below)
        val threadId = appContext.getThreadId(address)
        val subscriptionId = intent.getIntExtra("subscription", -1)

        // stored first: from here on the text is safe, whatever happens next
        val newMessageId = store(appContext, address, subject, body, date, threadId, subscriptionId)
        if (newMessageId == 0L) {
            rescue(appContext, address, subject, body, date, threadId, subscriptionId)
            return
        }
        // the chat the phone really filed it in
        val storedThreadId = appContext.getThreadIdOfSms(newMessageId).takeIf { it > 0L } ?: threadId
        if (storedThreadId <= 0L) ReceiveProblems.note(appContext, "sms-no-thread")

        // set once it's decided whether, and how, the user hears about this text
        val decided = AtomicBoolean(false)
        try {
            afterStored(appContext, address, body, date, storedThreadId, subscriptionId, status, newMessageId, decided)
        } catch (e: Throwable) {
            // the text is stored; only the extras failed. It still gets a notification (unless that was already
            // dealt with, or it is one the user doesn't want to hear about: a blocked number, or a chat in Spam).
            ReceiveProblems.note(appContext, "sms-after-stored", e)
            try {
                refreshMessages()
                refreshConversations()
                val unwanted = decided.get() ||
                    (storedThreadId > 0L && appContext.chatFlags.isSpam(storedThreadId)) ||
                    appContext.blockedSender(address) == BlockedSender.BLOCKED
                if (!unwanted) {
                    appContext.showReceivedMessageNotification(
                        messageId = newMessageId,
                        isMms = false,
                        address = address,
                        senderName = address,
                        body = body,
                        threadId = storedThreadId,
                        bitmap = null
                    )
                }
            } catch (e2: Throwable) {
                ReceiveProblems.note(appContext, "sms-notify-fallback", e2)
            }
            // its row in the chat list (and the unread widget) still catch up
            if (storedThreadId > 0L) {
                try {
                    updateChatList(appContext, storedThreadId, unarchive = false)
                } catch (e3: Throwable) {
                    ReceiveProblems.note(appContext, "sms-chat-list-fallback", e3)
                }
            }
        }
    }

    /** Stores the text in the phone's message store: its new number there, or 0 when the store wouldn't take it. */
    private fun store(
        context: Context,
        address: String,
        subject: String,
        body: String,
        date: Long,
        threadId: Long,
        subscriptionId: Int,
    ): Long {
        val first = context.insertNewSMS(
            address = address,
            subject = subject,
            body = body,
            date = date,
            read = 0,
            threadId = threadId,
            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
            subscriptionId = subscriptionId
        )
        if (first != 0L) return first
        // the phone's message store was busy: once more, a moment later (unless the first try worked after all)
        Thread.sleep(RETRY_MILLIS)
        val landed = context.findStoredSms(address, date, body)
        if (landed != 0L) return landed
        val second = context.insertNewSMS(
            address = address,
            subject = subject,
            body = body,
            date = date,
            read = 0,
            threadId = threadId,
            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
            subscriptionId = subscriptionId
        )
        if (second != 0L) return second
        return context.findStoredSms(address, date, body)
    }

    /** The phone wouldn't store the text: the app keeps it to store later, and shows it now so it can be read. */
    private fun rescue(
        context: Context,
        address: String,
        subject: String,
        body: String,
        date: Long,
        threadId: Long,
        subscriptionId: Int,
    ) {
        ReceiveProblems.note(context, "sms-not-stored")
        if (!RescuedTexts.keep(context, address, subject, body, date, subscriptionId)) {
            ReceiveProblems.note(context, "sms-rescue-not-kept")
        }
        try {
            val blocked = context.blockedSender(address)
            // a number the user blocked: kept for later all the same, but never a notification
            if (blocked == BlockedSender.BLOCKED) return
            val senderName = try {
                context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
                    context.getNameFromAddress(address, it)
                }
            } catch (_: Exception) {
                address
            }
            val flags = context.chatFlags
            // The same checks as for a text that was stored (see afterStored and shouldTreatAsSpam), only without
            // filing its chat anywhere: the text isn't in it yet. One that would be kept out of sight (a number not
            // in contacts with that setting on, or one for Spam) shows neither who it is from nor its words.
            val written = context.userHasWrittenTo(threadId)
            val known = senderName != address || written == true
            val inSpam = threadId > 0L && flags.isSpam(threadId) && (!known || flags.isSpamByUser(threadId))
            val hasBlockedWord = try {
                isMessageFilteredOut(context, body)
            } catch (_: Exception) {
                false
            }
            val looksLikeSpam = !known && written != null &&
                (hasBlockedWord || (context.config.filterSpam && SpamFilter.looksLikeSpam(body, senderIsContact = false, userHasTextedThem = false)))
            val filedAway = (blocked == BlockedSender.UNKNOWN && written != true) || inSpam || looksLikeSpam
            val quiet = filedAway || (threadId > 0L && flags.isMuted(threadId))
            // the privacy settings, and a locked or hidden chat, are applied there, as for a text's usual notification
            ReceiveNotices.textNotSaved(
                context = context,
                id = ReceiveNotices.rescuedTextId(date, address),
                threadId = threadId,
                address = address,
                sender = senderName,
                body = body,
                filedAway = filedAway,
                quiet = quiet,
            )
        } catch (e: Throwable) {
            ReceiveProblems.note(context, "sms-rescue-notify", e)
        }
    }

    private fun afterStored(
        context: Context,
        address: String,
        body: String,
        date: Long,
        threadId: Long,
        subscriptionId: Int,
        status: Int,
        newMessageId: Long,
        decided: AtomicBoolean,
    ) {
        val type = Telephony.Sms.MESSAGE_TYPE_INBOX

        // a blocked number, or (with that setting on) one not in contacts the user has never written to: the text is
        // kept and its chat goes to Spam, before the chat list is updated (so it shows there, not in the main list)
        val blocked = context.blockedSender(address)
        val filedAway = when (blocked) {
            BlockedSender.BLOCKED -> true
            BlockedSender.UNKNOWN -> context.userHasWrittenTo(threadId) != true
            BlockedSender.NONE -> false
        }
        if (filedAway && threadId > 0L) {
            try {
                context.chatFlags.setSpamAutomatically(threadId)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "sms-spam-flag", e)
            }
        }

        // the same contact look-up as the name's just below, asked of the phone once for both
        val photoUri = try {
            context.getNameAndPhotoFromPhoneNumber(address).photoUri ?: ""
        } catch (_: Exception) {
            ""
        }
        val bitmap = if (filedAway) {
            null
        } else {
            try {
                context.getNotificationBitmap(photoUri)
            } catch (_: Exception) {
                null
            }
        }

        // (the chat list's row is brought up to date after the notification: see updateChatList)
        val senderName = try {
            // the privately stored contacts are only looked at when the phone's contacts have no name
            context.getNameFromAddress(address)
        } catch (_: Exception) {
            address
        }

        val participant = SimpleContact(
            rawId = 0,
            contactId = 0,
            name = senderName,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(PhoneNumber(value = address, type = 0, label = "", normalizedNumber = address)),
            birthdays = ArrayList(),
            anniversaries = ArrayList()
        )

        val message = Message(
            id = newMessageId,
            body = body,
            type = type,
            status = status,
            participants = arrayListOf(participant),
            date = (date / 1000).toInt(),
            read = false,
            threadId = threadId,
            isMMS = false,
            attachment = null,
            senderPhoneNumber = address,
            senderName = senderName,
            senderPhotoUri = photoUri,
            subscriptionId = subscriptionId
        )

        // the app's own copy, which an opening chat shows first: always before the notification is tapped
        runCatching { context.messagesDB.insertOrUpdate(message) }

        if (filedAway) {
            decided.set(true)
            if (blocked == BlockedSender.BLOCKED) {
                // the user blocked them: no notification, not even the quiet Spam note
                ReceiveProblems.note(context, "sms-blocked")
            } else {
                // not in contacts: only the quiet note that something landed in Spam
                ReceiveProblems.note(context, "sms-blocked-unknown")
                runCatching { SpamNotice.tell(context) }
            }
            // its chat shows in Spam (it was put there above, before its row is brought up to date)
            updateChatList(context, threadId, unarchive = false)
            return
        }

        // a blocked word sends a stranger's text to Spam (it's kept there, not thrown away)
        val hasBlockedWord = try {
            isMessageFilteredOut(context, body)
        } catch (_: Exception) {
            false
        }
        val isSpam = context.shouldTreatAsSpam(threadId, address, senderName, body, hasBlockedWord)

        if (isSpam) {
            decided.set(true)
            // spam makes no sound and shows no text, but a quiet note says something landed in Spam
            runCatching { SpamNotice.tell(context) }
            updateChatList(context, threadId, unarchive = true)
            return
        }

        // the notification first; the chat list, the open chat, the watch and an automatic reply after it
        decided.set(true)
        context.showReceivedMessageNotification(
            messageId = newMessageId,
            isMms = false,
            address = address,
            senderName = senderName,
            body = body,
            threadId = threadId,
            bitmap = bitmap
        )
        updateChatList(context, threadId, unarchive = true)
        runCatching { AutoReply(context).replyIfNeeded(address, threadId, subscriptionId) }
    }

    /**
     * After the notification (or the decision that there is none): the open chat redrawn, the chat's row in the chat
     * list, the chat taken out of the archive (with that setting on), the chat list redrawn, and the watch and unread
     * widget told. Each step on its own, so one that fails doesn't stop the others.
     */
    private fun updateChatList(context: Context, threadId: Long, unarchive: Boolean) {
        // the chat, if open, doesn't need the chat list's row: it starts reading the new text straight away
        runCatching { refreshMessages() }
        try {
            context.getConversations(threadId).firstOrNull()?.let { conv ->
                context.insertOrUpdateConversation(conv)
            }
        } catch (e: Exception) {
            ReceiveProblems.note(context, "sms-chat-list", e)
        }
        if (unarchive) {
            try {
                if (context.shouldUnarchive()) context.updateConversationArchivedStatus(threadId, false)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "sms-unarchive", e)
            }
        }
        runCatching { refreshConversations() }
        runCatching { com.scooter1084.texts.watch.WatchLink.unreadChanged(context) }
    }

    companion object {
        private const val RETRY_MILLIS = 400L

        /**
         * Who a text with no sender number is stored as (Android's own texting app did the same). Never a number, so
         * nothing is ever sent to it.
         */
        const val UNKNOWN_SENDER = "Unknown sender"
    }
}

/**
 * Texts the phone's message store wouldn't take when they arrived. Kept here (on the phone only, in the app's own
 * storage) until it does: each time the app starts it tries again, and each text it stores leaves the list.
 */
object RescuedTexts {
    private const val PREFS = "rescued_texts"
    private const val KEY = "texts"
    private const val KEY_UNREADABLE = "texts_unreadable_"
    private val LOCK = Any()

    /** Keeps a text to store later. False only when even that failed. */
    fun keep(context: Context, address: String, subject: String, body: String, date: Long, subscriptionId: Int): Boolean {
        return try {
            synchronized(LOCK) {
                val list = load(context)
                list.put(
                    JSONObject()
                        .put("a", address)
                        .put("s", subject)
                        .put("b", body)
                        .put("d", date)
                        .put("sub", subscriptionId)
                )
                save(context, list)
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Tries to store the kept texts again; each one stored leaves the list. Only on a background thread. */
    fun retry(context: Context) {
        val app = context.applicationContext
        var stored = 0
        synchronized(LOCK) {
            val list = try {
                load(app)
            } catch (_: Exception) {
                return
            }
            if (list.length() == 0) return
            val left = JSONArray()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val address = item.optString("a")
                if (address.isBlank()) continue
                val subject = item.optString("s")
                val body = item.optString("b")
                val date = item.optLong("d", System.currentTimeMillis())
                val subscriptionId = item.optInt("sub", -1)
                val id = try {
                    // a try that seemed to fail may have worked: never stored twice
                    val already = app.findStoredSms(address, date, body)
                    if (already != 0L) {
                        already
                    } else {
                        app.insertNewSMS(
                            address = address,
                            subject = subject,
                            body = body,
                            date = date,
                            read = 0,
                            threadId = app.getThreadId(address),
                            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
                            subscriptionId = subscriptionId
                        )
                    }
                } catch (_: Exception) {
                    0L
                }
                if (id == 0L) {
                    left.put(item)
                    continue
                }
                stored++
                // it is in its chat now, as an unread text: the "not saved yet" notification is done
                ReceiveNotices.cancel(app, ReceiveNotices.rescuedTextId(date, address))
                try {
                    val threadId = app.getThreadIdOfSms(id)
                    if (threadId > 0L) {
                        // a blocked or unknown number's text goes to Spam, as when it first arrived; otherwise it
                        // would be stored but hidden (blocked chats only show in Spam)
                        val blocked = app.blockedSender(address)
                        val toSpam = blocked == BlockedSender.BLOCKED ||
                            (blocked == BlockedSender.UNKNOWN && app.userHasWrittenTo(threadId) != true)
                        if (toSpam) app.chatFlags.setSpamAutomatically(threadId)
                        app.getConversations(threadId).firstOrNull()?.let { app.insertOrUpdateConversation(it) }
                    }
                } catch (_: Exception) {
                }
            }
            if (!save(app, left)) ReceiveProblems.note(app, "sms-rescue-save")
        }
        if (stored > 0) {
            ReceiveProblems.note(app, "sms-rescued")
            refreshMessages()
            refreshConversations()
        }
    }

    private fun load(context: Context): JSONArray {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null) ?: return JSONArray()
        return try {
            JSONArray(raw)
        } catch (_: Exception) {
            // never thrown away: put aside as it is, and a new list started
            prefs.edit().putString(KEY_UNREADABLE + System.currentTimeMillis(), raw).commit()
            JSONArray()
        }
    }

    /** Written out straight away (not later in the background), so a crash right after can't lose it. */
    private fun save(context: Context, list: JSONArray): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = prefs.edit()
        if (list.length() == 0) edit.remove(KEY) else edit.putString(KEY, list.toString())
        return edit.commit()
    }
}
