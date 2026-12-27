package com.scooter1084.texts.link

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.SimpleContactsHelper
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.draftsDB
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.sendMessageForOutcome
import com.scooter1084.texts.models.Draft
import com.scooter1084.texts.receivers.HouseholdSendReceiver

/**
 * A text Household was told "yes" to waits for the Undo time first (Settings, Sending), with a notification
 * that says who it's going to and has an Undo button. Undo keeps the words as a draft in that chat; nothing goes.
 * If the phone restarts while a text is waiting, it is not sent: it becomes a draft.
 */
object HouseholdSends {
    private const val PREFS = "scooter_household_sends"
    private const val CHANNEL = "household_sending"
    private const val NOTIFICATION_BASE = 86_000_000
    private const val MIN_SECONDS = 5
    private const val LATE_MILLIS = 60_000L
    /** When its alarm finally comes: past its time by more than this, it is not sent (it is kept and the user is told). */
    private const val LATE_SEND_MILLIS = 10 * 60 * 1000L
    const val EXTRA_ID = "household_send_id"
    const val ACTION_SEND_NOW = "com.scooter1084.texts.HOUSEHOLD_SEND_NOW"
    const val ACTION_UNDO = "com.scooter1084.texts.HOUSEHOLD_UNDO"

    private class Waiting(val number: String, val body: String, val subId: Int?, val at: Long, val said: String)

    private val lock = Any()

    /** True when the Undo notification can really be seen. */
    fun undoCanShow(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CHANNEL)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Reads and forgets a waiting text in one step, so Undo and the timer can't both have it. */
    private fun take(context: Context, id: Int): Waiting? = synchronized(lock) {
        read(context, id)?.also { forget(context, id) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Holds the text for the Undo time (at least [MIN_SECONDS]). Returns true once it is waiting. */
    fun hold(context: Context, number: String, body: String, subId: Int?, said: String = body): Boolean {
        // no Undo button could be shown (notifications off): nothing waits to go unseen
        if (!undoCanShow(context)) return false
        // never straight out: with Undo off it still waits a few seconds, so there's time to stop it
        val seconds = maxOf(context.config.undoSendSeconds, MIN_SECONDS)
        val id = (System.currentTimeMillis() % 1_000_000).toInt()
        val at = System.currentTimeMillis() + seconds * 1000L
        prefs(context).edit()
            .putString("${id}_number", number)
            .putString("${id}_body", body)
            .putString("${id}_said", said)
            .putInt("${id}_sub", subId ?: -1)
            .putLong("${id}_at", at)
            .commit()
        arm(context, id, at)
        showWaiting(context, id, number, body, seconds)
        return true
    }

    private fun read(context: Context, id: Int): Waiting? {
        val p = prefs(context)
        val number = p.getString("${id}_number", null) ?: return null
        val body = p.getString("${id}_body", null) ?: return null
        val sub = p.getInt("${id}_sub", -1)
        return Waiting(number, body, sub.takeIf { it != -1 }, p.getLong("${id}_at", 0L), p.getString("${id}_said", null) ?: body)
    }

    private fun forget(context: Context, id: Int) {
        prefs(context).edit()
            .remove("${id}_number").remove("${id}_body").remove("${id}_sub").remove("${id}_at").remove("${id}_said")
            .commit()
    }

    private fun waitingIds(context: Context) =
        prefs(context).all.keys.filter { it.endsWith("_number") }.mapNotNull { it.substringBefore('_').toIntOrNull() }

    /**
     * The Undo time is up: send it now (unless the switch was turned off meanwhile; then it becomes a draft).
     * Long past its time (the alarm came late: exact alarms off, or the phone asleep) it is never sent late:
     * it is kept as a draft and the user is told.
     */
    fun sendNow(context: Context, id: Int) {
        val waiting = take(context, id) ?: return
        context.notificationManager.cancel(NOTIFICATION_BASE + id)
        if (!context.config.householdMaySend) {
            keepAsDraft(context, waiting)
            return
        }
        val threadId = context.getThreadId(waiting.number)
        if (System.currentTimeMillis() > waiting.at + LATE_SEND_MILLIS) {
            keepAsDraft(context, waiting)
            tellNotSent(context, waiting, threadId)
            return
        }
        // a text of the user's still waiting its Undo time in that chat goes first, so they arrive in the order written
        if (threadId != 0L) {
            try {
                ChatSends.waitingIn(context, threadId)?.let { ChatSends.sendNow(context, it.id, onScreen = false) }
            } catch (_: Throwable) {
            }
        }
        val outcome = try {
            context.sendMessageForOutcome(
                text = waiting.body,
                addresses = listOf(waiting.number),
                subId = waiting.subId,
                attachments = emptyList(),
                showErrors = false
            )
        } catch (_: Throwable) {
            SendOutcome.FAILED
        }
        if (outcome == SendOutcome.HANDED_OFF) {
            TextLink.afterSent(context, waiting.number, waiting.said)
        } else {
            keepAsDraft(context, waiting)
            tellNotSent(context, waiting, threadId)
        }
    }

    private fun tellNotSent(context: Context, waiting: Waiting, threadId: Long) {
        try {
            context.notificationHelper.showSendingFailedNotification(waiting.number, threadId)
        } catch (_: Throwable) {
            // notifications can't be shown: the draft is still there
        }
    }

    /** Undo: nothing is sent, and the words wait as a draft in that chat. */
    fun undo(context: Context, id: Int) {
        val waiting = take(context, id) ?: return
        alarmManager(context).cancel(alarmIntent(context, id))
        context.notificationManager.cancel(NOTIFICATION_BASE + id)
        keepAsDraft(context, waiting)
        context.toast(R.string.household_send_undone)
    }

    /** After a restart nothing waiting is sent; after an update or a clock change the wait carries on. */
    fun afterRestartOrUpdate(context: Context, phoneRestarted: Boolean) {
        waitingIds(context).forEach { id ->
            val waiting = read(context, id) ?: return@forEach
            // after a restart, or long past its time (the app was stopped meanwhile): never sent late
            if (phoneRestarted || System.currentTimeMillis() > waiting.at + LATE_MILLIS) {
                take(context, id) ?: return@forEach
                keepAsDraft(context, waiting)
            } else {
                arm(context, id, waiting.at)
            }
        }
    }

    private fun keepAsDraft(context: Context, waiting: Waiting) {
        val threadId = context.getThreadId(waiting.number)
        if (threadId == 0L) return
        val existing = context.draftsDB.getDraftById(threadId)?.body.orEmpty()
        // the user's own draft stays, and Household's words go ahead of it: nothing is dropped
        val body = when {
            existing.isBlank() -> waiting.body
            existing == waiting.body || existing.startsWith("${waiting.body} ") -> existing
            else -> "${waiting.body} $existing"
        }
        context.draftsDB.insertOrUpdate(Draft(threadId = threadId, body = body, date = System.currentTimeMillis()))
        // only a draft that is Household's alone is Household's to clear later
        if (body == waiting.body) TextLink.markHouseholdDraft(context, threadId, waiting.body)
        refreshConversations()
    }

    private fun alarmManager(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun receiverIntent(context: Context, id: Int, action: String): PendingIntent {
        val intent = Intent(context, HouseholdSendReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id)
        val code = if (action == ACTION_UNDO) id * 2 + 1 else id * 2
        return PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun alarmIntent(context: Context, id: Int) = receiverIntent(context, id, ACTION_SEND_NOW)

    private fun arm(context: Context, id: Int, at: Long) {
        val whenAt = maxOf(at, System.currentTimeMillis() + 500)
        val pending = alarmIntent(context, id)
        try {
            AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager(context), AlarmManager.RTC_WAKEUP, whenAt, pending)
        } catch (_: SecurityException) {
            alarmManager(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenAt, pending)
        }
    }

    private fun showWaiting(context: Context, id: Int, number: String, body: String, seconds: Int) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.household_send_channel), NotificationManager.IMPORTANCE_HIGH)
        )
        val who = try {
            SimpleContactsHelper(context).getNameFromPhoneNumber(number)
        } catch (_: Exception) {
            number
        }
        val title = context.getString(R.string.household_send_title, who, seconds)
        val publicVersion = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_messenger)
            .setContentTitle(context.getString(R.string.household_send_title_private))
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOngoing(true)
            .addAction(0, context.getString(R.string.undo), receiverIntent(context, id, ACTION_UNDO))
            .build()
        manager.notify(NOTIFICATION_BASE + id, notification)
    }
}
