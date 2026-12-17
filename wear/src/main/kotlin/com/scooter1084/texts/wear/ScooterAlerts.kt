package com.scooter1084.texts.wear

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock

/**
 * Scooter Alerts, a small watch app with no icon of its own that shows this app's new-text cards.
 *
 * A Galaxy Watch shows the phone's own copy of every text while Scooter Texts is switched on in Galaxy Wearable, and
 * that one switch also covers this watch app (it has the phone app's name, which the phone-to-watch link needs).
 * Scooter Alerts has a name of its own, so with Scooter Texts switched off there, each text shows once. The card's
 * buttons are this app's own, handed over with each text: tapping it opens the chat here, Reply opens this app's
 * reply screen (Send and Undo as always), Read it opens this app's Read it screen, and Mark as read asks the phone. The
 * card's pictures are this app's files, which Scooter Alerts is let read.
 *
 * Without Scooter Alerts on the watch, or when the watch doesn't let it show cards, this app shows its own card.
 */
object ScooterAlerts {
    // The names below are the same in Scooter Alerts (Cards.kt).
    private const val METHOD_CAN_SHOW = "canShow"
    private const val METHOD_SHOW = "show"
    private const val METHOD_CANCEL = "cancel"
    private const val METHOD_CANCEL_NOW = "cancelNow"
    private const val KEY_OK = "ok"
    private const val KEY_ID = "id"
    private const val KEY_TITLE = "title"
    private const val KEY_SENDER = "sender"
    private const val KEY_WORDS = "words"
    private const val KEY_GROUP = "group"
    private const val KEY_TIME = "time"
    private const val KEY_SILENT = "silent"
    private const val KEY_BUZZ_OFF = "buzzOff"
    private const val KEY_BUZZ = "buzz"
    private const val KEY_OPEN = "open"
    private const val KEY_REPLY = "reply"
    private const val KEY_READ = "read"
    private const val KEY_UP_TO = "upTo"
    private const val KEY_SPEAK = "speak"
    private const val KEY_LINES = "lines"
    private const val KEY_LINE_SENDER = "sender"
    private const val KEY_LINE_WORDS = "words"
    private const val KEY_LINE_TIME = "time"
    private const val KEY_LINE_MINE = "mine"
    private const val KEY_LINE_PICTURE = "picture"
    private const val KEY_PHOTO = "photo"
    private const val KEY_REFRESH = "refresh"
    private const val KEY_COLOR = "color"
    private const val ALLOW_SCREEN = "com.scooter1084.texts.alerts.AllowActivity"
    private const val EXTRA_QUIET = "quiet"
    private const val DEBUG = ".debug"
    /** How long an answer to "can it show cards?" is kept, so screens don't ask again each time. */
    private const val KEEP_ANSWER_MILLIS = 30_000L

    @Volatile private var lastAnswer = false
    @Volatile private var answeredAt = 0L

    /** Scooter Alerts' name on the watch: the test build goes with the test build of this app. */
    fun packageName(context: Context): String {
        val own = context.packageName
        return if (own.endsWith(DEBUG)) own.removeSuffix(DEBUG) + ".alerts" + DEBUG else "$own.alerts"
    }

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(packageName(context), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** True when the watch has let Scooter Alerts show cards (it may still be switched off in the watch's settings). */
    fun isAllowed(context: Context) =
        context.packageManager.checkPermission(Manifest.permission.POST_NOTIFICATIONS, packageName(context)) ==
            PackageManager.PERMISSION_GRANTED

    /** True when Scooter Alerts is on the watch and can show cards. Asks it (a quick call to it), so not on the main thread. */
    fun canShow(context: Context, fresh: Boolean = false): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!fresh && answeredAt > 0L && now - answeredAt < KEEP_ANSWER_MILLIS) return lastAnswer
        val answer = ask(context, METHOD_CAN_SHOW) == true
        lastAnswer = answer
        answeredAt = now
        return answer
    }

    /**
     * Shows a new-text card in Scooter Alerts: every text in [lines] (oldest first), with its pictures ([pictures], by
     * the text's number) and the person's [photo]. [refresh]: only updates the card already showing, quietly. False when
     * Scooter Alerts isn't on the watch or couldn't show it.
     */
    fun show(
        context: Context,
        id: Int,
        title: String,
        sender: String,
        words: String,
        group: Boolean,
        time: Long,
        silent: Boolean,
        buzz: LongArray?,
        open: PendingIntent,
        reply: PendingIntent?,
        read: PendingIntent?,
        speak: PendingIntent?,
        lines: List<TextNotifications.Line>,
        pictures: Map<Long, Uri>,
        photo: Bitmap?,
        refresh: Boolean,
    ): Boolean {
        val card = Bundle().apply {
            putInt(KEY_ID, id)
            putString(KEY_TITLE, title)
            putString(KEY_SENDER, sender)
            putString(KEY_WORDS, words)
            putBoolean(KEY_GROUP, group)
            putLong(KEY_TIME, time)
            putBoolean(KEY_SILENT, silent)
            putBoolean(KEY_BUZZ_OFF, buzz == null)
            if (buzz != null) putLongArray(KEY_BUZZ, buzz)
            putParcelable(KEY_OPEN, open)
            if (reply != null) putParcelable(KEY_REPLY, reply)
            if (read != null) putParcelable(KEY_READ, read)
            if (speak != null) putParcelable(KEY_SPEAK, speak)
            putParcelableArrayList(
                KEY_LINES,
                ArrayList(
                    lines.map { line ->
                        Bundle().apply {
                            putString(KEY_LINE_SENDER, line.sender)
                            putString(KEY_LINE_WORDS, line.words)
                            putLong(KEY_LINE_TIME, line.time)
                            putBoolean(KEY_LINE_MINE, line.mine)
                            pictures[line.id]?.let { putParcelable(KEY_LINE_PICTURE, it) }
                        }
                    }
                ),
            )
            if (photo != null) putParcelable(KEY_PHOTO, photo)
            putBoolean(KEY_REFRESH, refresh)
            putInt(KEY_COLOR, TextNotifications.ORANGE)
        }
        return ask(context, METHOD_SHOW, card) == true
    }

    /** The chat was read on the phone: its card goes, unless a newer text came after [upTo]. */
    fun cancel(context: Context, id: Int, upTo: Long) {
        ask(context, METHOD_CANCEL, Bundle().apply { putInt(KEY_ID, id); putLong(KEY_UP_TO, upTo) })
    }

    fun cancelNow(context: Context, id: Int) {
        ask(context, METHOD_CANCEL_NOW, Bundle().apply { putInt(KEY_ID, id) })
    }

    /** Scooter Alerts' screen that asks for the watch's OK. [quiet]: nothing more opens if the watch already said no. */
    fun allowScreen(context: Context, quiet: Boolean): Intent =
        Intent().setClassName(packageName(context), ALLOW_SCREEN).putExtra(EXTRA_QUIET, quiet)

    private fun ask(context: Context, method: String, extras: Bundle? = null): Boolean? = try {
        context.contentResolver.call("${packageName(context)}.cards", method, null, extras)?.getBoolean(KEY_OK)
    } catch (_: Exception) {
        // not on the watch, or it couldn't answer
        null
    }
}
