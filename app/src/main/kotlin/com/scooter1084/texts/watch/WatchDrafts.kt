package com.scooter1084.texts.watch

import android.content.Context
import com.scooter1084.texts.extensions.draftsDB
import com.scooter1084.texts.models.Draft

/**
 * A chat's draft, shared with the watch: start a text on one and finish it on the other. Whichever was typed on last
 * wins, and sending from either clears it on both. The phone keeps when each chat's draft last changed (typed, sent
 * or cleared), so a cleared draft isn't brought back by an older one from the watch.
 */
object WatchDrafts {
    private const val PREFS = "watch_drafts"
    private const val KEY = "changed_"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A chat's draft changed on the phone, just now (or at [at]). */
    fun changed(context: Context, threadId: Long, at: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY + threadId, at).apply()
    }

    /** When the chat's draft last changed: 0 if never since this was added (an older draft then counts from its own time). */
    private fun changedAt(context: Context, threadId: Long, draft: Draft?): Long =
        maxOf(prefs(context).getLong(KEY + threadId, 0L), draft?.date ?: 0L)

    /** The chat's draft words on the phone ("" for none), and when they last changed. */
    fun current(context: Context, threadId: Long): Pair<String, Long> {
        val draft = try {
            context.draftsDB.getDraftById(threadId)
        } catch (_: Exception) {
            null
        }
        return draft?.body.orEmpty() to changedAt(context, threadId, draft)
    }

    /**
     * A draft from the watch, typed at [at] ("" when it was cleared there). It is kept unless the phone's was changed
     * later. Gives the draft that won, and its time.
     */
    @Synchronized
    fun fromWatch(context: Context, threadId: Long, words: String, at: Long): Pair<String, Long> {
        val (phoneWords, phoneAt) = current(context, threadId)
        if (phoneAt > at) return phoneWords to phoneAt
        if (words == phoneWords) {
            changed(context, threadId, at)
            return phoneWords to at
        }
        try {
            if (words.isBlank()) context.draftsDB.delete(threadId) else context.draftsDB.insertOrUpdate(Draft(threadId, words, at))
        } catch (_: Exception) {
            return phoneWords to phoneAt
        }
        changed(context, threadId, at)
        return (if (words.isBlank()) "" else words) to at
    }

    /** A deleted chat leaves nothing behind. */
    fun forget(context: Context, threadId: Long) {
        prefs(context).edit().remove(KEY + threadId).apply()
    }
}
