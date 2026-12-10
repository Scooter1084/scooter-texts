package com.scooter1084.texts.helpers

import android.content.Context

/** Remembers which chats are in the spam folder and which are locked. Kept on the phone only. */
class ChatFlags(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val spamThreads: Set<Long> get() = read(KEY_SPAM)
    val lockedThreads: Set<Long> get() = read(KEY_LOCKED)

    fun isSpam(threadId: Long) = threadId in spamThreads
    fun isLocked(threadId: Long) = threadId in lockedThreads

    fun setSpam(threadId: Long, spam: Boolean) = write(KEY_SPAM, threadId, spam)
    fun setLocked(threadId: Long, locked: Boolean) = write(KEY_LOCKED, threadId, locked)

    fun forgetThread(threadId: Long) {
        setSpam(threadId, false)
        setLocked(threadId, false)
    }

    private fun read(key: String): Set<Long> =
        prefs.getStringSet(key, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    // one change at a time, so two changes close together can never undo each other
    private fun write(key: String, threadId: Long, add: Boolean) = synchronized(LOCK) {
        val current = read(key)
        val updated = if (add) current + threadId else current - threadId
        prefs.edit().putStringSet(key, updated.map { it.toString() }.toSet()).apply()
    }

    companion object {
        private const val PREFS = "chat_flags"
        private val LOCK = Any()
        private const val KEY_SPAM = "spam"
        private const val KEY_LOCKED = "locked"
    }
}

/** Decides whether a text from a stranger looks like junk. Deliberately cautious: it would rather miss spam than hide a real text. */
object SpamFilter {
    private val bait = Regex(
        "you('ve| have)? won|winner|prize|claim (your|now)|free gift|gift card|act now|click here|limited time|" +
            "account (has been |is )?(suspended|locked|on hold)|verify your (account|identity)|unusual activity|" +
            "unpaid toll|delivery (fee|attempt)|package (is )?(held|on hold|pending)|redelivery|" +
            "pre-?approved|loan offer|crypto|bitcoin|investment opportunity|work from home|earn \\$|" +
            "final notice|tax refund|your refund",
        RegexOption.IGNORE_CASE
    )

    /**
     * True only when all of these hold: the sender is not a contact, the user has never texted them,
     * the text has a web link, and it uses a typical junk phrase. Sign-in codes are never spam.
     */
    fun looksLikeSpam(body: String, senderIsContact: Boolean, userHasTextedThem: Boolean): Boolean {
        if (senderIsContact || userHasTextedThem) return false
        if (VerificationCodes.find(body) != null) return false
        return Links.find(body).isNotEmpty() && bait.containsMatchIn(body)
    }
}
