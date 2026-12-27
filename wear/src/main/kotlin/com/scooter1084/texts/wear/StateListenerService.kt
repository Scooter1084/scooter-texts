package com.scooter1084.texts.wear

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import org.json.JSONObject

/**
 * Hears from the phone: when the number of unread chats changes, when a new text comes (shown here in the
 * watch app's own notification, and in its chat when that's open), and when a chat was read on the phone (its
 * notification goes).
 */
class StateListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == PhoneLink.PATH_STATE) {
                val unread = DataMapItem.fromDataItem(event.dataItem).dataMap.getInt(PhoneLink.KEY_UNREAD)
                val before = WatchState.unread(this)
                WatchState.setUnread(this, unread)
                // more unread chats: a text came. For a quiet chat this is the only word of it.
                if (unread > before) NewTexts.tell(NewTexts.SOME_CHAT)
            }
        }
    }

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path != PhoneLink.PATH_TEXT) return null
        // the phone's own copy stays off the watch while this app shows texts (and comes back if it can't)
        Bridging.update(this)
        val text = try {
            JSONObject(String(request, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        val shown = try {
            text != null && TextNotifications.show(this, text)
        } catch (_: Exception) {
            false
        }
        // a text of the user's that the watch closed the app on part-way is told about now
        WatchSends.tellLeftovers(this)
        // the chat open on screen gets it too, whether or not its card could show
        if (text != null) NewTexts.tell(text.optLong("thread"))
        val answer = JSONObject().put("shown", shown).put("watchLocked", TextNotifications.watchLocked(this))
        return Tasks.forResult(answer.toString().toByteArray(Charsets.UTF_8))
    }

    override fun onMessageReceived(event: MessageEvent) {
        // one of the user's texts didn't go: a card for it
        if (event.path == PhoneLink.PATH_NOT_SENT) {
            try {
                TextNotifications.showNotSent(this, JSONObject(String(event.data, Charsets.UTF_8)))
            } catch (_: Exception) {
                // nothing to show
            }
            return
        }
        if (event.path != PhoneLink.PATH_WAS_READ) return
        try {
            val json = JSONObject(String(event.data, Charsets.UTF_8))
            TextNotifications.cancel(this, json.optLong("thread"), json.optLong("upTo"))
        } catch (_: Exception) {
            // nothing to do
        }
    }
}
