package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.helpers.ChatSends

/** A text's Undo time is up and its chat didn't send it itself: it goes now (see [ChatSends]). */
class ChatSendReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ChatSends.ACTION_SEND) return
        val id = intent.getIntExtra(ChatSends.EXTRA_ID, -1)
        if (id < 0) return
        val app = context.applicationContext
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                ChatSends.sendNow(app, id, onScreen = false)
            } catch (_: Throwable) {
                // never takes the app down: a text left "sending" is kept as a draft when the app next starts
            } finally {
                pending.finish()
            }
        }
    }
}
