package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.markMessageRead
import com.scooter1084.texts.extensions.moveMessageToRecycleBin
import com.scooter1084.texts.extensions.updateLastConversationMessage
import com.scooter1084.texts.helpers.IS_MMS
import com.scooter1084.texts.helpers.MESSAGE_ID
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages

class DeleteSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        val messageId = intent.getLongExtra(MESSAGE_ID, 0L)
        val isMms = intent.getBooleanExtra(IS_MMS, false)
        context.notificationManager.cancel(threadId.hashCode())
        // looking the text up for the bin can take a moment: Android keeps the app running until it's done
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                deleteIt(context, threadId, messageId, isMms)
            } finally {
                pending.finish()
            }
        }
    }

    private fun deleteIt(context: Context, threadId: Long, messageId: Long, isMms: Boolean) {
        // a text deleted from its notification was seen: it doesn't keep the chat unread from inside the bin
        try {
            context.markMessageRead(messageId, isMms)
        } catch (_: Exception) {
        }
        // Delete on a notification doesn't ask first, so it never deletes for good: the text goes to the bin, where it
        // can be brought back. The button only shows with the bin on, but a notification from before it was turned off
        // keeps its button, and then the text still goes to the bin (emptied from Settings, or after 30 days).
        val message = try {
            context.getMessages(threadId, includeScheduledMessages = false, limit = BIN_LOOK_BACK)
                .firstOrNull { it.id == messageId && it.isMMS == isMms }
        } catch (_: Exception) {
            null
        }
        if (message != null) context.moveMessageToRecycleBin(message) else context.moveMessageToRecycleBin(messageId)
        context.updateLastConversationMessage(threadId)
        refreshMessages()
        refreshConversations()
    }

    private companion object {
        /** How far back the text is looked for (it's one that just came in). */
        const val BIN_LOOK_BACK = 50
    }
}
