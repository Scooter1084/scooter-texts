package com.scooter1084.texts.messaging

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.AlarmManagerCompat
import com.scooter1084.texts.helpers.LateScheduledText
import com.scooter1084.texts.helpers.SCHEDULED_MESSAGE_ID
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.receivers.ScheduledMessageReceiver

/**
 * All things related to scheduled messages are here.
 */

fun Context.getScheduleSendPendingIntent(message: Message): PendingIntent {
    val intent = Intent(this, ScheduledMessageReceiver::class.java)
    intent.putExtra(THREAD_ID, message.threadId)
    intent.putExtra(SCHEDULED_MESSAGE_ID, message.id)

    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(this, message.id.toInt(), intent, flags)
}

fun Context.scheduleMessage(message: Message) {
    // Being sent right now (the app starting sets every alarm again, and its own alarm may be what started it),
    // or the app stopped part-way through sending it: never set to go again, so it can't go twice. A left-over
    // one stays in the chat, and the user is told once to check it.
    if (ScheduledSends.isClaimed(this, message.id)) {
        if (ScheduledSends.isLeftover(this, message.id)) LateScheduledText.tellMaybeSent(this, message)
        return
    }

    val pendingIntent = getScheduleSendPendingIntent(message)
    val triggerAtMillis = message.millis()

    val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
    try {
        AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager, AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
    } catch (_: SecurityException) {
        // "Alarms & reminders" is off for the app: Android can't promise the exact minute then, but it still
        // sends it (within a few minutes of the time) instead of never
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
    }
}

fun Context.cancelScheduleSendPendingIntent(messageId: Long) {
    val intent = Intent(this, ScheduledMessageReceiver::class.java)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    PendingIntent.getBroadcast(this, messageId.toInt(), intent, flags).cancel()
}

/**
 * A scheduled text is claimed, in one step, before it is sent, and only let go once its scheduled copy is gone
 * (or the send failed and it stays scheduled). So its alarm, the same alarm set again when the app starts, and
 * Send now in the chat can never send it twice. The claim is also written down: if the app stops part-way
 * through sending, the text is not sent again by itself; the user is told to check the chat instead.
 */
object ScheduledSends {
    private const val PREFS = "scooter_scheduled_sending"
    private const val KEY = "sending"

    /** Claimed by this run of the app. */
    private val sendingNow = HashSet<Long>()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun stored(context: Context): Set<String> = prefs(context).getStringSet(KEY, null)?.toSet().orEmpty()

    private fun store(context: Context, ids: Set<String>) {
        prefs(context).edit().putStringSet(KEY, HashSet(ids)).commit()
    }

    /**
     * True when this caller may send it now. [takeLeftover]: the user chose Send now on one the app stopped part-way
     * through sending, so it may go (but never while it is being sent right now).
     */
    fun claim(context: Context, messageId: Long, takeLeftover: Boolean = false): Boolean = synchronized(sendingNow) {
        if (messageId in sendingNow) return@synchronized false
        val ids = stored(context)
        if (!takeLeftover && messageId.toString() in ids) return@synchronized false
        sendingNow.add(messageId)
        store(context, ids + messageId.toString())
        true
    }

    /** Its scheduled copy is gone, or the send failed and it stays scheduled. */
    fun release(context: Context, messageId: Long) {
        synchronized(sendingNow) {
            sendingNow.remove(messageId)
            val ids = stored(context)
            if (messageId.toString() in ids) store(context, ids - messageId.toString())
        }
    }

    fun isClaimed(context: Context, messageId: Long): Boolean = synchronized(sendingNow) {
        messageId in sendingNow || messageId.toString() in stored(context)
    }

    /** Claimed by a run of the app that stopped part-way through sending it: it may or may not have gone. */
    fun isLeftover(context: Context, messageId: Long): Boolean = synchronized(sendingNow) {
        messageId !in sendingNow && messageId.toString() in stored(context)
    }

    /** The user scheduled it again themselves (after changing it): a left-over claim doesn't keep it from going. */
    fun forgetLeftover(context: Context, messageId: Long) {
        synchronized(sendingNow) {
            if (messageId in sendingNow) return
            val ids = stored(context)
            if (messageId.toString() in ids) store(context, ids - messageId.toString())
        }
    }
}
