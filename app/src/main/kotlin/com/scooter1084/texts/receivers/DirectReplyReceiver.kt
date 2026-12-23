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
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.DraftFiles
import com.scooter1084.texts.helpers.REPLY
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_NUMBER
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.sendMessageForOutcome

class DirectReplyReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        // what came after this moment stays new, even while the reply is still being sent
        val repliedAt = System.currentTimeMillis()
        val address = intent.getStringExtra(THREAD_NUMBER) ?: return
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString() ?: return
        val body = context.removeDiacriticsIfNeeded(typed)
        // Android may pause the app as soon as this returns: keep it awake until the notification is done
        val pendingResult = goAsync()

        ensureBackgroundThread {
            var finishLater = false
            try {
                val outcome = try {
                    // a text still waiting its Undo time in this chat goes first, so they arrive in the order written
                    if (threadId != 0L) {
                        ChatSends.waitingIn(context, threadId)?.let { ChatSends.sendNow(context, it.id, onScreen = false) }
                    }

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
                    context.sendMessageForOutcome(body, recipients, subscriptionId, emptyList())
                } catch (_: Throwable) {
                    SendOutcome.FAILED
                }

                if (outcome == SendOutcome.HANDED_OFF) {
                    // the reply shows in the notification for a moment, then it goes; a text that came in while it was
                    // being sent keeps its own notification instead. This comes before the slower work below, so
                    // the notification doesn't keep spinning after the text already went.
                    if (!context.hasUnreadSince(threadId, repliedAt)) {
                        Handler(Looper.getMainLooper()).post {
                            try {
                                context.notificationHelper.showReplyThenClear(threadId, body)
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    try {
                        context.getMessages(threadId = threadId, includeScheduledMessages = false, limit = 1)
                            .lastOrNull()?.let {
                                context.messagesDB.insertOrUpdate(it)
                                context.updateLastConversationMessage(threadId)
                            }
                        context.markThreadMessagesReadUpTo(threadId, repliedAt)
                    } catch (_: Exception) {
                    }
                    finishLater = true
                    Handler(Looper.getMainLooper()).postDelayed({ pendingResult.finish() }, FINISH_AFTER_MILLIS)
                } else {
                    // not sent: what was typed waits as the chat's draft (ahead of a draft already there),
                    // the chat stays unread, and a "not sent" notice says so
                    DraftFiles.now {
                        val existing = context.getSmsDraft(threadId)
                        val draft = when {
                            existing.isBlank() -> typed
                            // already there (kept once before): not twice
                            existing == typed || existing.startsWith("$typed ") -> existing
                            else -> "$typed $existing"
                        }
                        context.saveSmsDraft(draft, threadId)
                    }
                    com.scooter1084.texts.helpers.refreshConversations()
                    Handler(Looper.getMainLooper()).post {
                        try {
                            context.notificationManager.cancel(threadId.hashCode())
                            context.notificationHelper.showSendingFailedNotification(address, threadId)
                        } catch (_: Throwable) {
                        }
                    }
                }
            } catch (_: Throwable) {
                // never takes the app down
            } finally {
                if (!finishLater) pendingResult.finish()
            }
        }
    }

    companion object {
        private const val FINISH_AFTER_MILLIS = 2_500L
    }
}
