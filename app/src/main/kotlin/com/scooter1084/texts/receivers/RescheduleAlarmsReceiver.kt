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
        ensureBackgroundThread {
            context.rescheduleAllScheduledMessages()
            Reminders(context.applicationContext).rescheduleAll()
            NoReplyReminders(context.applicationContext).rescheduleAll()
            // a Household text still waiting: never sent after a restart (it becomes a draft)
            HouseholdSends.afterRestartOrUpdate(
                context.applicationContext,
                phoneRestarted = intent.action == Intent.ACTION_BOOT_COMPLETED
            )
            // the same for a text waiting its Undo time in a chat
            ChatSends.afterRestartOrUpdate(
                context.applicationContext,
                phoneRestarted = intent.action == Intent.ACTION_BOOT_COMPLETED
            )
            pendingResult.finish()
        }
    }
}
