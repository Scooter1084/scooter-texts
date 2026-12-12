package com.scooter1084.texts.watch

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.conversationsDB

/**
 * The phone's side of the link to the Scooter Texts watch app. It goes over the watch's own
 * Bluetooth connection (Wear OS Data Layer): the app still has no internet permission.
 */
object WatchLink {
    const val PATH_PREFIX = "/scooter/"
    const val PATH_CHATS = "/scooter/chats"
    const val PATH_THREAD = "/scooter/thread"
    const val PATH_SEND = "/scooter/send"
    const val PATH_CONTACTS = "/scooter/contacts"
    const val PATH_STATE = "/scooter/state"
    const val KEY_UNREAD = "unread"
    const val KEY_STAMP = "stamp"

    @Volatile
    private var lastSent = -1

    /** Tells the watch how many chats have unread texts, for its tile and watch face shortcut. */
    fun unreadChanged(context: Context) {
        val app = context.applicationContext
        com.scooter1084.texts.helpers.UnreadWidget.update(app)
        ensureBackgroundThread {
            try {
                val spam = app.chatFlags.spamThreads + app.chatFlags.hiddenThreads
                val unread = app.conversationsDB.getUnreadConversations().count { it.threadId !in spam }
                // only wake the watch when the number really changed (saves the watch's battery)
                if (unread == lastSent) return@ensureBackgroundThread
                val request = PutDataMapRequest.create(PATH_STATE).apply {
                    dataMap.putInt(KEY_UNREAD, unread)
                    dataMap.putLong(KEY_STAMP, System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(app).putDataItem(request).addOnSuccessListener { lastSent = unread }
            } catch (_: Throwable) {
                // no watch, or no Wear OS support on this phone: nothing to tell
            }
        }
    }
}
