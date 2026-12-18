package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.markThreadMessagesRead
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.helpers.MARK_AS_READ
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.refreshConversations

class MarkAsReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            MARK_AS_READ -> {
                val threadId = intent.getLongExtra(THREAD_ID, 0L)
                context.notificationManager.cancel(threadId.hashCode())
                context.notificationHelper.forgetChat(threadId)
                ensureBackgroundThread {
                    context.markThreadMessagesRead(threadId)
                    context.conversationsDB.markRead(threadId)
                    refreshConversations()
                }
            }
        }
    }
}
