package com.scooter1084.texts.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Mark as read on a new text's notification: the phone marks the chat read, then the notification goes. */
class MarkReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val thread = intent.getLongExtra(TextNotifications.EXTRA_THREAD, 0L)
        if (thread <= 0) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val answer = withTimeoutOrNull(ANSWER_MILLIS) { PhoneLink(app).ask(PhoneLink.PATH_READ, thread.toString()) }
                // only once the phone has done it: otherwise the notification stays, so the text isn't lost
                if (answer?.optBoolean("ok") == true) TextNotifications.cancelNow(app, thread)
            } catch (_: Exception) {
                // the phone couldn't be reached: the notification stays
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val ANSWER_MILLIS = 9_000L
    }
}
