package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.helpers.Reminders

/**
 * Runs when a "remind me later" time arrives. One set with Remind me on a text's notification comes back as if the
 * text just came in; any other shows as a reminder.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getIntExtra(Reminders.REMINDER_ID, 0)
        val pending = goAsync()
        ensureBackgroundThread {
            var finishLater = false
            val reminders = Reminders(app)
            var reminder: com.scooter1084.texts.helpers.Reminder? = null
            try {
                reminder = reminders.get(id) ?: return@ensureBackgroundThread
                reminders.remove(id)
                finishLater = reminders.showAsNewText(reminder) { pending.finish() }
                if (!finishLater) reminders.show(reminder)
            } catch (_: Exception) {
                // it couldn't come back as the text: the plain reminder, so it's never lost
                if (!finishLater) reminder?.let { runCatching { reminders.show(it) } }
            } finally {
                if (!finishLater) pending.finish()
            }
        }
    }
}
