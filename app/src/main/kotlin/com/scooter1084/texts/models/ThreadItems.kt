package com.scooter1084.texts.models

/**
 * Thread item representations for the main thread recyclerview. [Message] is also a [ThreadItem]
 */
sealed class ThreadItem {
    data class ThreadDateTime(val date: Int, val simID: String) : ThreadItem()
    data class ThreadError(val messageId: Long, val messageText: String, val isMms: Boolean = false) : ThreadItem()
    data class ThreadSent(val messageId: Long, val delivered: Boolean) : ThreadItem()
    data class ThreadSending(val messageId: Long) : ThreadItem()

    /** The line above the texts that came while you were away: "3 new texts". */
    data class ThreadNewLine(val count: Int) : ThreadItem()

    /** A text still in its Undo time: shown at the bottom of the chat with a small Undo under it. */
    data class ThreadWaiting(val text: String) : ThreadItem()
}
