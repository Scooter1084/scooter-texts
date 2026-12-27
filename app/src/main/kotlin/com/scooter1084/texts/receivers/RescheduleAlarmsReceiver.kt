package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.rescheduleAllScheduledMessages
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.NoReplyReminders
import com.scooter1084.texts.helpers.Reminders
import com.scooter1084.texts.link.HouseholdSends

/**
 * Reschedules alarms after boot/package updates.
 */
class RescheduleAlarmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext
        val phoneRestarted = intent.action == Intent.ACTION_BOOT_COMPLETED
        ensureBackgroundThread {
            try {
                // each on its own: one going wrong never stops the others, nor takes the app down
                step { app.rescheduleAllScheduledMessages() }
                step { Reminders(app).rescheduleAll() }
                step { NoReplyReminders(app).rescheduleAll() }
                // a Household text still waiting: never sent after a restart (it becomes a draft)
                step { HouseholdSends.afterRestartOrUpdate(app, phoneRestarted = phoneRestarted) }
                // the same for a text waiting its Undo time in a chat (and the user is told)
                step { ChatSends.afterRestartOrUpdate(app, phoneRestarted = phoneRestarted) }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun step(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }
}
