package com.scooter1084.texts.wear

import android.app.KeyguardManager
import android.content.Context
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class NoPhoneException : Exception("no phone")

/**
 * Asks the Scooter Texts app on the phone for things, over the watch's own connection to the
 * phone (Wear OS Data Layer). Nothing here uses the internet.
 */
class PhoneLink(private val context: Context) {
    private suspend fun phone() = Wearable.getNodeClient(context).connectedNodes.await().let { nodes ->
        nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() ?: throw NoPhoneException()
    }

    suspend fun ask(path: String, body: String = ""): JSONObject {
        val phone = phone()
        val answer = Wearable.getMessageClient(context)
            .sendRequest(phone.id, path, wrap(body).toByteArray(Charsets.UTF_8))
            .await()
        return JSONObject(String(answer, Charsets.UTF_8))
    }

    /**
     * Fetches a file the phone got ready (a picture or video), streamed over the watch's own
     * connection, into [into]. Stops at [maxBytes] so a surprise can't fill the watch.
     */
    suspend fun fetch(path: String, into: File, maxBytes: Long): File {
        val phone = phone()
        val channels = Wearable.getChannelClient(context)
        val channel = channels.openChannel(phone.id, path).await()
        try {
            val input = channels.getInputStream(channel).await()
            withContext(Dispatchers.IO) {
                input.use { source ->
                    into.outputStream().use { out ->
                        val buffer = ByteArray(BUFFER)
                        var total = 0L
                        while (true) {
                            val read = source.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > maxBytes) error("too big")
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            into.delete()
            throw e
        } finally {
            try {
                channels.close(channel)
            } catch (_: Exception) {
            }
        }
        if (into.length() == 0L) {
            into.delete()
            error("nothing came")
        }
        return into
    }

    /** Tells the phone whether this watch has a screen lock, so the phone's app lock can be respected. */
    private fun wrap(body: String): String {
        val locked = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        return JSONObject().put("scooterWrapped", 1).put("watchLocked", locked).put("body", body).toString()
    }

    companion object {
        const val APP_LOCK = "app_lock"
        const val PATH_CHATS = "/scooter/chats"
        const val PATH_THREAD = "/scooter/thread"
        const val PATH_SEND = "/scooter/send"
        const val PATH_CONTACTS = "/scooter/contacts"
        const val PATH_STATE = "/scooter/state"
        const val PATH_MEDIA = "/scooter/media"
        const val PATH_MEDIA_FILE = "/scooter/media-file/"
        const val TOO_BIG = "too_big"
        const val GONE = "gone"
        private const val BUFFER = 64 * 1024
        const val KEY_UNREAD = "unread"
    }
}
