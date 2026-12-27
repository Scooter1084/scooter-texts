package com.scooter1084.texts.helpers

import android.content.Context
import com.scooter1084.texts.models.Message
import kotlin.math.abs

/**
 * Remembers which picture or video you reacted to. The text that goes out ("Loved an image") can't say which image,
 * so without this your reaction to an older picture would show under the newest one. Kept on this phone only.
 */
class ReactionTargets(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private class Entry(val threadId: Long, val sentAt: Long, val targetId: Long, val text: String)

    private fun entries(): List<Entry> = prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull { line ->
        val parts = line.split(SEPARATOR, limit = 4)
        if (parts.size < 4) return@mapNotNull null
        Entry(parts[0].toLongOrNull() ?: return@mapNotNull null, parts[1].toLongOrNull() ?: return@mapNotNull null,
            parts[2].toLongOrNull() ?: return@mapNotNull null, parts[3])
    }

    @Volatile
    private var cache: List<Entry>? = null

    /** Notes that [text], sent now in [threadId], is a reaction to the message with stable id [targetId]. */
    fun remember(threadId: Long, text: String, targetId: Long) {
        val kept = entries().sortedByDescending { it.sentAt }.take(MAX_KEPT - 1)
        val all = kept + Entry(threadId, System.currentTimeMillis(), targetId, text)
        prefs.edit().putStringSet(KEY, all.map { listOf(it.threadId, it.sentAt, it.targetId, it.text).joinToString(SEPARATOR) }.toSet()).apply()
        cache = all
    }

    /** The picture or video your sent reaction [message] was about, if it was noted when sending. */
    fun targetOf(message: Message): Long? {
        val list = cache ?: entries().also { cache = it }
        return list
            .filter { it.threadId == message.threadId && it.text == message.body.trim() && abs(it.sentAt - message.millis()) < MATCH_WINDOW_MILLIS }
            .minByOrNull { abs(it.sentAt - message.millis()) }
            ?.targetId
    }

    /** Notes that the sticker picture being sent now in [threadId] is a reaction to [targetId]. */
    fun rememberSticker(threadId: Long, sticker: Stickers.Sticker, targetId: Long) = remember(threadId, STICKER + sticker.file, targetId)

    /**
     * Which of [messages] are your sticker reactions: each sent sticker picture, matched to the reaction noted when it
     * was sent, gives its message's stable id -> (the stable id it reacts to, the sticker's inside emoji).
     * Each noted reaction claims one picture only, so a sticker you send as a text of its own is never hidden.
     */
    fun stickerReactions(messages: List<Message>): Map<Long, Pair<Long, String>> {
        val list = (cache ?: entries().also { cache = it }).filter { it.text.startsWith(STICKER) }
        if (list.isEmpty()) return emptyMap()
        val candidates = messages.filter { message ->
            !message.isReceivedMessage() && !message.isScheduled && message.body.isBlank() &&
                message.attachment?.attachments?.singleOrNull()?.mimetype?.startsWith("image/") == true
        }
        val found = HashMap<Long, Pair<Long, String>>()
        list.sortedBy { it.sentAt }.forEach { entry ->
            val sticker = Stickers.forFile(entry.text.removePrefix(STICKER)) ?: return@forEach
            val match = candidates
                .filter { it.threadId == entry.threadId && it.getStableId() !in found && abs(entry.sentAt - it.millis()) < MATCH_WINDOW_MILLIS }
                .minByOrNull { abs(entry.sentAt - it.millis()) } ?: return@forEach
            found[match.getStableId()] = entry.targetId to sticker.emoji
        }
        return found
    }

    private companion object {
        const val STICKER = "sticker:"
        const val PREFS = "reaction_targets"
        const val KEY = "sent"
        const val SEPARATOR = "\u001F"
        const val MAX_KEPT = 300

        /** A sent text's time can be a little off from when the button was tapped (the Undo wait, a slow network). */
        const val MATCH_WINDOW_MILLIS = 5 * 60 * 1000L
    }
}
