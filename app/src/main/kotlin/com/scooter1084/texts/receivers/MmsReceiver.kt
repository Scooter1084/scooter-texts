package com.scooter1084.texts.receivers

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import com.android.mms.transaction.DownloadManager
import com.bumptech.glide.Glide
import com.google.android.mms.pdu_alt.PduHeaders
import com.klinker.android.send_message.MmsReceivedReceiver
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.BlockedSender
import com.scooter1084.texts.extensions.blockedSender
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getMMS
import com.scooter1084.texts.extensions.getLatestMMS
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.isInContacts
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.extensions.shouldTreatAsSpam
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getThreadParticipants
import com.scooter1084.texts.helpers.GroupNames
import com.scooter1084.texts.helpers.MmsRepeats
import com.scooter1084.texts.extensions.showReceivedMessageNotification
import com.scooter1084.texts.extensions.userHasWrittenTo
import com.scooter1084.texts.helpers.AutoReply
import com.scooter1084.texts.extensions.updateConversationArchivedStatus
import com.scooter1084.texts.helpers.ReceiverUtils.isMessageFilteredOut
import com.scooter1084.texts.helpers.ReceiveNotices
import com.scooter1084.texts.helpers.ReceiveProblems
import com.scooter1084.texts.helpers.SpamNotice
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.models.Message
import java.util.concurrent.atomic.AtomicBoolean

/** How big the notification's copy of a received picture is, at most, on its longest side. */
private const val NOTIFICATION_PICTURE_PX = 1080

/** What a notification says for a text with no words, by the kind of thing that came ([mimetype]). */
private fun standInWords(context: Context, mimetype: String?): String {
    val type = mimetype.orEmpty().lowercase()
    return context.getString(
        when {
            type.startsWith("image/") -> R.string.picture_text_words
            type.startsWith("video/") -> R.string.video_text_words
            type.startsWith("audio/") -> R.string.notification_voice_words
            type.contains("vcard") -> R.string.notification_contact_words
            else -> R.string.notification_file_words
        }
    )
}

class MmsReceiver : MmsReceivedReceiver() {

    // Never "blocked" here: the picture-text library throws a blocked text away before it is stored. A blocked
    // number, a number not in contacts (with that setting on) and a blocked word are dealt with once the text is
    // stored (handleMmsMessage): its chat goes to Spam, like a text's. Nothing is lost.
    // the library passes nothing (null) for an empty or unreadable download: never a crash
    override fun isAddressBlocked(context: Context, address: String?): Boolean = false

    override fun isContentBlocked(context: Context, content: String?): Boolean = false

    // The picture text is already stored by the time this runs; a problem here must not crash the app
    // (that would also stop the next text's notification).
    override fun onMessageReceived(context: Context, messageUri: Uri?) {
        val app = context.applicationContext
        try {
            val mms = if (messageUri != null) {
                app.getMMS(messageUri)
            } else {
                app.getLatestMMS()
            }
            if (mms == null) {
                ReceiveProblems.note(app, "mms-not-found")
                refreshMessages()
                refreshConversations()
                // it is stored, but its details couldn't be read: a plain notification all the same
                ReceiveNotices.newPictureText(app)
                return
            }

            // the library leaves the phone company's download notice behind (it goes now), and a text downloaded
            // a second time is stored again: a copy of a text already in the chat is deleted, and nobody is told
            if (MmsRepeats.afterStored(app, mms.id)) {
                ReceiveProblems.note(app, "mms-repeat-dropped")
                refreshMessages()
                refreshConversations()
                return
            }

            val address = mms.getSender()?.phoneNumbers?.firstOrNull()?.normalizedNumber ?: mms.senderPhoneNumber
            val size = app.resources.getDimension(R.dimen.notification_large_icon_size).toInt()
            ensureBackgroundThread {
                // set once it's decided whether, and how, the user hears about this text
                val decided = AtomicBoolean(false)
                try {
                    handleMmsMessage(app, mms, size, address, decided)
                } catch (e: Throwable) {
                    ReceiveProblems.note(app, "mms-after-stored", e)
                    if (!decided.get()) notifyPlainly(app, mms, address)
                    // its row in the chat list (and the unread widget) still catch up; this also redraws the open
                    // chat and the chat list
                    try {
                        updateChatList(app, mms.threadId, unarchive = false)
                    } catch (e2: Throwable) {
                        ReceiveProblems.note(app, "mms-chat-list-fallback", e2)
                        runCatching { refreshMessages() }
                        runCatching { refreshConversations() }
                    }
                }
            }
        } catch (e: Throwable) {
            ReceiveProblems.note(app, "mms-receive", e)
            try {
                ReceiveNotices.newPictureText(app)
            } catch (_: Throwable) {
            }
        }
    }

    override fun onError(context: Context, error: String) {
        // usually mobile data: a picture or group text needs it to download, even on Wi-Fi. The error's own
        // words are not kept (they can hold a web address). It waits in the phone's message store; opening the
        // app asks for it again (MmsDownloads).
        val app = context.applicationContext
        try {
            ReceiveProblems.note(app, "mms-download-failed")
            ReceiveNotices.pictureTextNotDownloaded(app)
        } catch (e: Throwable) {
            ReceiveProblems.note(app, "mms-download-failed-notice", e)
        }
    }

    /** A group's own name when the user gave it one, else everyone's first names ("Jane, Bob, Aunt Sue"). */
    private fun groupLabelOf(context: Context, threadId: Long, mms: Message): String? {
        val ownName = context.conversationsDB.getConversationWithThreadId(threadId)?.takeIf { it.usesCustomTitle }?.title
        if (!ownName.isNullOrBlank()) return ownName
        val people = runCatching { context.getThreadParticipants(threadId, null) }.getOrNull()?.takeIf { it.size > 1 }
            ?: mms.participants
        return GroupNames.label(people.map { it.name }).takeIf { it.isNotBlank() }
    }

    private fun handleMmsMessage(
        context: Context,
        mms: Message,
        size: Int,
        address: String,
        decided: AtomicBoolean,
    ) {
        val threadId = mms.threadId
        val isGroup = mms.participants.size > 1

        // a blocked number, or (with that setting on) one not in contacts: the text is kept and its chat goes to
        // Spam, before the chat list is updated (so it shows there, not in the main list). A group text from a
        // stranger stays where it is when the user knows someone else in that chat.
        val blocked = context.blockedSender(address)
        val filedAway = when (blocked) {
            BlockedSender.BLOCKED -> true
            BlockedSender.UNKNOWN -> !knowsSomeoneThere(context, mms)
            BlockedSender.NONE -> false
        }
        if (filedAway && threadId > 0L) {
            try {
                context.chatFlags.setSpamAutomatically(threadId)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "mms-spam-flag", e)
            }
        }

        // the app's own copy, which an opening chat shows first (as for a text): always before the notification is
        // tapped. (The chat list's row is brought up to date after the notification: see updateChatList.)
        try {
            context.messagesDB.insertOrUpdate(mms)
        } catch (e: Exception) {
            ReceiveProblems.note(context, "mms-own-copy", e)
        }

        if (filedAway) {
            decided.set(true)
            if (blocked == BlockedSender.BLOCKED) {
                // the user blocked them: no notification, not even the quiet Spam note
                ReceiveProblems.note(context, "mms-blocked")
            } else {
                // not in contacts: only the quiet note that something landed in Spam
                ReceiveProblems.note(context, "mms-blocked-unknown")
                runCatching { SpamNotice.tell(context) }
            }
            // its chat shows in Spam (it was put there above, before its row is brought up to date)
            updateChatList(context, threadId, unarchive = false)
            return
        }

        val senderName = try {
            // the privately stored contacts are only looked at when the phone's contacts have no name
            context.getNameFromAddress(address)
        } catch (_: Exception) {
            address
        }

        // like a text: a blocked word or junk from a stranger sends it to Spam (kept there, not thrown away). A
        // group with someone the user knows in it is never guessed to be spam (only a blocked word, or the user's own choice,
        // puts it there).
        val hasBlockedWord = try {
            isMessageFilteredOut(context, mms.body)
        } catch (_: Exception) {
            false
        }
        val knownGroup = isGroup && !hasBlockedWord && !context.chatFlags.isSpam(threadId) && knowsSomeoneThere(context, mms)
        val isSpam = !knownGroup && context.shouldTreatAsSpam(threadId, address, senderName, mms.body, hasBlockedWord)
        if (isSpam) {
            decided.set(true)
            // spam makes no sound and shows no text, but a quiet note says something landed in Spam
            runCatching { SpamNotice.tell(context) }
            updateChatList(context, threadId, unarchive = false)
            return
        }

        // the chat open on the screen shows it now, without waiting for the notification's pictures below
        if (com.scooter1084.texts.helpers.OpenChat.isOpen(threadId)) runCatching { refreshMessages() }

        val glideBitmap = try {
            Glide.with(context)
                .asBitmap()
                .load(mms.attachment!!.attachments.first().getUri())
                .centerCrop()
                .into(size, size)
                .get()
        } catch (e: Exception) {
            null
        }
        // the first picture (or a still from the first video), screen-sized and uncut, so the notification
        // can show it small and, opened up, big (and the watch too). Glide takes the still from a video.
        val media = mms.attachment?.attachments.orEmpty().filter {
            it.mimetype.startsWith("image/") || it.mimetype.startsWith("video/")
        }
        try {
            val shown = media.firstOrNull()
            if (shown != null) {
                val big = Glide.with(context)
                    .asBitmap()
                    .load(shown.getUri())
                    .fitCenter()
                    .into(NOTIFICATION_PICTURE_PX, NOTIFICATION_PICTURE_PX)
                    .get()
                com.scooter1084.texts.helpers.NotificationPictures.save(
                    context, mms.id, big, isVideo = shown.mimetype.startsWith("video/"), more = media.size - 1
                )
            }
        } catch (_: Exception) {
        }

        // a text with no words and no picture to show (a voice note, a contact, a file, or a picture that couldn't
        // be copied): the notification says what came, never an empty line
        val notifyBody = mms.body.ifBlank {
            if (com.scooter1084.texts.helpers.NotificationPictures.find(context, mms.id) != null) {
                ""
            } else {
                standInWords(context, mms.attachment?.attachments?.firstOrNull()?.mimetype)
            }
        }

        // a group text's notification names the group (its own name, or everyone's first names)
        val groupLabel = if (isGroup) runCatching { groupLabelOf(context, threadId, mms) }.getOrNull() else null

        // the notification first; the chat list, the open chat, the watch and an automatic reply after it
        decided.set(true)
        context.showReceivedMessageNotification(
            messageId = mms.id,
            isMms = true,
            address = address,
            senderName = senderName,
            body = notifyBody,
            threadId = threadId,
            bitmap = glideBitmap,
            groupLabel = groupLabel,
        )
        updateChatList(context, threadId, unarchive = true)

        if (mms.participants.size == 1) {
            // a picture text from one person; group chats never get the automatic reply
            runCatching { AutoReply(context).replyIfNeeded(address, threadId, null) }
        }
    }

    /**
     * After the notification (or the decision that there is none): the open chat redrawn, the chat's row in the chat
     * list, the chat taken out of the archive (with that setting on, and only when the user is told about the text), the
     * chat list redrawn, and the watch and unread widget told. Each step on its own, so one that fails doesn't stop
     * the others.
     */
    private fun updateChatList(context: Context, threadId: Long, unarchive: Boolean) {
        // the chat, if open, doesn't need the chat list's row: it starts reading the new text straight away
        runCatching { refreshMessages() }
        try {
            context.getConversations(threadId).firstOrNull()?.let { context.insertOrUpdateConversation(it) }
        } catch (e: Exception) {
            ReceiveProblems.note(context, "mms-chat-list", e)
        }
        if (unarchive) {
            try {
                if (context.shouldUnarchive()) context.updateConversationArchivedStatus(threadId, false)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "mms-unarchive", e)
            }
        }
        runCatching { refreshConversations() }
        runCatching { com.scooter1084.texts.watch.WatchLink.unreadChanged(context) }
    }

    /** Whether the user knows anyone in this chat: the user has written there, or someone in it is in the user's contacts. */
    private fun knowsSomeoneThere(context: Context, mms: Message): Boolean {
        if (context.userHasWrittenTo(mms.threadId) == true) return true
        return mms.participants.any { person ->
            person.phoneNumbers.any { phone ->
                val number = phone.normalizedNumber.ifBlank { phone.value }
                number.isNotBlank() && context.isInContacts(number)
            }
        }
    }

    /** The simplest notification, when the usual handling failed before deciding: so a picture text never arrives unseen. */
    private fun notifyPlainly(context: Context, mms: Message, address: String) {
        try {
            val threadId = mms.threadId
            if (threadId > 0L && context.chatFlags.isSpam(threadId)) return
            if (context.blockedSender(address) == BlockedSender.BLOCKED) return
            val sender = try {
                context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
                    context.getNameFromAddress(address, it)
                }
            } catch (_: Exception) {
                address
            }
            val body = mms.body.ifBlank { context.getString(R.string.new_picture_text_title) }
            context.notificationHelper.showPlainMessageNotification(threadId, sender, body)
        } catch (e: Throwable) {
            ReceiveProblems.note(context, "mms-notify-fallback", e)
            try {
                ReceiveNotices.newPictureText(context)
            } catch (_: Throwable) {
            }
        }
    }
}

/**
 * Picture and group texts that couldn't download (mobile data off, no signal) wait in the phone's message store
 * as a download notice from the phone company. Asking again downloads them the same way as when they first
 * arrived; once one is in, its notice goes away by itself.
 */
object MmsDownloads {
    private const val PREFS = "mms_download_retry"
    private const val KEY_LAST = "last_try"
    private const val KEY_TRIES = "tries_"

    /** Younger than this, its first download may still be under way. */
    private const val MIN_AGE_SECONDS = 2 * 60L

    /** Older than this, the phone company has most likely let it go. */
    private const val MAX_AGE_SECONDS = 7 * 24 * 60 * 60L

    /** Tries made by themselves (as the app starts) for each one; opening the app always tries again. */
    private const val MAX_AUTO_TRIES = 10

    /** Not more often than this, so going in and out of the app doesn't keep asking. */
    private const val MIN_GAP_MILLIS = 60 * 1000L

    private class Waiting(val id: Long, val location: String, val transactionId: String, val subscriptionId: Int, val dateSeconds: Long)

    private val LOCK = Any()

    /**
     * Asks again for the picture and group texts still waiting to download. [byUser]: the app was opened (else
     * it's the app starting). One at a time, so the same one is never asked for twice. Background thread only.
     */
    fun retryWaiting(context: Context, byUser: Boolean) = synchronized(LOCK) {
        retry(context.applicationContext, byUser)
    }

    private fun retry(app: Context, byUser: Boolean) {
        // first, once: the second copies an earlier version made here are deleted, and the leftover notices with them
        try {
            MmsRepeats.cleanUpOnce(app)
        } catch (e: Exception) {
            ReceiveProblems.note(app, "mms-repeats-clean-up", e)
        }
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastKey = KEY_LAST + if (byUser) "_open" else "_start"
        val last = prefs.getLong(lastKey, 0L)
        if (now >= last && now - last < MIN_GAP_MILLIS) return
        prefs.edit().putLong(lastKey, now).apply()

        val waiting = ArrayList<Waiting>()
        try {
            val projection = arrayOf(Mms._ID, Mms.CONTENT_LOCATION, Mms.TRANSACTION_ID, Mms.SUBSCRIPTION_ID, Mms.DATE)
            val selection = "${Mms.MESSAGE_TYPE} = ? AND ${Mms.MESSAGE_BOX} = ?"
            val args = arrayOf(PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND.toString(), Mms.MESSAGE_BOX_INBOX.toString())
            app.contentResolver.query(Mms.CONTENT_URI, projection, selection, args, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndex(Mms._ID)
                val locationColumn = cursor.getColumnIndex(Mms.CONTENT_LOCATION)
                val transactionColumn = cursor.getColumnIndex(Mms.TRANSACTION_ID)
                val subscriptionColumn = cursor.getColumnIndex(Mms.SUBSCRIPTION_ID)
                val dateColumn = cursor.getColumnIndex(Mms.DATE)
                if (idColumn < 0 || locationColumn < 0 || transactionColumn < 0 || dateColumn < 0) return@use
                while (cursor.moveToNext()) {
                    val location = cursor.getString(locationColumn)
                    val transactionId = cursor.getString(transactionColumn)
                    // without both, the download (and taking the notice away after it) can't work
                    if (location.isNullOrBlank() || transactionId.isNullOrBlank()) continue
                    waiting += Waiting(
                        id = cursor.getLong(idColumn),
                        location = location,
                        transactionId = transactionId,
                        subscriptionId = if (subscriptionColumn >= 0) cursor.getInt(subscriptionColumn) else -1,
                        dateSeconds = cursor.getLong(dateColumn)
                    )
                }
            }
        } catch (e: Exception) {
            ReceiveProblems.note(app, "mms-retry-read", e)
            return
        }

        // the tries of ones no longer waiting (downloaded, or gone) are forgotten
        try {
            val waitingKeys = waiting.map { KEY_TRIES + it.id }.toSet()
            val stale = prefs.all.keys.filter { it.startsWith(KEY_TRIES) && it !in waitingKeys }
            if (stale.isNotEmpty()) {
                val edit = prefs.edit()
                stale.forEach { edit.remove(it) }
                edit.apply()
            }
        } catch (_: Exception) {
        }

        val nowSeconds = now / 1000L
        var asked = 0
        for (item in waiting) {
            val age = nowSeconds - item.dateSeconds
            if (age < MIN_AGE_SECONDS || age > MAX_AGE_SECONDS) continue
            // a notice whose text is already stored (the picture-text library leaves them behind) is not a text
            // still waiting: asking again would store it a second time. The notice goes instead.
            when (MmsRepeats.alreadyStored(app, item.location, item.transactionId)) {
                true -> {
                    MmsRepeats.forgetNotices(app, item.location)
                    continue
                }
                // the phone's store couldn't be read: the notice stays as it is, and is asked for another time
                null -> continue
                false -> Unit
            }
            val triesKey = KEY_TRIES + item.id
            val tries = prefs.getInt(triesKey, 0)
            if (!byUser && tries >= MAX_AUTO_TRIES) continue
            prefs.edit().putInt(triesKey, tries + 1).apply()
            try {
                // the picture-text library's own download, as for one that just arrived (it skips one already
                // being downloaded); the result comes to MmsReceiver as usual
                DownloadManager.getInstance().downloadMultimediaMessage(
                    app,
                    item.location,
                    item.transactionId,
                    ContentUris.withAppendedId(Mms.CONTENT_URI, item.id),
                    false,
                    item.subscriptionId
                )
                asked++
            } catch (e: Exception) {
                ReceiveProblems.note(app, "mms-retry", e)
            }
        }
        if (asked > 0) ReceiveProblems.note(app, if (byUser) "mms-retry-asked-open" else "mms-retry-asked-start")
    }
}
