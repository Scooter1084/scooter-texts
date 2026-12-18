package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.deleteScheduledMessage
import com.scooter1084.texts.extensions.getAddresses
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.helpers.LateScheduledText
import com.scooter1084.texts.helpers.SCHEDULED_MESSAGE_ID
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.ScheduledSends
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.scheduleMessage
import com.scooter1084.texts.messaging.sendMessageForOutcome
import com.scooter1084.texts.models.Message
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.minutes

class ScheduledMessageReceiver : BroadcastReceiver() {
    private companion object {
        const val SEND_WAIT_SECONDS = 30L
        /** An alarm this much before the text's time is an old one (its time was changed): it isn't sent yet. */
        const val EARLY_LIMIT_MILLIS = 60_000L
        const val NOBODY_YET = 0
        const val RECEIVER_FINISHES = 1
        const val SEND_FINISHES = 2
    }

    override fun onReceive(context: Context, intent: Intent) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakelock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "simple.messenger:scheduled.message.receiver"
        )
        wakelock.acquire(1.minutes.inWholeMilliseconds)

        val pendingResult = goAsync()
        ensureBackgroundThread {
            try {
                handleIntent(context, intent)
            } catch (_: Throwable) {
                // never takes the app down: a text still claimed is looked at again when the app starts
            } finally {
                try {
                    if (wakelock.isHeld) wakelock.release()
                } catch (_: Exception) {
                }

                pendingResult.finish()
            }
        }
    }

    private fun handleIntent(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        val messageId = intent.getLongExtra(SCHEDULED_MESSAGE_ID, 0L)
        // Claimed before anything else, in one step: the same text's alarm set again when the app starts (its own
        // alarm may be what started the app), or Send now in the chat, can't send it a second time meanwhile.
        // (Held by the chat screen while a change to it is saved, it is left alone here: the screen sets it to go
        // again at its time once the change is saved.)
        if (!ScheduledSends.claim(context, messageId)) return
        var release = true
        var notYet: Message? = null
        try {
            val message = scheduledMessage(context, threadId, messageId)
            if (message != null && message.millis() - System.currentTimeMillis() > EARLY_LIMIT_MILLIS) {
                // changed to a later time just as its old alarm went off: it goes at its new time, not now
                notYet = message
            } else {
                release = sendIt(context, threadId, messageId)
            }
        } finally {
            if (release) ScheduledSends.release(context, messageId)
        }
        // set again once let go (a held text's alarm isn't set)
        notYet?.let { context.scheduleMessage(it) }
    }

    /**
     * Sends the scheduled text. False when it may have gone but its scheduled copy is still there: then it stays
     * claimed, so it is never sent again by itself (the user is asked to check the chat the next time the app starts).
     */
    private fun sendIt(context: Context, threadId: Long, messageId: Long): Boolean {
        val message = scheduledMessage(context, threadId, messageId) ?: return true // already sent, or deleted

        if (LateScheduledText.isTooLate(message)) {
            // the phone was off or asleep when it was due: keep it in the chat and tell the user
            LateScheduledText.tell(context, message)
            refreshMessages()
            return true
        }

        val addresses = message.participants.getAddresses()
        val attachments = message.attachment?.attachments ?: emptyList()

        // The scheduled copy is only removed after the text was really handed over for sending.
        // If sending fails it stays in the chat as a scheduled text, where it can be sent again.
        val finished = CountDownLatch(1)
        val outcome = AtomicReference(SendOutcome.FAILED)
        // who finishes up after the send: this receiver (it waited) or the send itself (it came after the wait)
        val finisher = AtomicInteger(NOBODY_YET)
        Handler(Looper.getMainLooper()).post {
            try {
                outcome.set(context.sendMessageForOutcome(message.body, addresses, message.subscriptionId, attachments))
            } catch (e: Throwable) {
                context.showErrorToast(e.localizedMessage ?: context.getString(org.fossify.commons.R.string.unknown_error_occurred))
            } finally {
                finished.countDown()
                if (!finisher.compareAndSet(NOBODY_YET, RECEIVER_FINISHES)) {
                    // the receiver stopped waiting: finish up here, so the text isn't left claimed (and stuck)
                    ensureBackgroundThread {
                        try {
                            if (afterSend(context, message, threadId, messageId, outcome.get())) {
                                ScheduledSends.release(context, messageId)
                            }
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
        val inTime = try {
            finished.await(SEND_WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            false
        }
        if (!inTime && finisher.compareAndSet(NOBODY_YET, SEND_FINISHES)) {
            // still being handed over: it may yet go, so it must not be sent again by itself (the send finishes up)
            refreshMessages()
            return false
        }
        return afterSend(context, message, threadId, messageId, outcome.get())
    }

    /** After the send: removes the scheduled copy when it went, or tells the user when it didn't. True to release it. */
    private fun afterSend(context: Context, message: Message, threadId: Long, messageId: Long, outcome: SendOutcome): Boolean {
        if (outcome == SendOutcome.HANDED_OFF) {
            // delete temporary conversation and message as it's already persisted to the telephony db now
            context.deleteScheduledMessage(messageId)
            try {
                context.conversationsDB.deleteThreadId(messageId)
            } catch (_: Exception) {
            }
            refreshConversations()
            refreshMessages()
            // its scheduled copy couldn't be removed: it stays claimed, so it can't be sent a second time
            return scheduledMessage(context, threadId, messageId) == null
        }

        // not handed over: it stays in the chat as a scheduled text, and the user is told
        try {
            val who = message.participants.joinToString {
                it.name.ifEmpty { it.phoneNumbers.firstOrNull()?.normalizedNumber.orEmpty() }
            }
            context.notificationHelper.showSendingFailedNotification(who, message.threadId)
        } catch (_: Throwable) {
        }
        refreshMessages()
        return true
    }

    /** The scheduled text, or null when it isn't there (any more). */
    private fun scheduledMessage(context: Context, threadId: Long, messageId: Long): Message? {
        val found: Message? = try {
            // by its own id: it still goes out after moving from a new chat's stand-in thread to the real one
            context.messagesDB.getScheduledMessageWithId(messageId)
        } catch (_: Exception) {
            null
        }
        return found
    }
}
