package com.scooter1084.texts.helpers

import android.content.Context
import com.scooter1084.texts.models.Message
import org.json.JSONObject

/** A text the user starred, with enough kept to list it without opening the chat. */
data class StarredText(
    val key: String,
    val threadId: Long,
    val body: String,
    val who: String,
    val date: Int,
    val starredAt: Long,
)

/** Remembers which texts are starred. Kept on the phone only. */
class Stars(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isStarred(message: Message) = prefs.contains(keyOf(message))

    fun keys(): Set<String> = prefs.all.keys.toSet()

    fun star(message: Message, who: String) {
        val body = message.body.ifEmpty { message.attachment?.text.orEmpty() }
        val json = JSONObject()
            .put("threadId", message.threadId)
            .put("body", body.take(MAX_BODY))
            .put("who", who)
            .put("date", message.date)
            .put("starredAt", System.currentTimeMillis())
        prefs.edit().putString(keyOf(message), json.toString()).apply()
    }

    fun unstar(key: String) = prefs.edit().remove(key).apply()

    /** Stars a text by its key, for restoring a backup. Does nothing if it is starred already. */
    fun restore(key: String, threadId: Long, body: String, who: String, date: Int, starredAt: Long) {
        if (prefs.contains(key)) return
        val json = JSONObject()
            .put("threadId", threadId)
            .put("body", body.take(MAX_BODY))
            .put("who", who)
            .put("date", date)
            .put("starredAt", starredAt)
        prefs.edit().putString(key, json.toString()).apply()
    }

    fun unstar(message: Message) = unstar(keyOf(message))

    /** Every starred text, most recently starred first. */
    fun all(): List<StarredText> = prefs.all.mapNotNull { (key, value) ->
        try {
            val json = JSONObject(value as String)
            StarredText(
                key = key,
                threadId = json.getLong("threadId"),
                body = json.optString("body"),
                who = json.optString("who"),
                date = json.optInt("date"),
                starredAt = json.optLong("starredAt"),
            )
        } catch (_: Exception) {
            null
        }
    }.sortedByDescending { it.starredAt }

    fun forgetThread(threadId: Long) {
        val editor = prefs.edit()
        all().filter { it.threadId == threadId }.forEach { editor.remove(it.key) }
        editor.apply()
    }

    companion object {
        private const val PREFS = "starred_texts"
        private const val MAX_BODY = 500

        fun keyOf(message: Message) = (if (message.isMMS) "mms_" else "sms_") + message.id
    }
}
