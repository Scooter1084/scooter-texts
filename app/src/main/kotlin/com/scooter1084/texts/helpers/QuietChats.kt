package com.scooter1084.texts.helpers

import android.app.Activity
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.chatFlags
import java.util.Calendar

/**
 * Quieting chats for a while (mute): their texts still arrive, just without a notification, for as
 * long as picked. Used from inside a chat, from a swipe on the chat list and from the chat list's
 * long-press menu.
 */
object QuietChats {
    private const val MORNING_HOUR = 8
    private const val HOUR_MILLIS = 60 * 60 * 1000L
    private const val EIGHT_HOURS = 8

    /** Asks how long, then quiets [threadIds]. [done] runs after one is picked. */
    fun pick(activity: Activity, threadIds: List<Long>, done: () -> Unit = {}) {
        val now = System.currentTimeMillis()
        val times = listOf(
            R.string.mute_1_hour to now + HOUR_MILLIS,
            R.string.mute_8_hours to now + EIGHT_HOURS * HOUR_MILLIS,
            R.string.mute_until_tomorrow to tomorrowMorning(),
            R.string.mute_for_good to ChatFlags.MUTED_FOR_GOOD,
        )
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(R.string.mute_title))
            var picked = false // a fast double tap picks only once
            ui.choices(box, times.map { activity.getString(it.first) }, -1) { index ->
                if (picked) return@choices
                picked = true
                close()
                threadIds.forEach { threadId ->
                    activity.chatFlags.setMuted(threadId, times[index].second)
                    activity.notificationManager.cancel(threadId.hashCode())
                }
                activity.toast(R.string.chat_muted)
                done()
            }
        }
    }

    /** Notifications back on for [threadIds]. */
    fun unquiet(activity: Activity, threadIds: List<Long>) {
        threadIds.forEach { activity.chatFlags.setMuted(it, null) }
        activity.toast(R.string.chat_unmuted)
    }

    fun tomorrowMorning(): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, MORNING_HOUR)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Today at 8 in the evening, or tomorrow's if that has passed. */
    fun tonight(): Long = Calendar.getInstance().apply {
        val now = timeInMillis
        set(Calendar.HOUR_OF_DAY, EVENING_HOUR)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis

    private const val EVENING_HOUR = 20
}
