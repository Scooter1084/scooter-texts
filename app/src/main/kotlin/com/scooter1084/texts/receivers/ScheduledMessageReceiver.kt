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
import com.scooter1084.texts.helpers.LateScheduledText
import com.scooter1084.texts.helpers.SCHEDULED_MESSAGE_ID
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.sendMessageCompat
import kotlin.time.Duration.Companion.minutes

class ScheduledMessageReceiver : BroadcastReceiver() {
    private companion object {
        const val SEND_WAIT_SECONDS = 30L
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
        val messageId = intent.getLongExtra(SCHEDULED_MESSAGE_ID, 0L)
        val message = try {
            // found by its own id, so it still goes out after moving from a new chat's stand-in thread to the real one
            context.messagesDB.getScheduledMessageWithId(messageId)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } ?: return

        if (LateScheduledText.isTooLate(message)) {
            // the phone was off or asleep when it was due: keep it in the chat and tell the user
            LateScheduledText.tell(context, message)
            refreshMessages()
            return
        }

        val addresses = message.participants.getAddresses()
        val attachments = message.attachment?.attachments ?: emptyList()

        // The scheduled copy is only removed after the text was really handed over for sending.
        // If sending fails it stays in the chat as a scheduled text, where it can be sent again.
        val sent = java.util.concurrent.CountDownLatch(1)
        val wasSent = java.util.concurrent.atomic.AtomicBoolean(false)
        Handler(Looper.getMainLooper()).post {
            try {
                // throwOnError: a failed hand-off must keep the scheduled text instead of silently losing it
                context.sendMessageCompat(message.body, addresses, message.subscriptionId, attachments, throwOnError = true)
                wasSent.set(true)
            } catch (e: Exception) {
                context.showErrorToast(e)
            } catch (e: Error) {
                context.showErrorToast(
                    e.localizedMessage ?: context.getString(org.fossify.commons.R.string.unknown_error_occurred)
                )
            } finally {
                sent.countDown()
            }
        }
        try {
            sent.await(SEND_WAIT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
        }
        if (wasSent.get()) {
            // delete temporary conversation and message as it's already persisted to the telephony db now
            context.deleteScheduledMessage(messageId)
            context.conversationsDB.deleteThreadId(messageId)
            refreshConversations()
        }
        refreshMessages()
    }
}
