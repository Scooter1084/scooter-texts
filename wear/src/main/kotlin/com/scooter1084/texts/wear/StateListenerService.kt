package com.scooter1084.texts.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** Hears from the phone when the number of unread chats changes. */
class StateListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == PhoneLink.PATH_STATE) {
                val unread = DataMapItem.fromDataItem(event.dataItem).dataMap.getInt(PhoneLink.KEY_UNREAD)
                WatchState.setUnread(this, unread)
            }
        }
    }
}
