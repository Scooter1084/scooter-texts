package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.link.HouseholdSends

/** A text Household said to send: the Undo time is up, or Undo was tapped. */
class HouseholdSendReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(HouseholdSends.EXTRA_ID, -1)
        if (id < 0) return
        val app = context.applicationContext
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                when (intent.action) {
                    HouseholdSends.ACTION_UNDO -> HouseholdSends.undo(app, id)
                    HouseholdSends.ACTION_SEND_NOW -> HouseholdSends.sendNow(app, id)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
