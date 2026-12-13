package com.scooter1084.texts.helpers

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.util.Log
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.getNotificationBitmap
import com.scooter1084.texts.extensions.notificationHelper

/**
 * After a private pop-up banner ("Who only" or "Just New message"), this puts the whole text in the
 * pull-down a few seconds later, once the banner is gone. Android runs it even if the app was paused
 * or closed in the meantime. It changes the notification quietly: no second sound or buzz.
 */
class FullTextJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val extras = params.extras
        val threadId = extras.getLong(THREAD)
        val notificationId = threadId.hashCode()
        val app = applicationContext
        ensureBackgroundThread {
            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            // only while the private notification is still there (not read, not swiped away)
            val stillShowing = manager.activeNotifications.any { it.id == notificationId }
            val address = extras.getString(ADDRESS).orEmpty()
            // a picture message's preview isn't kept here, so it gets none rather than the contact photo
            val bitmap = if (extras.getInt(IS_MMS) == 1) null else try {
                app.getNotificationBitmap(SimpleContactsHelper(app).getPhotoUriFromPhoneNumber(address))
            } catch (_: Exception) {
                null
            }
            Log.i(TAG, "full text job: thread $threadId, still showing: $stillShowing")
            Handler(Looper.getMainLooper()).post {
                if (stillShowing) {
                    app.notificationHelper.showMessageNotification(
                        messageId = extras.getLong(MESSAGE),
                        isMms = extras.getInt(IS_MMS) == 1,
                        address = address,
                        body = extras.getString(BODY).orEmpty(),
                        threadId = threadId,
                        bitmap = bitmap,
                        sender = extras.getString(SENDER),
                        alertOnlyOnce = true,
                        fullNow = true,
                    )
                }
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val TAG = "ScooterBanner"
        private const val THREAD = "thread"
        private const val MESSAGE = "message"
        private const val IS_MMS = "mms"
        private const val ADDRESS = "address"
        private const val BODY = "body"
        private const val SENDER = "sender"
        private const val FIRST_JOB_ID = 85_000_000
        private const val JOB_ID_RANGE = 1_000_000

        /** Asks Android to show the whole text after [delayMillis]. A newer text for the same chat replaces it. */
        fun schedule(context: Context, delayMillis: Long, messageId: Long, isMms: Boolean, address: String, body: String, threadId: Long, sender: String?) {
            val extras = PersistableBundle().apply {
                putLong(THREAD, threadId)
                putLong(MESSAGE, messageId)
                putInt(IS_MMS, if (isMms) 1 else 0)
                putString(ADDRESS, address)
                putString(BODY, body)
                putString(SENDER, sender)
            }
            val id = FIRST_JOB_ID + Math.floorMod(threadId, JOB_ID_RANGE.toLong()).toInt()
            val job = JobInfo.Builder(id, ComponentName(context, FullTextJob::class.java))
                .setMinimumLatency(delayMillis)
                .setOverrideDeadline(delayMillis + LATEST_EXTRA_MILLIS)
                .setExtras(extras)
                .build()
            try {
                (context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).schedule(job)
                Log.i(TAG, "full text scheduled for thread $threadId in $delayMillis ms")
            } catch (e: Exception) {
                Log.w(TAG, "could not schedule the full text", e)
            }
        }

        private const val LATEST_EXTRA_MILLIS = 4_000L

        /** He answered or read the chat: the full text must not come back afterwards. */
        fun cancel(context: Context, threadId: Long) {
            val id = FIRST_JOB_ID + Math.floorMod(threadId, JOB_ID_RANGE.toLong()).toInt()
            try {
                (context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).cancel(id)
            } catch (_: Exception) {
            }
        }
    }
}
