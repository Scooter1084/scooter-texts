package com.scooter1084.texts.helpers

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.json.JSONArray
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.extensions.draftsDB
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.messaging.GroupStandIns
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.SendReport
import com.scooter1084.texts.messaging.partlySentNote
import com.scooter1084.texts.messaging.sendMessageForReport
import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.Draft
import com.scooter1084.texts.receivers.ChatSendReceiver

/**
 * A text waiting its Undo time (Settings, Sending) is kept here, not only on the chat screen, so it still goes
 * when its time is up after Back, turning the phone, or closing the app. Coming back in time, Undo is still
 * there. The open chat sends it itself, right on time; an alarm a moment later is the backstop for when the
 * chat isn't open. Whichever comes first marks it "sending", so it can never go twice, and it is only forgotten
 * once it was handed to the phone or kept as a draft. If the phone restarts while it waits, it is not sent: it
 * becomes a draft, with a notification. If the app stops while it is being sent, it becomes a draft with a
 * "may not have been sent" notification the next time the app starts.
 */
object ChatSends {
    private const val PREFS = "scooter_chat_sends"
    private const val KEY = "waiting_"
    /** Past its time by more than this (the alarm was lost, e.g. the app was force stopped): kept as a draft. */
    private const val LATE_MILLIS = 10 * 60 * 1000L
    /** The alarm goes this long after the text's time: an open chat sends it itself, on time. */
    private const val BACKSTOP_MILLIS = 2_000L
    private const val CHECK_CHANNEL = "scooter_send_check"
    private const val CHECK_NOTIFICATION_BASE = 87_000_000
    private const val CHECK_NOTIFICATION_SPREAD = 1_000_000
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
        /** The phone's restart count when it was held (-1 if unknown): a different one means the phone restarted since. */
        val boot: Int = -1,
        /** Being handed to the phone (or the app stopped while it was). */
        val sending: Boolean = false,
    )

    /**
     * What happened when its time came. When only part of it went, [waiting] is just what didn't go (kept as the
     * chat's draft, and put back in the box like a text that couldn't go), [outcome] is FAILED for that part, and
     * [report] says what went. What went is never in it, so nothing goes twice.
     */
    class Result(val waiting: Waiting, val outcome: SendOutcome, val report: SendReport? = null) {
        /** Some of it went, but not all of it. */
        val partly: Boolean get() = report?.partly == true
    }

    private val lock = Any()

    /** Texts this run of the app is sending right now (a "sending" one not in here was left by a run that stopped). */
    private val inFlight = HashSet<Int>()

    /** Open chats, told when one of their texts went or was kept as a draft somewhere else (see [watch]). */
    private val watchers = mutableListOf<(Result) -> Unit>()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Keeps [waiting] until [Waiting.at] and sets the alarm. Its photos are copied meanwhile. */
    fun hold(context: Context, waiting: Waiting): Waiting {
        val app = context.applicationContext
        val held = synchronized(lock) {
            waiting.copy(id = newId(app), boot = bootCount(app), sending = false).also { write(app, it) }
        }
        arm(app, held.id, held.at)
        if (held.files.isNotEmpty()) {
            ensureBackgroundThread {
                try {
                    val kept = KeptFiles.keep(app, held.files)
                    synchronized(lock) {
                        // only if it's still waiting (not sent, being sent or undone meanwhile)
                        val now = read(app, held.id)
                        if (now != null && !now.sending) write(app, now.copy(files = kept))
                    }
                } catch (_: Throwable) {
                    // the photos are kept when it is sent instead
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

    /** The text waiting in this chat, if one is (the earliest, if somehow more). One being sent isn't waiting any more. */
    fun waitingIn(context: Context, threadId: Long): Waiting? =
        all(context).filter { it.threadId == threadId && !it.sending }.minByOrNull { it.at }

    /** Undo: it is not sent. Null if it already went or is going. */
    fun undo(context: Context, id: Int): Waiting? {
        val app = context.applicationContext
        val waiting = synchronized(lock) {
            read(app, id)?.takeIf { !it.sending }?.also { remove(app, id) }
        } ?: return null
        alarmManager(app).cancel(alarmIntent(app, id))
        return waiting
    }

    /**
     * Sends it now (its time is up, or the next text is being sent). Null if it was already sent, is being sent,
     * or was undone. A text that can't go (or is long past its time, or the phone restarted since) is always kept
     * as the chat's draft. One that only partly went keeps only what didn't go (see [Result]). [onScreen]: the chat
     * is really showing and puts it back in its box itself; otherwise a notification says so too, and an open chat
     * is told through [watch].
     */
    fun sendNow(context: Context, id: Int, onScreen: Boolean): Result? {
        val app = context.applicationContext
        val waiting = claim(app, id) ?: return null
        alarmManager(app).cancel(alarmIntent(app, id))
        var result = Result(waiting, SendOutcome.FAILED)
        // never sent late: after a restart, or long past its time (the alarm was lost)
        val tooLate = restartedSince(waiting, bootCount(app), phoneRestarted = false) ||
            System.currentTimeMillis() > waiting.at + LATE_MILLIS
        try {
            if (!tooLate) result = send(app, waiting, onScreen)
        } catch (_: Throwable) {
            // stays FAILED: kept as a draft below
        }
        val failed = result.outcome != SendOutcome.HANDED_OFF
        if (failed) {
            if (result.partly) {
                // only what didn't go is kept from now on: if the app stops before it's a draft, only that comes back
                synchronized(lock) {
                    if (read(app, id) != null) write(app, result.waiting.copy(sending = true))
                }
            }
            // the draft is written first; only then is it forgotten here (if the app stops in between, it is
            // found again the next time the app starts)
            keepAsDraft(app, result.waiting) { done(app, id) }
            if (result.partly) {
                tellWhatDidNotGo(app, result, onScreen)
            } else if (onScreen) {
                if (tooLate && result.waiting.kind == KIND_TEXT) app.toast(R.string.chat_send_kept_in_box)
            } else {
                tellNotSent(app, result.waiting)
            }
        } else {
            done(app, id)
        }
        if (!onScreen) tellWatchers(result)
        refreshMessages()
        refreshConversations()
        return result
    }

    private fun send(app: Context, waiting: Waiting, onScreen: Boolean): Result {
        // the photos are kept first if the copy started when it was held isn't done: a photo from the gallery
        // can't be read any more once the chat that picked it is gone
        val files = KeptFiles.keep(app, waiting.files)
        val sent = waiting.copy(files = files)
        val attachments = files.map { Attachment(null, -1L, it.uri, it.mimetype, 0, 0, it.filename) }
        val report = app.sendMessageForReport(
            text = sent.text,
            addresses = sent.addresses,
            subId = sent.subId,
            attachments = attachments,
            messageId = sent.resend,
            showErrors = onScreen,
        )
        if (!report.partly) {
            // a group text that went to nobody shows as not sent in the group chat: sent again from the box, it goes in
            // that place (only to the people whose copy didn't go), never as a second copy
            val kept = if (report.retryIn != null) sent.copy(resend = report.retryIn) else sent
            return Result(kept, report.outcome, report)
        }
        // Only part of it went. Only what didn't go is kept to send again, never what went, so nothing goes twice:
        // the photos and files that didn't go, and the words when they didn't (they go with the last photo). A group
        // text that didn't reach everyone keeps nothing: from here it could only go to the whole chat again.
        val left = sent.copy(
            text = if (report.wordsSent) "" else sent.text,
            typed = if (report.wordsSent) "" else sent.typed,
            files = report.filesNotSent.mapNotNull { files.getOrNull(it) },
            resend = null,
        )
        return Result(left, SendOutcome.FAILED, report)
    }

    /**
     * When the app starts: every text still waiting is looked at. One still in time waits on (its alarm is set
     * again); one long past its time, or from before the phone restarted, becomes a draft with a "not sent"
     * notification; one the app stopped in the middle of sending becomes a draft with a "may not have been
     * sent" notification. A group text's copy in the group chat still saying "Sending…" (the app stopped before the
     * phone reported back) shows how it went.
     */
    fun afterAppStart(context: Context) {
        val app = context.applicationContext
        try {
            GroupStandIns.afterAppStart(app)
        } catch (_: Throwable) {
            // looked at again the next time
        }
        sweep(app, phoneRestarted = false)
    }

    /** After a restart nothing waiting is sent (it becomes a draft, and the user is told); after an update or a clock change the wait carries on. */
    fun afterRestartOrUpdate(context: Context, phoneRestarted: Boolean) = sweep(context.applicationContext, phoneRestarted)

    /** Never throws: it runs on a bare thread when the app starts. */
    private fun sweep(app: Context, phoneRestarted: Boolean) {
        val boot = bootCount(app)
        val kept = try {
            all(app)
        } catch (_: Throwable) {
            emptyList<Waiting>()
        }
        kept.forEach { found ->
            try {
                if (found.sending) {
                    keepLeftover(app, found.id)
                } else if (restartedSince(found, boot, phoneRestarted) || System.currentTimeMillis() > found.at + LATE_MILLIS) {
                    val waiting = claim(app, found.id) ?: return@forEach
                    alarmManager(app).cancel(alarmIntent(app, waiting.id))
                    keepAsDraft(app, waiting) { done(app, waiting.id) }
                    tellNotSent(app, waiting)
                    tellWatchers(Result(waiting, SendOutcome.FAILED))
                } else {
                    arm(app, found.id, found.at)
                }
            } catch (_: Throwable) {
                // looked at again the next time
            }
        }
        try {
            refreshConversations()
        } catch (_: Throwable) {
        }
    }

    /** One left "sending" by a run of the app that stopped part-way: it may or may not have gone. */
    private fun keepLeftover(app: Context, id: Int) {
        val leftover = synchronized(lock) {
            // still being sent by this run of the app: left alone
            if (id in inFlight) return@synchronized null
            read(app, id)?.takeIf { it.sending }?.also { inFlight.add(id) }
        } ?: return
        keepAsDraft(app, leftover) { done(app, id) }
        tellMaybeSent(app, leftover)
        tellWatchers(Result(leftover, SendOutcome.FAILED))
    }

    fun allUris(context: Context): List<String> = all(context).flatMap { it.files }.map { it.uri }

    /**
     * An open chat is told here when one of its texts went, or couldn't go and was kept as a draft, while it was
     * handled somewhere else (the alarm, the start of the app, a reply from a notification or the watch). Called
     * off the screen's thread. Stop with [unwatch].
     */
    fun watch(onResult: (Result) -> Unit) {
        synchronized(watchers) { watchers.add(onResult) }
    }

    fun unwatch(onResult: (Result) -> Unit) {
        synchronized(watchers) { watchers.removeAll { it === onResult } }
    }

    private fun tellWatchers(result: Result) {
        val toTell = synchronized(watchers) { watchers.toList() }
        toTell.forEach {
            try {
                it(result)
            } catch (_: Throwable) {
            }
        }
    }

    /** A "not sent" notification for it (a reaction too). Never takes the app down. */
    fun tellNotSent(context: Context, waiting: Waiting) {
        try {
            context.notificationHelper.showSendingFailedNotification(who(context, waiting), chatOf(context, waiting))
        } catch (_: Throwable) {
            // notifications can't be shown: the draft is still there
        }
    }

    /** The app stopped while it was being sent: it is a draft now, and the user should check the chat before sending it again. */
    private fun tellMaybeSent(context: Context, waiting: Waiting) {
        try {
            tellCheck(
                context,
                CHECK_NOTIFICATION_BASE + Math.floorMod(waiting.id, CHECK_NOTIFICATION_SPREAD),
                chatOf(context, waiting),
                context.getString(R.string.send_check_title, who(context, waiting)),
                context.getString(R.string.send_check_body),
            )
        } catch (_: Throwable) {
            // notifications are switched off for the app: the draft is still there
        }
    }

    /**
     * Only part of it went: says what didn't (what didn't go is back in the box, and is the chat's draft). On the
     * screen when the chat is showing, otherwise in a notification.
     */
    private fun tellWhatDidNotGo(app: Context, result: Result, onScreen: Boolean) {
        val report = result.report ?: return
        try {
            val note = app.partlySentNote(report, filesKept = true)
            if (onScreen) {
                app.toast(msg = note, length = Toast.LENGTH_LONG)
            } else {
                tellCheck(
                    app,
                    CHECK_NOTIFICATION_BASE + Math.floorMod(result.waiting.id, CHECK_NOTIFICATION_SPREAD),
                    chatOf(app, result.waiting),
                    app.getString(R.string.partly_sent_title, who(app, result.waiting)),
                    note,
                )
            }
        } catch (_: Throwable) {
            // notifications are switched off for the app: what didn't go is still the chat's draft
        }
    }

    /**
     * Only part of a text sent some other way went (a scheduled text, a reply from a notification), and nothing of
     * it was kept: a notification says what didn't go ([note]). Never takes the app down.
     */
    fun tellPartlySent(context: Context, addresses: List<String>, threadId: Long, note: String) {
        try {
            tellCheck(
                context,
                CHECK_NOTIFICATION_BASE + Math.floorMod(System.currentTimeMillis().toInt(), CHECK_NOTIFICATION_SPREAD),
                threadId,
                context.getString(R.string.partly_sent_title, who(context, addresses)),
                note,
            )
        } catch (_: Throwable) {
            // notifications are switched off for the app
        }
    }

    /** A notification asking the user to check a chat ([threadId]) before sending anything again. */
    private fun tellCheck(context: Context, notificationId: Int, threadId: Long, title: String, body: String) {
        val manager = context.notificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHECK_CHANNEL, context.getString(R.string.send_check_channel), NotificationManager.IMPORTANCE_HIGH)
        )
        val open = Intent(context, ThreadActivity::class.java).putExtra(THREAD_ID, threadId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val notification = NotificationCompat.Builder(context, CHECK_CHANNEL)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(context, notificationId, open, flags))
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId, notification)
    }

    private fun who(context: Context, waiting: Waiting): String = who(context, waiting.addresses)

    private fun who(context: Context, addresses: List<String>): String = try {
        addresses.joinToString(", ") { SimpleContactsHelper(context).getNameFromPhoneNumber(it) }
    } catch (_: Exception) {
        addresses.joinToString(", ")
    }

    /** Its chat; worked out from who it's to if it was held before the chat had one. */
    private fun chatOf(context: Context, waiting: Waiting): Long {
        if (waiting.threadId != 0L || waiting.addresses.isEmpty()) return waiting.threadId
        return context.getThreadId(waiting.addresses.toSet())
    }

    /**
     * The words (ahead of a draft already there) and the photos wait in the chat's message box. A reaction has
     * nothing to keep. [then] runs once the draft is written, in the same step. Off the screen's thread only.
     * True when it was written (within the wait).
     */
    fun keepAsDraft(context: Context, waiting: Waiting, then: () -> Unit = {}): Boolean {
        val app = context.applicationContext
        if (waiting.kind != KIND_TEXT || (waiting.typed.isEmpty() && waiting.files.isEmpty())) {
            then()
            return true
        }
        val written = DraftFiles.now {
            val threadId = chatOf(app, waiting)
            if (threadId == 0L) {
                // no chat to keep it in (it had nobody to go to): nothing more can be done with it
                then()
                return@now
            }
            if (waiting.typed.isNotEmpty()) {
                val existing = app.draftsDB.getDraftById(threadId)?.body.orEmpty()
                val body = when {
                    existing.isBlank() -> waiting.typed
                    // already there (kept once before): not twice
                    existing == waiting.typed || existing.startsWith("${waiting.typed} ") -> existing
                    else -> "${waiting.typed} $existing"
                }
                app.draftsDB.insertOrUpdate(Draft(threadId = threadId, body = body, date = System.currentTimeMillis()))
            }
            DraftFiles.add(app, threadId, waiting.files)
            then()
        }
        refreshConversations()
        return written
    }

    /** Marks it "sending" in one step, so Undo, the chat, the alarm and the start of the app can't all have it. */
    private fun claim(context: Context, id: Int): Waiting? = synchronized(lock) {
        val waiting = read(context, id)?.takeIf { !it.sending } ?: return@synchronized null
        val marked = waiting.copy(sending = true)
        write(context, marked)
        inFlight.add(id)
        marked
    }

    /** Sent, or kept as a draft: forgotten here. */
    private fun done(context: Context, id: Int) {
        synchronized(lock) {
            remove(context, id)
            inFlight.remove(id)
        }
    }

    private fun remove(context: Context, id: Int) {
        prefs(context).edit().remove(KEY + id).commit()
    }

    private fun bootCount(context: Context): Int =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)

    /** True when the phone restarted since it was held (by the restart count, or, if that isn't known, [phoneRestarted]). */
    private fun restartedSince(waiting: Waiting, bootNow: Int, phoneRestarted: Boolean): Boolean =
        if (waiting.boot >= 0 && bootNow >= 0) waiting.boot != bootNow else phoneRestarted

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
            .put("boot", w.boot)
            .put("sending", w.sending)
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
                boot = o.optInt("boot", -1),
                sending = o.optBoolean("sending", false),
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
        // a backstop a moment after its time: an open chat sends it itself, right on time
        val whenAt = maxOf(at + BACKSTOP_MILLIS, System.currentTimeMillis() + 500)
        val pending = alarmIntent(context, id)
        try {
            AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager(context), AlarmManager.RTC_WAKEUP, whenAt, pending)
        } catch (_: SecurityException) {
            // exact alarms not allowed: Android sends it within a few seconds of its time instead
            alarmManager(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenAt, pending)
        }
    }
}
