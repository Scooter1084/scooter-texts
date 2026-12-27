package com.scooter1084.texts.receivers

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony.Sms
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.getMessageRecipientAddress
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.messagingUtils
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.helpers.OpenChat
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.GroupStandIns

/** Handles updating databases and states when a SMS message is sent. */
class SmsStatusSentReceiver : SendStatusReceiver() {

    override fun updateAndroidDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        val messageUri: Uri? = intent.data
        val messagingUtils = context.messagingUtils

        val type = if (receiverResultCode == Activity.RESULT_OK) {
            Sms.MESSAGE_TYPE_SENT
        } else {
            Sms.MESSAGE_TYPE_FAILED
        }
        messagingUtils.updateSmsMessageSendingStatus(messageUri, type)
        // one person's copy of a group text sent separately: the group chat's copy shows how they all went (Sent once
        // one went, Not sent if none did), never Delivered by itself; in the phone's store and the app's own copy
        messageUri?.lastPathSegment?.toLongOrNull()?.let { GroupStandIns.settleFor(context, it) }
        messagingUtils.maybeShowErrorToast(
            resultCode = receiverResultCode,
            errorCode = intent.getIntExtra(EXTRA_ERROR_CODE, NO_ERROR_CODE),
            noDefault = intent.getBooleanExtra(EXTRA_NO_DEFAULT, false)
        )
    }

    override fun updateAppDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        val messageUri = intent.data
        if (messageUri != null) {
            val messageId = messageUri.lastPathSegment?.toLong() ?: 0L
            ensureBackgroundThread {
                val groupCopy = GroupStandIns.groupOf(context, messageId)
                val type = if (receiverResultCode == Activity.RESULT_OK) {
                    Sms.MESSAGE_TYPE_SENT
                } else {
                    showSendingFailedNotification(context, messageId, inGroup = groupCopy != null)
                    Sms.MESSAGE_TYPE_FAILED
                }

                // (the group chat's copy was brought up to date with it, just before)
                context.messagesDB.updateType(messageId, type)
                refreshMessages()
                refreshConversations()
            }
        }
    }

    /**
     * A "not sent" notification, unless the app is on the screen (the chat shows it). A person's copy of a group text
     * sent separately fails in their own chat, not in the group chat being looked at: that one is told unless their
     * own chat is the one showing.
     */
    private fun showSendingFailedNotification(context: Context, messageId: Long, inGroup: Boolean) {
        Handler(Looper.getMainLooper()).post {
            val onScreen = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (onScreen && !inGroup) {
                return@post
            }
            val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            ensureBackgroundThread {
                val address = context.getMessageRecipientAddress(messageId)
                val threadId = context.getThreadId(address)
                if (onScreen && OpenChat.isOpen(threadId)) {
                    privateCursor?.close()
                    return@ensureBackgroundThread
                }
                val recipientName = context.getNameFromAddress(address, privateCursor)
                context.notificationHelper.showSendingFailedNotification(recipientName, threadId)
            }
        }
    }
}
