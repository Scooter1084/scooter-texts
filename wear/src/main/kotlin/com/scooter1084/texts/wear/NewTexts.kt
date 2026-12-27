package com.scooter1084.texts.wear

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Passes on that a new text came, from [StateListenerService] to the chat open on screen (see [WatchModel]). */
object NewTexts {
    /** A new text came, but the phone only said that one did, not in which chat. */
    const val SOME_CHAT = 0L

    private const val KEPT = 16
    private val news = MutableSharedFlow<Long>(extraBufferCapacity = KEPT, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The chat each new text is in, or [SOME_CHAT]. */
    val arrived = news.asSharedFlow()

    fun tell(thread: Long) {
        news.tryEmit(thread)
    }
}
