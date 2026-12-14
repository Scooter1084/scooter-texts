package com.scooter1084.texts.receivers

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.RemoteInput
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.*
import com.scooter1084.texts.helpers.FullTextJob
import com.scooter1084.texts.helpers.REPLY
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_NUMBER
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.sendMessageForOutcome

class DirectReplyReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra(THREAD_NUMBER) ?: return
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString() ?: return
        val body = context.removeDiacriticsIfNeeded(typed)
        // Android may pause the app as soon as this returns: keep it awake until the notification is done
        val pendingResult = goAsync()
        FullTextJob.cancel(context, threadId)

        ensureBackgroundThread {
            var finishLater = false
            try {
                // the SIM picked for this person, like the phone does
                var subscriptionId: Int? = null
                try {
                    val sims = context.subscriptionManagerCompat().activeSubscriptionInfoList
                    if ((sims?.size ?: 0) > 1) {
                        sims?.getOrNull(context.config.getUseSIMIdAtNumber(address))?.let { subscriptionId = it.subscriptionId }
                    }
                } catch (_: SecurityException) {
                }

                // a reply goes to everyone in the chat (a group text), not only to the person who wrote last
                val everyone = try {
                    context.getThreadParticipants(threadId, null).getAddresses().filter { it.isNotBlank() }
                } catch (_: Exception) {
                    emptyList()
                }
                val recipients = everyone.ifEmpty { listOf(address) }
                val outcome = try {
                    context.sendMessageForOutcome(body, recipients, subscriptionId, emptyList())
                } catch (_: Exception) {
                    SendOutcome.FAILED
                }

                if (outcome == SendOutcome.HANDED_OFF) {
                    try {
                        context.getMessages(threadId = threadId, includeScheduledMessages = false, limit = 1)
                            .lastOrNull()?.let {
                                context.messagesDB.insertOrUpdate(it)
                                context.updateLastConversationMessage(threadId)
                            }
                    } catch (_: Exception) {
                    }
                    context.markThreadMessagesRead(threadId)
                    context.conversationsDB.markRead(threadId)
                    // the reply shows in the notification for a moment, then it goes
                    Handler(Looper.getMainLooper()).post {
                        context.notificationHelper.showReplyThenClear(threadId, body)
                    }
                    finishLater = true
                    Handler(Looper.getMainLooper()).postDelayed({ pendingResult.finish() }, FINISH_AFTER_MILLIS)
                } else {
                    // not sent: what was typed waits as the chat's draft (ahead of a draft already there),
                    // the chat stays unread, and a "not sent" notice says so
                    try {
                        val existing = context.getSmsDraft(threadId)
                        val draft = when {
                            existing.isBlank() -> typed
                            existing.contains(typed) -> existing
                            else -> "$typed $existing"
                        }
                        context.saveSmsDraft(draft, threadId)
                        com.scooter1084.texts.helpers.refreshConversations()
                    } catch (_: Exception) {
                    }
                    Handler(Looper.getMainLooper()).post {
                        context.notificationManager.cancel(threadId.hashCode())
                        context.notificationHelper.showSendingFailedNotification(address, threadId)
                    }
                }
            } finally {
                if (!finishLater) pendingResult.finish()
            }
        }
    }

    companion object {
        private const val FINISH_AFTER_MILLIS = 2_500L
    }
}
