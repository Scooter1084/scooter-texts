package com.scooter1084.texts.helpers

/**
 * Which chat is on the screen right now (0 for none). A text arriving in that chat makes no
 * pop-up, sound or buzz: you're already looking at it. Once the screen turns off or you leave
 * the chat, texts notify as usual again.
 */
object OpenChat {
    @Volatile
    var threadId = 0L
        private set

    fun shown(threadId: Long) {
        this.threadId = threadId
    }

    /** Only clears when it's the same chat, so a pop-up closing doesn't forget a chat that's still open. */
    fun left(threadId: Long) {
        if (this.threadId == threadId) this.threadId = 0L
    }

    fun isOpen(threadId: Long) = threadId != 0L && this.threadId == threadId
}
