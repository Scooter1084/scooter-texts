package com.scooter1084.texts.helpers

import android.provider.Telephony
import com.scooter1084.texts.models.Message

/**
 * Which texts a chat's new-text card shows, on the phone and on the watch: every text in the chat that hasn't been
 * read yet, oldest first, and the user's own texts sent after the first of them (so a reply in between shows in its
 * place). Texts already read never show on a card again (December 2026: the old cards brought back old texts and
 * left out the user's replies).
 */
object CardTexts {
    /** At most this many texts on one card: the newest ones. */
    const val MOST = 12

    /** How many of the chat's latest texts are looked through for the card. */
    const val LOOK_BACK = 20

    const val PHOTO = "photo"
    const val VIDEO = "video"
    const val VOICE = "voice"
    const val FILE = "file"

    /**
     * The card's texts out of [texts] (oldest first): from the first unread text on, every unread text and every text
     * the user sent. Empty when nothing is unread.
     */
    fun <T> pick(texts: List<T>, mine: (T) -> Boolean, read: (T) -> Boolean): List<T> {
        val first = texts.indexOfFirst { !mine(it) && !read(it) }
        if (first < 0) return emptyList()
        return texts.drop(first).filter { mine(it) || !read(it) }.takeLast(MOST)
    }

    /** A text the user sent (or is sending): not a received one, and not a draft. */
    fun isMine(type: Int) = type != Telephony.Sms.MESSAGE_TYPE_INBOX && type != Telephony.Sms.MESSAGE_TYPE_DRAFT &&
        type != Telephony.Sms.MESSAGE_TYPE_ALL

    /** What kind of picture, video, voice note or file came with [message], or "" for just words. */
    fun mediaKind(message: Message): String {
        val type = message.attachment?.attachments?.firstOrNull { !it.mimetype.startsWith("text/") }?.mimetype ?: return ""
        return mediaKind(type)
    }

    fun mediaKind(mimetype: String): String = when {
        mimetype.startsWith("image/") -> PHOTO
        mimetype.startsWith("video/") -> VIDEO
        mimetype.startsWith("audio/") -> VOICE
        else -> FILE
    }
}
