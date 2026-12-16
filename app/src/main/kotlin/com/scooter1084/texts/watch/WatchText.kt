package com.scooter1084.texts.watch

import org.json.JSONArray
import org.json.JSONObject

/**
 * One new text as the Scooter Texts watch app gets it, to show in its own notification (with its own
 * Reply, which goes through Send and Undo on the watch). Only what that notification shows is in it.
 */
data class WatchText(
    val threadId: Long,
    /** The chat's name: the person, or the group's name. */
    val title: String,
    /** Who wrote it (in a group, their first name). */
    val sender: String,
    /** The words to show (never the words of a locked or hidden chat). */
    val words: String,
    val group: Boolean,
    val locked: Boolean,
    val hidden: Boolean,
    val canReply: Boolean,
    /** No sound or buzz on the watch: bedtime quiet, the phone is being used, or the same text again. */
    val silent: Boolean,
    /** The app lock is on: the watch shows the words only if it has its own screen lock. */
    val appLock: Boolean,
    /** When the phone showed it (milliseconds). */
    val time: Long,
    /** How the watch buzzes, the same as the phone: empty for the watch's own buzz, null for no buzz. */
    val buzz: LongArray? = longArrayOf(),
) {
    fun toJson(): String = JSONObject()
        .put("thread", threadId)
        .put("title", title)
        .put("sender", sender)
        .put("words", words)
        .put("group", group)
        .put("locked", locked)
        .put("hidden", hidden)
        .put("canReply", canReply)
        .put("silent", silent)
        .put("appLock", appLock)
        .put("time", time)
        .put("buzzOff", buzz == null)
        .put("buzz", JSONArray(buzz?.toList() ?: emptyList<Long>()))
        .toString()

    companion object {
        /**
         * The words the watch gets. A locked or hidden chat, or the app lock with a watch that may have no screen
         * lock, only ever says [newMessage]. A picture text with no words says what came ([mediaWord]).
         */
        fun shownWords(body: String, hideText: Boolean, wordsAllowed: Boolean, newMessage: String, mediaWord: String?): String = when {
            hideText || !wordsAllowed -> newMessage
            body.isNotBlank() -> body
            mediaWord != null -> mediaWord
            else -> newMessage
        }

        /** Reply on the watch: not for a sender that can't get texts back, a locked chat or a hidden one. */
        fun canReplyOnWatch(noReplySender: Boolean, locked: Boolean, hidden: Boolean): Boolean = !noReplySender && !locked && !hidden
    }
}
