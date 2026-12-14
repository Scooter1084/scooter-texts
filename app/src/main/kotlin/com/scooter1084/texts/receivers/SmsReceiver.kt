package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.SimpleContact
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.getNotificationBitmap
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.insertNewSMS
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.shouldTreatAsSpam
import com.scooter1084.texts.extensions.showReceivedMessageNotification
import com.scooter1084.texts.extensions.updateConversationArchivedStatus
import com.scooter1084.texts.helpers.ReceiverUtils.isMessageFilteredOut
import com.scooter1084.texts.helpers.AutoReply
import com.scooter1084.texts.helpers.ReceiveProblems
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.models.Message

/**
 * A text arriving. As the phone's texting app, this is the only place it ever comes: if it isn't stored here,
 * it's gone. So it is stored first, before anything that could fail or take long (contacts, photos, spam
 * checks, the notification), and nothing after that can stop it or crash the app.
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
        val address = parts.last().originatingAddress.orEmpty()
        if (address.isBlank()) {
            ReceiveProblems.note(appContext, "sms-no-sender")
            return
        }
        val subject = parts.last().pseudoSubject.orEmpty()
        val status = parts.last().status
        val body = buildString { parts.forEach { append(it.messageBody.orEmpty()) } }

        // a blocked word sends the text to Spam (it's kept there, not thrown away)
        val hasBlockedWord = try {
            isMessageFilteredOut(appContext, body)
        } catch (_: Exception) {
            false
        }
        if (isBlocked(appContext, address)) return

        val date = System.currentTimeMillis()
        val threadId = appContext.getThreadId(address)
        val subscriptionId = intent.getIntExtra("subscription", -1)

        // stored first: from here on the text is safe, whatever happens next
        var newMessageId = appContext.insertNewSMS(
            address = address,
            subject = subject,
            body = body,
            date = date,
            read = 0,
            threadId = threadId,
            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
            subscriptionId = subscriptionId
        )
        if (newMessageId == 0L) {
            // the phone's message store was busy: once more, a moment later
            Thread.sleep(RETRY_MILLIS)
            newMessageId = appContext.insertNewSMS(
                address = address,
                subject = subject,
                body = body,
                date = date,
                read = 0,
                threadId = threadId,
                type = Telephony.Sms.MESSAGE_TYPE_INBOX,
                subscriptionId = subscriptionId
            )
            if (newMessageId == 0L) ReceiveProblems.note(appContext, "sms-not-stored")
        }

        try {
            afterStored(appContext, address, body, date, threadId, subscriptionId, status, hasBlockedWord, newMessageId)
        } catch (e: Throwable) {
            // the text is stored; only the extras failed. It still gets a notification.
            ReceiveProblems.note(appContext, "sms-after-stored", e)
            try {
                appContext.showReceivedMessageNotification(
                    messageId = newMessageId,
                    isMms = false,
                    address = address,
                    senderName = address,
                    body = body,
                    threadId = threadId,
                    bitmap = null
                )
                refreshMessages()
                refreshConversations()
            } catch (e2: Throwable) {
                ReceiveProblems.note(appContext, "sms-notify-fallback", e2)
            }
        }
    }

    /** Blocked numbers (and, with that setting on, numbers not in contacts) are not taken. A failed check never blocks. */
    private fun isBlocked(context: Context, address: String): Boolean = try {
        when {
            context.isNumberBlocked(address) -> true
            context.baseConfig.blockUnknownNumbers -> {
                val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
                SimpleContactsHelper(context).existsSync(address, privateCursor) == ContactLookupResult.NotFound
            }
            else -> false
        }
    } catch (e: Exception) {
        ReceiveProblems.note(context, "sms-block-check", e)
        false
    }

    private fun afterStored(
        context: Context,
        address: String,
        body: String,
        date: Long,
        threadId: Long,
        subscriptionId: Int,
        status: Int,
        hasBlockedWord: Boolean,
        newMessageId: Long,
    ) {
        val type = Telephony.Sms.MESSAGE_TYPE_INBOX
        val photoUri = try {
            SimpleContactsHelper(context).getPhotoUriFromPhoneNumber(address)
        } catch (_: Exception) {
            ""
        }
        val bitmap = try {
            context.getNotificationBitmap(photoUri)
        } catch (_: Exception) {
            null
        }

        context.getConversations(threadId).firstOrNull()?.let { conv ->
            runCatching { context.insertOrUpdateConversation(conv) }
        }

        val senderName = try {
            context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
                context.getNameFromAddress(address, it)
            }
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

        runCatching { context.messagesDB.insertOrUpdate(message) }

        if (context.shouldUnarchive()) {
            context.updateConversationArchivedStatus(threadId, false)
        }

        refreshMessages()
        refreshConversations()
        runCatching { com.scooter1084.texts.watch.WatchLink.unreadChanged(context) }
        if (context.shouldTreatAsSpam(threadId, address, senderName, body, hasBlockedWord)) {
            // spam makes no sound and shows no text, but a quiet note says something landed in Spam
            com.scooter1084.texts.helpers.SpamNotice.tell(context)
            refreshConversations()
            return
        }
        runCatching { AutoReply(context).replyIfNeeded(address, threadId, subscriptionId) }
        context.showReceivedMessageNotification(
            messageId = newMessageId,
            isMms = false,
            address = address,
            senderName = senderName,
            body = body,
            threadId = threadId,
            bitmap = bitmap
        )
    }

    companion object {
        private const val RETRY_MILLIS = 400L
    }
}
