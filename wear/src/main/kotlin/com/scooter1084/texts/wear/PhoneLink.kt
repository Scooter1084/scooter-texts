package com.scooter1084.texts.wear

import android.app.KeyguardManager
import android.content.Context
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class NoPhoneException : Exception("no phone")

/**
 * Asks the Scooter Texts app on the phone for things, over the watch's own connection to the
 * phone (Wear OS Data Layer). Nothing here uses the internet.
 */
class PhoneLink(private val context: Context) {
    /** [waitMillis]: how long the phone gets to answer (some things take it a while to make). */
    suspend fun ask(path: String, body: String = "", waitMillis: Long? = null): JSONObject {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val phone = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() ?: throw NoPhoneException()
        val wrapped = withContext(Dispatchers.IO) { wrap(body) }
        // a phone that drops out mid-answer must not leave the watch waiting forever
        val answer = withTimeoutOrNull(waitMillis ?: ANSWER_MILLIS) {
            Wearable.getMessageClient(context)
                .sendRequest(phone.id, path, wrapped.toByteArray(Charsets.UTF_8))
                .await()
        } ?: throw NoPhoneException()
        return JSONObject(String(answer, Charsets.UTF_8))
    }

    /**
     * Tells the phone whether this watch has a screen lock, so the phone's app lock can be respected, and whether
     * this app can show new texts itself (then the phone keeps its own notification off the watch).
     */
    private fun wrap(body: String): String {
        val locked = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        return JSONObject()
            .put("scooterWrapped", 1)
            .put("watchLocked", locked)
            .put("canNotify", TextNotifications.canShow(context))
            .put("body", body)
            .toString()
    }

    companion object {
        const val APP_LOCK = "app_lock"
        const val PARTLY_SENT = "partly_sent"
        private const val ANSWER_MILLIS = 15_000L
        const val PATH_CHATS = "/scooter/chats"
        const val PATH_THREAD = "/scooter/thread"
        const val PATH_SEND = "/scooter/send"
        const val PATH_CONTACTS = "/scooter/contacts"
        const val PATH_STATE = "/scooter/state"
        const val PATH_READ = "/scooter/read"
        // the phone's copy of a text carries Bridging.FALLBACK_TAG when this app couldn't show it
        const val PATH_TEXT = "/scooter/text"
        const val PATH_WAS_READ = "/scooter/was_read"
        const val KEY_UNREAD = "unread"
        // a chat's draft, the chat list menu, a call from the phone, and a text that didn't go
        const val PATH_DRAFT = "/scooter/draft"
        const val PATH_CHAT_DO = "/scooter/chat_do"
        const val PATH_CALL = "/scooter/call"
        const val PATH_NOT_SENT = "/scooter/not_sent"
    }
}
