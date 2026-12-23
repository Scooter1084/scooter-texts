package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.helpers.NoReplyReminders
import com.scooter1084.texts.helpers.THREAD_ID

/** Runs when a "remind me if no reply" time arrives. */
class NoReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        if (threadId == 0L) return
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                NoReplyReminders(context.applicationContext).fire(threadId)
            } finally {
                pending.finish()
            }
        }
    }
}
