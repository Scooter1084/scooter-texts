package com.scooter1084.texts.helpers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Mms
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.MainActivity
import com.scooter1084.texts.extensions.config

/**
 * A short note, kept on the phone only, each time something went wrong while a text was arriving: when, at
 * which step, the kind of error and where in the app it happened. Never the words, who it was from, or the
 * error's own message (that can hold a number, words or a web address). It shows where a text that seemed not
 * to arrive got stuck (read with: adb shell run-as com.scooter1084.texts cat shared_prefs/receive_problems.xml).
 */
object ReceiveProblems {
    private const val PREFS = "receive_problems"
    private const val KEY = "notes"
    private const val MAX_NOTES = 40
    private const val TAG = "ScooterReceive"
    private const val APP_CODE = "com.scooter1084"
    private val OTHER_CODE = listOf(
        "java.", "javax.", "kotlin.", "kotlinx.", "android.", "androidx.", "dalvik.", "libcore.", "com.android.", "sun.", "org.fossify."
    )

    /** [step] is always a fixed word written in the code, never anything taken from a text. */
    fun note(context: Context, step: String, error: Throwable? = null) {
        val line = "${System.currentTimeMillis()} $step" + (error?.let { " ${it.javaClass.simpleName}${whereIn(it)}" } ?: "")
        try {
            Log.w(TAG, line)
        } catch (_: Throwable) {
        }
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            synchronized(this) {
                val notes = prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }.takeLast(MAX_NOTES - 1) + line
                val edit = prefs.edit().putString(KEY, notes.joinToString("\n"))
                // written out straight away, so the note is still there if the app crashes right after; on the
                // screen's own thread it is written in the background instead, so the screen never stalls
                if (Looper.myLooper() == Looper.getMainLooper()) edit.apply() else edit.commit()
            }
        } catch (_: Exception) {
        }
    }

    /** Where it happened: the app's own place in the code (class.method:line), else the first place outside Android. */
    private fun whereIn(error: Throwable): String {
        val frames = try {
            error.stackTrace
        } catch (_: Throwable) {
            null
        }
        if (frames.isNullOrEmpty()) return ""
        val frame = frames.firstOrNull { it.className.startsWith(APP_CODE) }
            ?: frames.firstOrNull { frame -> OTHER_CODE.none { frame.className.startsWith(it) } }
            ?: frames.first()
        return " at ${frame.className.substringAfterLast('.')}.${frame.methodName}:${frame.lineNumber}"
    }
}

/**
 * Notifications for a text that arrived but couldn't be handled the usual way, so it is never missed: a text
 * the phone wouldn't save yet, and a picture or group text that couldn't download.
 */
object ReceiveNotices {
    private const val CHANNEL_ID = "scooter_receive_problems"
    private const val MMS_FAILED_ID = 690_101
    private const val PICTURE_TEXT_ID = 690_102
    private const val RESCUED_BASE = 690_200
    private const val PREFS = "receive_notices"
    private const val KEY_MMS_ALERTED = "mms_alerted"
    private const val KEY_MMS_ALERTED_FOR = "mms_alerted_for"

    /** A picture text failing again soon after (another try that didn't work) updates the note without a sound. */
    private const val MMS_ALERT_AGAIN_MILLIS = 6 * 60 * 60 * 1000L

    /** The notification of one text the phone wouldn't save, the same for the same text every time. */
    fun rescuedTextId(date: Long, address: String): Int =
        RESCUED_BASE + ((date xor address.hashCode().toLong()) and 0xFFFFL).toInt()

    /**
     * Shows a text that arrived but couldn't be saved yet, so it can be read anyway, by the same rules as a text's
     * usual notification (NotificationHelper.showMessageNotification): a locked or hidden chat ([threadId]) never
     * shows the words, and a hidden one not who it is from either; the pop-up banner and the lock screen show only
     * what "On pop-ups and the lock screen, show" allows (and the chat's own "hide on the lock screen"). A text that
     * would be kept out of sight ([filedAway]: a number not in contacts with that setting on, or one for Spam) shows
     * neither who nor what, like the quiet Spam note. With the chat not known (0: the phone couldn't say), it could
     * be a locked or hidden one, so it is taken as one while there are any. [quiet] makes no sound (a muted chat, or
     * one kept out of sight); bedtime quiet counts too.
     */
    fun textNotSaved(
        context: Context,
        id: Int,
        threadId: Long,
        address: String,
        sender: String,
        body: String,
        filedAway: Boolean,
        quiet: Boolean,
    ) {
        val helper = NotificationHelper(context)
        val flags = ChatFlags(context)
        val chatKnown = threadId > 0L
        val maybeHidden = if (chatKnown) flags.isHidden(threadId) else flags.hiddenThreads.isNotEmpty()
        val maybeLocked = if (chatKnown) flags.isLocked(threadId) else flags.lockedThreads.isNotEmpty()
        val isHidden = filedAway || maybeHidden
        val hideWords = isHidden || maybeLocked
        val newText = context.getString(R.string.text_not_saved_private_title)
        val note = context.getString(R.string.text_not_saved_note)
        // who it is from, named as on a text's usual notification (its nickname first); never for a hidden chat
        val who = if (isHidden) null else Nicknames(context).get(address) ?: sender
        val bannerShows = context.config.lockScreenVisibilitySetting
        val lockShows = when {
            isHidden -> LOCK_SCREEN_NOTHING
            chatKnown -> helper.lockScreenShows(threadId, flags)
            hideWords -> maxOf(bannerShows, LOCK_SCREEN_SENDER)
            else -> bannerShows
        }
        val bedtime = try {
            Bedtime.silences(context, threadId)
        } catch (_: Exception) {
            false
        }
        val silent = quiet || bedtime
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(if (who != null) helper.orangeName(who) else newText)
            .setContentText(if (hideWords) note else body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (hideWords) note else "$body\n\n$note"))
            .setContentIntent(openApp(context, id))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
            // its own group from the start, so the quiet re-post that ends the banner changes nothing else
            .setGroup(helper.bannerGroup(id))
        if (bannerShows != LOCK_SCREEN_SENDER_MESSAGE) {
            // the banner that pops up: "Who only" shows who, "Nothing" (and a hidden chat) just "New text"
            builder.setCustomHeadsUpContentView(helper.bannerView(bannerShows, who, newText, newText))
        }
        // with the app lock on, it stays off the watch (it can't ask for the lock)
        if (context.config.isAppPasswordProtectionOn) builder.setLocalOnly(true)
        // the lock screen's own copy, last: with "Who and text" it is the whole notification
        helper.setLockScreenCopy(builder, CHANNEL_ID, lockShows, who ?: newText, newText, newText)
        // the banner goes after about 2 seconds, as a text's usual one does (and then the pull-down shows it all)
        if (post(context, id, builder)) helper.endBannerSoon(id, builder)
    }

    /** The download notices of picture texts still waiting, by number; null when the phone's store didn't answer. */
    private fun waitingPictureTexts(context: Context): Set<String>? = try {
        context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID),
            "${Mms.MESSAGE_TYPE} = 130 AND ${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_INBOX}",
            null,
            null
        )?.use { cursor ->
            val ids = HashSet<String>()
            while (cursor.moveToNext()) ids += cursor.getLong(0).toString()
            ids
        }
    } catch (_: Exception) {
        null
    }

    /**
     * A picture or group text couldn't download (mobile data off, no signal...). A picture text not told about yet always
     * shows it; the same ones failing again (with mobile data off, every try the app makes fails again) at most once
     * every 6 hours, so it doesn't keep coming back.
     */
    fun pictureTextNotDownloaded(context: Context) {
        val now = System.currentTimeMillis()
        val alert = try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val last = prefs.getLong(KEY_MMS_ALERTED, 0L)
            val waiting = waitingPictureTexts(context)
            val told = prefs.getStringSet(KEY_MMS_ALERTED_FOR, null).orEmpty()
            // a picture text not told about yet always shows it; the same ones failing again, at most every 6 hours
            val newOne = waiting == null || waiting.any { it !in told }
            val again = newOne || last > now || now - last > MMS_ALERT_AGAIN_MILLIS
            if (again) prefs.edit().putLong(KEY_MMS_ALERTED, now).putStringSet(KEY_MMS_ALERTED_FOR, waiting ?: told).apply()
            again
        } catch (_: Exception) {
            true
        }
        if (!alert) return
        val body = context.getString(R.string.picture_text_not_downloaded_body)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(context.getString(R.string.picture_text_not_downloaded_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context, MMS_FAILED_ID))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
        post(context, MMS_FAILED_ID, builder)
    }

    /** A picture or group text arrived but couldn't be read back to show it: the usual notification, without the details. */
    fun newPictureText(context: Context) {
        val body = context.getString(R.string.new_picture_text_body)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(context.getString(R.string.new_picture_text_title))
            .setContentText(body)
            .setContentIntent(openApp(context, PICTURE_TEXT_ID))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        post(context, PICTURE_TEXT_ID, builder)
    }

    fun cancel(context: Context, id: Int) {
        try {
            context.notificationManager.cancel(id)
        } catch (_: Exception) {
        }
    }

    private fun openApp(context: Context, requestCode: Int): PendingIntent {
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, requestCode, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** True when it was shown. */
    private fun post(context: Context, id: Int, builder: NotificationCompat.Builder): Boolean {
        return try {
            val manager = context.notificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.receive_notice_channel), NotificationManager.IMPORTANCE_HIGH)
            )
            manager.notify(id, builder.build())
            true
        } catch (e: Exception) {
            // notifications are switched off for the app, or the phone refused: noted, never a crash
            ReceiveProblems.note(context, "receive-notice", e)
            false
        }
    }
}
