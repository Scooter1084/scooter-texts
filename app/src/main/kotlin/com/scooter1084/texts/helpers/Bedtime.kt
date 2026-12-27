package com.scooter1084.texts.helpers

import android.content.Context
import com.scooter1084.texts.extensions.config
import java.util.Calendar

/**
 * Bedtime quiet (Settings › Notifications, off until switched on): for a set time each night, texts still come in
 * and show in the pull-down, but without a sound, a buzz or a pop-up banner. Pinned chats (the Favorites) can
 * still ring. Asked for in December 2026, "as an option".
 */
object Bedtime {
    const val DEFAULT_START = 22 * 60
    const val DEFAULT_END = 7 * 60

    /** True when [minute] (after midnight) is inside the quiet time from [start] to [end], which may cross midnight. */
    fun inQuietTime(minute: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> minute in start until end
        else -> minute >= start || minute < end
    }

    /** True when a text in [threadId] should come in quietly right now. */
    fun silences(context: Context, threadId: Long, now: Calendar = Calendar.getInstance()): Boolean {
        val config = context.config
        if (!config.bedtimeQuiet) return false
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        if (!inQuietTime(minute, config.bedtimeStart, config.bedtimeEnd)) return false
        return !(config.bedtimePinnedRing && config.pinnedConversations.contains(threadId.toString()))
    }

    /** [minute] after midnight as the phone shows times, like "10:00 PM". */
    fun label(context: Context, minute: Int): String {
        val at = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
        }
        return android.text.format.DateFormat.getTimeFormat(context).format(at.time)
    }
}
