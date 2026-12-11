package com.scooter1084.texts.helpers

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.core.app.AlarmManagerCompat
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.receivers.NoReplyReceiver

data class NoReplyReminder(val threadId: Long, val who: String, val text: String, val sentAt: Long, val at: Long)

/**
 * "Remind me if they don't reply": at the chosen time, if nothing has come in from that chat since
 * the text was sent, a reminder appears. If they replied, nothing happens. One per chat. Kept on the phone only.
 */
class NoReplyReminders(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun set(threadId: Long, who: String, text: String, sentAt: Long, at: Long) {
        val json = JSONObject()
            .put("who", who)
            .put("text", text.take(MAX_TEXT))
            .put("sentAt", sentAt)
            .put("at", at)
        prefs.edit().putString(KEY + threadId, json.toString()).apply()
        schedule(NoReplyReminder(threadId, who, text, sentAt, at))
    }

    fun get(threadId: Long): NoReplyReminder? = try {
        prefs.getString(KEY + threadId, null)?.let { JSONObject(it) }?.let {
            NoReplyReminder(threadId, it.optString("who"), it.optString("text"), it.getLong("sentAt"), it.getLong("at"))
        }
    } catch (_: Exception) {
        null
    }

    fun has(threadId: Long) = get(threadId) != null

    fun cancel(threadId: Long) {
        prefs.edit().remove(KEY + threadId).apply()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(threadId))
    }

    fun rescheduleAll() {
        prefs.all.keys.filter { it.startsWith(KEY) }
            .mapNotNull { it.removePrefix(KEY).toLongOrNull() }
            .mapNotNull { get(it) }
            .forEach { schedule(it) }
    }

    /** Called when the time arrives: reminds only if nothing came in from that chat since the text went out. */
    fun fire(threadId: Long) {
        val reminder = get(threadId) ?: return
        prefs.edit().remove(KEY + threadId).apply()
        if (hasReplySince(threadId, reminder.sentAt)) return
        val flags = ChatFlags(context)
        val who = if (flags.isHidden(threadId)) context.getString(R.string.hidden_chat_sender) else reminder.who
        val body = if (flags.isLocked(threadId) || reminder.text.isBlank()) {
            context.getString(R.string.reminder_open_chat)
        } else {
            context.getString(R.string.no_reply_body, reminder.text)
        }
        Reminders(context).notify(NOTIFICATION_BASE + (threadId % NOTIFICATION_RANGE).toInt(), threadId, context.getString(R.string.no_reply_title, who), body)
    }

    private fun hasReplySince(threadId: Long, sentAt: Long): Boolean {
        val resolver = context.contentResolver
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ? AND ${Telephony.Sms.DATE} > ?",
                arrayOf(threadId.toString(), Telephony.Sms.MESSAGE_TYPE_INBOX.toString(), sentAt.toString()),
                null
            )?.use { if (it.count > 0) return true }
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID),
                "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.MESSAGE_BOX} = ? AND ${Telephony.Mms.DATE} > ?",
                arrayOf(threadId.toString(), Telephony.Mms.MESSAGE_BOX_INBOX.toString(), (sentAt / 1000).toString()),
                null
            )?.use { if (it.count > 0) return true }
        } catch (_: Exception) {
            // if the phone's text store can't be read, reminding is the safer choice
        }
        return false
    }

    private fun pendingIntent(threadId: Long): PendingIntent {
        val intent = Intent(context, NoReplyReceiver::class.java).putExtra(THREAD_ID, threadId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, REQUEST_BASE + (threadId % NOTIFICATION_RANGE).toInt(), intent, flags)
    }

    private fun schedule(reminder: NoReplyReminder) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = maxOf(reminder.at, System.currentTimeMillis() + 1000)
        try {
            AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager, AlarmManager.RTC_WAKEUP, at, pendingIntent(reminder.threadId))
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent(reminder.threadId))
        }
    }

    companion object {
        private const val PREFS = "no_reply_reminders"
        private const val KEY = "thread_"
        private const val MAX_TEXT = 200
        private const val NOTIFICATION_BASE = 800_000
        private const val REQUEST_BASE = 900_000
        private const val NOTIFICATION_RANGE = 90_000L
    }
}
