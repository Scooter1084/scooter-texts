package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.extensions.notificationManager
import com.scooter1084.texts.helpers.Reminders
import com.scooter1084.texts.helpers.THREAD_ID

/**
 * The "Remind me in 1 hour" button on a text's notification. The notification goes away and comes
 * back as a reminder an hour later. The text stays unread.
 */
class RemindLaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        if (threadId == 0L) return
        val who = intent.getStringExtra(WHO).orEmpty()
        val body = intent.getStringExtra(BODY).orEmpty()
        context.notificationManager.cancel(threadId.hashCode())
        Reminders(context.applicationContext).add(threadId, who, body, System.currentTimeMillis() + ONE_HOUR, fromNotification = true)
    }

    companion object {
        const val WHO = "who"
        const val BODY = "body"
        private const val ONE_HOUR = 60 * 60 * 1000L
    }
}
