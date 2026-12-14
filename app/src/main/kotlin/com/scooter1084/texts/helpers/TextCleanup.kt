package com.scooter1084.texts.helpers

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.CleanUpActivity
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagesDB
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** One text in Android's message store, as much as the clean-ups need. */
private data class StoredText(val id: Long, val threadId: Long, val isMms: Boolean)

/**
 * Deleting texts: sign-in codes a day after they arrive, and (only after the user says yes) texts older than a
 * chosen age. Starred texts are always kept; old-text clean-up also never touches locked or hidden chats.
 */
object TextCleanup {
    // ---------------------------------------------------------------- sign-in codes

    /**
     * Deletes sign-in code texts that arrived more than a day ago. To be safe it only touches texts that arrived after
     * the clean-up was first switched on, that clearly read like a sign-in code, and that come from a sender who is not
     * in the user's contacts. Starred texts and locked or hidden chats are always kept. Returns how many went.
     */
    fun cleanUpCodes(context: Context): Int {
        if (!context.config.cleanUpCodes) return 0
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val since = prefs.getLong(KEY_CODES_SINCE, 0L)
        if (since == 0L) {
            // first run: older texts are never swept up, only codes that arrive from now on
            prefs.edit().putLong(KEY_CODES_SINCE, System.currentTimeMillis()).apply()
            return 0
        }
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        if (cutoff <= since) return 0
        val starred = Stars(context).keys()
        val kept = ChatFlags(context).lockedThreads
        val found = ArrayList<StoredText>()
        try {
            context.contentResolver.query(
                Sms.Inbox.CONTENT_URI,
                arrayOf(Sms._ID, Sms.THREAD_ID, Sms.BODY, Sms.ADDRESS),
                "${Sms.DATE} >= ? AND ${Sms.DATE} < ?",
                arrayOf(since.toString(), cutoff.toString()),
                null
            )?.use { cursor ->
                val contactCheck = HashMap<String, Boolean>()
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val threadId = cursor.getLong(1)
                    val body = cursor.getString(2).orEmpty()
                    val address = cursor.getString(3).orEmpty()
                    if ("sms_$id" in starred || threadId in kept) continue
                    if (!VerificationCodes.isSignInCodeText(body)) continue
                    if (contactCheck.getOrPut(address) { isContact(context, address) }) continue
                    found += StoredText(id, threadId, isMms = false)
                }
            }
        } catch (_: Exception) {
            return 0
        }
        return delete(context, found)
    }

    /** True when the number is saved in the user's contacts (or when that can't be checked, to be safe). */
    private fun isContact(context: Context, address: String): Boolean {
        if (address.isBlank() || address.none { it.isDigit() }) return false
        return try {
            val uri = android.net.Uri.withAppendedPath(
                android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                android.net.Uri.encode(address)
            )
            context.contentResolver.query(uri, arrayOf(android.provider.ContactsContract.PhoneLookup._ID), null, null, null)
                ?.use { it.count > 0 } ?: true
        } catch (_: Exception) {
            true
        }
    }

    /** Runs [cleanUpCodes] at most every few hours. Safe to call often. */
    fun cleanUpCodesIfDue(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_CODES_RUN, 0L) < TimeUnit.HOURS.toMillis(CODES_EVERY_HOURS)) return
        prefs.edit().putLong(KEY_CODES_RUN, now).apply()
        ensureBackgroundThread { cleanUpCodes(context.applicationContext) }
    }

    // ---------------------------------------------------------------- old texts

    fun cutoffFor(months: Int): Long = Calendar.getInstance().apply { add(Calendar.MONTH, -months) }.timeInMillis

    /** Texts older than [cutoffMillis] that a clean-up would delete: not starred, not in locked or hidden chats. */
    private fun findOld(context: Context, cutoffMillis: Long): List<StoredText> {
        val starred = Stars(context).keys()
        val kept = ChatFlags(context).lockedThreads
        val found = ArrayList<StoredText>()
        try {
            context.contentResolver.query(
                Sms.CONTENT_URI,
                arrayOf(Sms._ID, Sms.THREAD_ID),
                "${Sms.DATE} < ? AND ${Sms.TYPE} != ?",
                arrayOf(cutoffMillis.toString(), Sms.MESSAGE_TYPE_DRAFT.toString()),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val threadId = cursor.getLong(1)
                    if (threadId !in kept && "sms_$id" !in starred) found += StoredText(id, threadId, isMms = false)
                }
            }
            // picture texts keep their date in seconds
            context.contentResolver.query(
                Mms.CONTENT_URI,
                arrayOf(Mms._ID, Mms.THREAD_ID),
                "${Mms.DATE} < ? AND ${Mms.MESSAGE_BOX} != ?",
                arrayOf((cutoffMillis / 1000).toString(), Mms.MESSAGE_BOX_DRAFTS.toString()),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val threadId = cursor.getLong(1)
                    if (threadId !in kept && "mms_$id" !in starred) found += StoredText(id, threadId, isMms = true)
                }
            }
        } catch (_: Exception) {
        }
        return found
    }

    fun countOld(context: Context, months: Int): Int = findOld(context, cutoffFor(months)).size

    /** Deletes old texts for good. Only call after the user has seen the count and said yes. */
    fun deleteOld(context: Context, months: Int): Int {
        val deleted = delete(context, findOld(context, cutoffFor(months)))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_OLD_DONE, System.currentTimeMillis()).apply()
        context.notificationManager.cancel(OFFER_NOTIFICATION_ID)
        return deleted
    }

    /**
     * Checks for old texts and, if there are any, shows a notification asking the user to look.
     * Nothing is deleted here. Asks at most once a week.
     */
    fun offerOldCleanUp(context: Context) {
        val config = context.config
        if (!config.cleanUpOld) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_OLD_OFFERED, 0L) < TimeUnit.DAYS.toMillis(OFFER_EVERY_DAYS)) return
        // with the weekly backup on, only offer once a recent backup has saved these texts
        val backup = AutoBackup(context)
        if (backup.isOn && (backup.lastFailed || now - backup.lastBackupAt > TimeUnit.DAYS.toMillis(BACKUP_FRESH_DAYS))) return
        val count = countOld(context, config.cleanUpOldMonths)
        if (count == 0) return
        prefs.edit().putLong(KEY_OLD_OFFERED, now).apply()

        val manager = context.notificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.clean_up_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = Intent(context, CleanUpActivity::class.java)
        val pending = PendingIntent.getActivity(context, OFFER_NOTIFICATION_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(context.getString(R.string.clean_up_offer_title))
            .setContentText(context.resources.getQuantityString(R.plurals.clean_up_offer_body, count, count))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(OFFER_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    // ---------------------------------------------------------------- shared

    private fun delete(context: Context, texts: List<StoredText>): Int {
        if (texts.isEmpty()) return 0
        var deleted = 0
        texts.groupBy { it.isMms }.forEach { (isMms, group) ->
            val uri = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
            group.chunked(BATCH).forEach { batch ->
                val ids = batch.joinToString(",") { it.id.toString() }
                try {
                    deleted += context.contentResolver.delete(uri, "_id IN ($ids)", null)
                    batch.forEach { context.messagesDB.delete(it.id) }
                } catch (_: Exception) {
                }
            }
        }
        // update the chat list: a chat with nothing left goes away, the rest show their newest text
        texts.map { it.threadId }.toSet().forEach { threadId ->
            try {
                var loadFailed = false
                val conversation = context.getConversations(threadId, onLoadProblem = { loadFailed = true }).firstOrNull()
                if (conversation == null && !loadFailed) {
                    context.conversationsDB.deleteThreadId(threadId)
                } else if (conversation != null) {
                    context.insertOrUpdateConversation(conversation)
                }
            } catch (_: Exception) {
            }
        }
        refreshConversations()
        refreshMessages()
        return deleted
    }

    /** Daily check: code clean-up, and the old-text reminder. */
    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, CleanUpJob::class.java))
            .setPeriodic(TimeUnit.DAYS.toMillis(1))
            .setPersisted(true)
            .build()
        try {
            scheduler.schedule(job)
        } catch (_: Exception) {
        }
    }

    private const val PREFS = "text_cleanup"
    private const val KEY_CODES_RUN = "codes_run"
    private const val KEY_CODES_SINCE = "codes_since"
    private const val KEY_OLD_OFFERED = "old_offered"
    private const val KEY_OLD_DONE = "old_done"
    private const val CHANNEL_ID = "scooter_clean_up"
    private const val OFFER_NOTIFICATION_ID = 840_100
    private const val JOB_ID = 84002
    private const val BATCH = 200
    private const val CODES_EVERY_HOURS = 3L
    private const val OFFER_EVERY_DAYS = 7L
    private const val BACKUP_FRESH_DAYS = 2L
}

/** Runs the daily clean-up check when Android says it's a good time. */
class CleanUpJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        ensureBackgroundThread {
            TextCleanup.cleanUpCodes(applicationContext)
            TextCleanup.offerOldCleanUp(applicationContext)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/**
 * Copying a sign-in code: the code is marked private (so it doesn't pop up in clipboard previews), and a minute
 * later it is cleared again, but only if the clipboard still holds that same code, so nothing the user copied
 * since is ever lost. Android only lets an app look at the clipboard while it is on screen, so if it isn't,
 * the code is left alone rather than risk clearing something else.
 */
object CodeClipboard {
    fun copy(context: Context, code: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(context.getString(R.string.verification_code), code)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        clipboard.setPrimaryClip(clip)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_CODE, code)
            .putLong(KEY_AT, System.currentTimeMillis())
            .apply()
        scheduleClear(context, code)
    }

    /**
     * Called when an app screen gets focus (only then may Android apps read the clipboard): clears a code copied more
     * than a minute ago if it's still there. The code is only forgotten once the clipboard could really be checked.
     */
    fun clearIfDue(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = prefs.getString(KEY_CODE, null) ?: return
        val age = System.currentTimeMillis() - prefs.getLong(KEY_AT, 0L)
        if (age < TimeUnit.MINUTES.toMillis(1)) return
        if (clearIfStill(context, code) || age > TimeUnit.DAYS.toMillis(1)) prefs.edit().remove(KEY_CODE).remove(KEY_AT).apply()
    }

    private fun scheduleClear(context: Context, code: String) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, ClearCodeReceiver::class.java).putExtra(ClearCodeReceiver.CODE, code)
        val pending = PendingIntent.getBroadcast(context, REQUEST, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(1)
        try {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (_: Exception) {
        }
    }

    /** Clears the clipboard if it still holds [code]. Returns false when the clipboard couldn't be read. */
    fun clearIfStill(context: Context, code: String): Boolean {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val current = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: return false
            if (current.trim() != code) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
            return true
        } catch (_: Exception) {
            return false
        }
    }

    private const val REQUEST = 840_200
    private const val PREFS = "code_clipboard"
    private const val KEY_CODE = "code"
    private const val KEY_AT = "at"
}

/** The minute-later check from [CodeClipboard]. */
class ClearCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = intent.getStringExtra(CODE) ?: return
        CodeClipboard.clearIfStill(context, code)
    }

    companion object {
        const val CODE = "code"
    }
}
