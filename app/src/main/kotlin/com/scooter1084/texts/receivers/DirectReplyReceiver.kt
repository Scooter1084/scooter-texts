package com.scooter1084.texts.receivers

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.RemoteInput
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.*
import com.scooter1084.texts.helpers.REPLY
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_NUMBER
import com.scooter1084.texts.messaging.sendMessageCompat

class DirectReplyReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra(THREAD_NUMBER)
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        var body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString() ?: return

        body = context.removeDiacriticsIfNeeded(body)

        if (address != null) {
            var subscriptionId: Int? = null
            val availableSIMs = context.subscriptionManagerCompat().activeSubscriptionInfoList
            if ((availableSIMs?.size ?: 0) > 1) {
                val currentSIMCardIndex = context.config.getUseSIMIdAtNumber(address)
                val wantedId = availableSIMs?.getOrNull(currentSIMCardIndex)
                if (wantedId != null) {
                    subscriptionId = wantedId.subscriptionId
                }
            }

            ensureBackgroundThread {
                var messageId = 0L
                var sent = false
                try {
                    // a reply goes to everyone in the chat (a group text), not only to the person who wrote last
                    val everyone = try {
                        context.getThreadParticipants(threadId, null).getAddresses().filter { it.isNotBlank() }
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val recipients = everyone.ifEmpty { listOf(address) }
                    context.sendMessageCompat(body, recipients, subscriptionId, emptyList())
                    sent = true
                    val message = context.getMessages(
                        threadId = threadId, includeScheduledMessages = false, limit = 1
                    ).lastOrNull()
                    if (message != null) {
                        context.messagesDB.insertOrUpdate(message)
                        messageId = message.id

                        context.updateLastConversationMessage(threadId)
                    }
                } catch (e: Exception) {
                    context.showErrorToast(e)
                }

                if (sent) {
                    // once the reply is sent, the notification goes away and the chat counts as read
                    Handler(Looper.getMainLooper()).post {
                        context.notificationManager.cancel(threadId.hashCode())
                    }
                    context.markThreadMessagesRead(threadId)
                    context.conversationsDB.markRead(threadId)
                } else {
                    // not sent: the chat stays unread, and a "not sent" notice says so
                    Handler(Looper.getMainLooper()).post {
                        context.notificationManager.cancel(threadId.hashCode())
                        context.notificationHelper.showSendingFailedNotification(address, threadId)
                    }
                }
            }
        }
    }
}
