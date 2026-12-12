package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.scooter1084.texts.helpers.Reminders

/** Runs when a "remind me later" time arrives. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminders = Reminders(context.applicationContext)
        val id = intent.getIntExtra(Reminders.REMINDER_ID, 0)
        val reminder = reminders.get(id) ?: return
        reminders.remove(id)
        reminders.show(reminder)
    }
}
