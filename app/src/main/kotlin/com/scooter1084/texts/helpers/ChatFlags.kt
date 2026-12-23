package com.scooter1084.texts.helpers

import android.content.Context

/**
 * Remembers which chats are in the spam folder, locked, hidden or muted. Kept on the phone only.
 * A hidden chat is always locked as well, so everything that keeps a locked chat private covers it too.
 */
class ChatFlags(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val spamThreads: Set<Long> get() = read(KEY_SPAM)
    val lockedThreads: Set<Long> get() = read(KEY_LOCKED) + read(KEY_HIDDEN)
    val hiddenThreads: Set<Long> get() = read(KEY_HIDDEN)

    fun isSpam(threadId: Long) = threadId in spamThreads
    fun isLocked(threadId: Long) = threadId in lockedThreads
    fun isHidden(threadId: Long) = threadId in hiddenThreads

    /** The user moving a chat into Spam (or out of it). One the user put there themselves stays there until the user takes it out. */
    fun setSpam(threadId: Long, spam: Boolean) {
        write(KEY_SPAM, threadId, spam)
        write(KEY_SPAM_BY_USER, threadId, spam)
    }

    /**
     * The app moving a chat into Spam (the spam filter, a blocked word, a blocked or unknown number). It comes back
     * out by itself once the sender is in contacts or the user has written to them.
     */
    fun setSpamAutomatically(threadId: Long) = write(KEY_SPAM, threadId, true)

    /** Put in Spam by the user themselves (chats put there before this was noted count as put there by the app). */
    fun isSpamByUser(threadId: Long) = threadId in read(KEY_SPAM_BY_USER)

    fun setLocked(threadId: Long, locked: Boolean) = write(KEY_LOCKED, threadId, locked)

    /** Hiding also locks the chat; showing it again keeps the lock, which the user can remove separately. */
    fun setHidden(threadId: Long, hidden: Boolean) {
        if (hidden) setLocked(threadId, true)
        write(KEY_HIDDEN, threadId, hidden)
    }

    /** Until when this chat's notifications are off, or null when they are on. [MUTED_FOR_GOOD] means until switched back on. */
    fun mutedUntil(threadId: Long): Long? {
        val until = prefs.getLong(KEY_MUTE + threadId, 0L)
        return if (until > System.currentTimeMillis()) until else null
    }

    fun isMuted(threadId: Long) = mutedUntil(threadId) != null

    fun setMuted(threadId: Long, until: Long?) {
        if (until == null) prefs.edit().remove(KEY_MUTE + threadId).apply()
        else prefs.edit().putLong(KEY_MUTE + threadId, until).apply()
    }

    fun forgetThread(threadId: Long) {
        setSpam(threadId, false)
        setLocked(threadId, false)
        write(KEY_HIDDEN, threadId, false)
        setMuted(threadId, null)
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
        private const val KEY_SPAM_BY_USER = "spam_by_user"
        private const val KEY_LOCKED = "locked"
        private const val KEY_HIDDEN = "hidden"
        private const val KEY_MUTE = "mute_"
        const val MUTED_FOR_GOOD = Long.MAX_VALUE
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
