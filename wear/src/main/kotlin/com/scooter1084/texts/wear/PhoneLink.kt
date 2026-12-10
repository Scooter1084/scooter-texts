package com.scooter1084.texts.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

class NoPhoneException : Exception("no phone")

/**
 * Asks the Scooter Texts app on the phone for things, over the watch's own connection to the
 * phone (Wear OS Data Layer). Nothing here uses the internet.
 */
class PhoneLink(private val context: Context) {
    suspend fun ask(path: String, body: String = ""): JSONObject {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val phone = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() ?: throw NoPhoneException()
        val answer = Wearable.getMessageClient(context)
            .sendRequest(phone.id, path, body.toByteArray(Charsets.UTF_8))
            .await()
        return JSONObject(String(answer, Charsets.UTF_8))
    }

    companion object {
        const val PATH_CHATS = "/scooter/chats"
        const val PATH_THREAD = "/scooter/thread"
        const val PATH_SEND = "/scooter/send"
        const val PATH_CONTACTS = "/scooter/contacts"
        const val PATH_STATE = "/scooter/state"
        const val KEY_UNREAD = "unread"
    }
}
