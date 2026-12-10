package com.scooter1084.texts.helpers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.SpamActivity

/**
 * A quiet note that a text went to the Spam folder, so a real text caught by mistake is not missed.
 * It makes no sound and never shows the text itself. Tapping it opens the Spam folder.
 */
object SpamNotice {
    private const val CHANNEL_ID = "scooter_spam_notice"
    private const val NOTIFICATION_ID = 690_001

    fun tell(context: Context) {
        val manager = context.notificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.spam_notice_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = Intent(context, SpamActivity::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(context.getString(R.string.spam_notice_title))
            .setContentText(context.getString(R.string.spam_notice_body))
            .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open, flags))
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // notifications are switched off for the app
        }
    }
}
