package com.scooter1084.texts.helpers

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.AlarmManagerCompat
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.json.JSONArray
import org.json.JSONObject
import com.scooter1084.texts.extensions.draftsDB
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.sendMessageForOutcome
import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.Draft
import com.scooter1084.texts.receivers.ChatSendReceiver

/**
 * A text waiting its Undo time (Settings, Sending) is kept here, not only on the chat screen, so it still goes
 * when its time is up after Back, turning the phone, or closing the app. Coming back in time, Undo is still
 * there. An alarm sends it if the chat isn't open; the chat sends it itself when it is. Whichever comes first
 * takes it, so it can never go twice. If the phone restarts while it waits, it is not sent: it becomes a draft.
 */
object ChatSends {
    private const val PREFS = "scooter_chat_sends"
    private const val KEY = "waiting_"
    /** Past its time by more than this (the alarm was lost, e.g. the app was force stopped): kept as a draft. */
    private const val LATE_MILLIS = 10 * 60 * 1000L
    const val EXTRA_ID = "chat_send_id"
    const val ACTION_SEND = "com.scooter1084.texts.CHAT_SEND_NOW"

    const val KIND_TEXT = 0
    const val KIND_REACTION = 1

    data class Waiting(
        val id: Int,
        val kind: Int,
        val threadId: Long,
        val addresses: List<String>,
        /** What goes out (accents taken off if that's switched on). */
        val text: String,
        /** What was typed, for Undo and for a draft. */
        val typed: String,
        val subId: Int,
        val resend: Long?,
        /** How it shows at the bottom of the chat while it waits. */
        val preview: String,
        val files: List<KeptFiles.Kept>,
        val at: Long,
    )

    /** What happened when its time came. */
    class Result(val waiting: Waiting, val outcome: SendOutcome)

    private val lock = Any()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Keeps [waiting] until [Waiting.at] and sets the alarm. Its photos are copied meanwhile. */
    fun hold(context: Context, waiting: Waiting): Waiting {
        val app = context.applicationContext
        val held = waiting.copy(id = newId(app))
        synchronized(lock) { write(app, held) }
        arm(app, held.id, held.at)
        if (held.files.isNotEmpty()) {
            ensureBackgroundThread {
                val kept = KeptFiles.keep(app, held.files)
                synchronized(lock) {
                    // only if it's still waiting (not sent or undone meanwhile)
                    if (read(app, held.id) != null) write(app, held.copy(files = kept))
                }
            }
        }
        return held
    }

    private fun newId(context: Context): Int {
        var id = (System.currentTimeMillis() % 1_000_000_000).toInt()
        while (prefs(context).contains(KEY + id)) id++
        return id
    }

    /** The text waiting in this chat, if one is (the earliest, if somehow more). */
    fun waitingIn(context: Context, threadId: Long): Waiting? =
        all(context).filter { it.threadId == threadId }.minByOrNull { it.at }

    /** Undo: it is not sent. Null if it already went. */
    fun undo(context: Context, id: Int): Waiting? {
        val waiting = take(context, id) ?: return null
        alarmManager(context).cancel(alarmIntent(context, id))
        return waiting
    }

    /**
     * Sends it now (its time is up, or the next text is being sent). Null if it was already sent or undone.
     * [onScreen]: the open chat handles a failure itself (it puts the text back in the box). Otherwise a text
     * that couldn't go, or is long past its time, waits as a draft with a "not sent" notification.
     */
    fun sendNow(context: Context, id: Int, onScreen: Boolean): Result? {
        val app = context.applicationContext
        val waiting = take(app, id) ?: return null
        alarmManager(app).cancel(alarmIntent(app, id))
        // long past its time: never sent late (the open chat puts it back in the box)
        if (System.currentTimeMillis() > waiting.at + LATE_MILLIS) {
            if (!onScreen) notSent(app, waiting)
            return Result(waiting, SendOutcome.FAILED)
        }
        val attachments = waiting.files.map { Attachment(null, -1L, it.uri, it.mimetype, 0, 0, it.filename) }
        val outcome = try {
            app.sendMessageForOutcome(
                text = waiting.text,
                addresses = waiting.addresses,
                subId = waiting.subId,
                attachments = attachments,
                messageId = waiting.resend,
                showErrors = onScreen,
            )
        } catch (_: Exception) {
            SendOutcome.FAILED
        } catch (_: Error) {
            SendOutcome.FAILED
        }
        if (outcome != SendOutcome.HANDED_OFF && !onScreen) notSent(app, waiting)
        refreshMessages()
        refreshConversations()
        return Result(waiting, outcome)
    }

    /** After a restart nothing waiting is sent (it becomes a draft); after an update or a clock change the wait carries on. */
    fun afterRestartOrUpdate(context: Context, phoneRestarted: Boolean) {
        val app = context.applicationContext
        all(app).forEach { waiting ->
            if (phoneRestarted || System.currentTimeMillis() > waiting.at + LATE_MILLIS) {
                take(app, waiting.id)?.let { keepAsDraft(app, it) }
            } else {
                arm(app, waiting.id, waiting.at)
            }
        }
    }

    fun allUris(context: Context): List<String> = all(context).flatMap { it.files }.map { it.uri }

    private fun notSent(context: Context, waiting: Waiting) {
        keepAsDraft(context, waiting)
        if (waiting.kind == KIND_TEXT) {
            val who = try {
                waiting.addresses.joinToString(", ") { SimpleContactsHelper(context).getNameFromPhoneNumber(it) }
            } catch (_: Exception) {
                waiting.addresses.joinToString(", ")
            }
            context.notificationHelper.showSendingFailedNotification(who, waiting.threadId)
        }
    }

    /** The words (ahead of a draft already there) and the photos wait in the chat's message box. A reaction is just dropped. */
    fun keepAsDraft(context: Context, waiting: Waiting) {
        if (waiting.kind != KIND_TEXT || waiting.threadId == 0L) return
        try {
            if (waiting.typed.isNotEmpty()) {
                val existing = context.draftsDB.getDraftById(waiting.threadId)?.body.orEmpty()
                val body = when {
                    existing.isBlank() -> waiting.typed
                    existing.contains(waiting.typed) -> existing
                    else -> "${waiting.typed} $existing"
                }
                context.draftsDB.insertOrUpdate(Draft(threadId = waiting.threadId, body = body, date = System.currentTimeMillis()))
            }
            DraftFiles.add(context, waiting.threadId, waiting.files)
        } catch (_: Exception) {
        }
        refreshConversations()
    }

    /** Reads and forgets it in one step, so Undo, the chat and the alarm can't all have it. */
    private fun take(context: Context, id: Int): Waiting? = synchronized(lock) {
        read(context, id)?.also { prefs(context).edit().remove(KEY + id).commit() }
    }

    private fun all(context: Context): List<Waiting> =
        prefs(context).all.keys.mapNotNull { it.removePrefix(KEY).toIntOrNull() }.mapNotNull { read(context, it) }

    private fun write(context: Context, w: Waiting) {
        val json = JSONObject()
            .put("kind", w.kind)
            .put("thread", w.threadId)
            .put("addresses", JSONArray(w.addresses))
            .put("text", w.text)
            .put("typed", w.typed)
            .put("sub", w.subId)
            .put("resend", w.resend ?: -1L)
            .put("preview", w.preview)
            .put("files", KeptFiles.toJson(w.files))
            .put("at", w.at)
        prefs(context).edit().putString(KEY + w.id, json.toString()).commit()
    }

    private fun read(context: Context, id: Int): Waiting? = try {
        prefs(context).getString(KEY + id, null)?.let { JSONObject(it) }?.let { o ->
            val addresses = o.getJSONArray("addresses").let { a -> (0 until a.length()).map { a.getString(it) } }
            Waiting(
                id = id,
                kind = o.optInt("kind", KIND_TEXT),
                threadId = o.getLong("thread"),
                addresses = addresses,
                text = o.getString("text"),
                typed = o.optString("typed"),
                subId = o.optInt("sub", -1),
                resend = o.optLong("resend", -1L).takeIf { it != -1L },
                preview = o.optString("preview"),
                files = KeptFiles.fromJson(o.optJSONArray("files")),
                at = o.getLong("at"),
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun alarmManager(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun alarmIntent(context: Context, id: Int): PendingIntent {
        val intent = Intent(context, ChatSendReceiver::class.java).setAction(ACTION_SEND).putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun arm(context: Context, id: Int, at: Long) {
        val whenAt = maxOf(at, System.currentTimeMillis() + 500)
        val pending = alarmIntent(context, id)
        try {
            AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager(context), AlarmManager.RTC_WAKEUP, whenAt, pending)
        } catch (_: SecurityException) {
            // exact alarms not allowed: Android sends it within a few seconds of its time instead
            alarmManager(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenAt, pending)
        }
    }
}
