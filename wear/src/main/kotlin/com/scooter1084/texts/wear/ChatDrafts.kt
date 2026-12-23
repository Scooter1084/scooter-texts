package com.scooter1084.texts.wear

import android.content.Context
import org.json.JSONObject

/** A chat's draft on the watch: its words, when they were typed, and whether the phone has them yet. */
data class WatchDraft(val text: String, val at: Long, val synced: Boolean)

/**
 * The drafts typed on the watch, one per chat, kept until they're sent or cleared. Each goes to the phone a moment
 * after typing stops (and, if the phone was out of reach, once it's back), so a text started here can be finished there.
 */
object ChatDrafts {
    private const val PREFS = "chat_drafts"
    private const val KEY = "draft_"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, thread: Long): WatchDraft? = read(prefs(context).getString(KEY + thread, null))

    fun put(context: Context, thread: Long, draft: WatchDraft) {
        val json = JSONObject().put("text", draft.text).put("at", draft.at).put("synced", draft.synced)
        prefs(context).edit().putString(KEY + thread, json.toString()).apply()
    }

    /** Drafts typed here that the phone doesn't have yet, by chat. */
    fun waiting(context: Context): Map<Long, WatchDraft> = prefs(context).all.mapNotNull { (key, value) ->
        val thread = key.removePrefix(KEY).toLongOrNull() ?: return@mapNotNull null
        val draft = read(value as? String) ?: return@mapNotNull null
        if (draft.synced) null else thread to draft
    }.toMap()

    private fun read(text: String?): WatchDraft? = try {
        text?.let { JSONObject(it) }?.let { WatchDraft(it.optString("text"), it.optLong("at"), it.optBoolean("synced")) }
    } catch (_: Exception) {
        null
    }
}
