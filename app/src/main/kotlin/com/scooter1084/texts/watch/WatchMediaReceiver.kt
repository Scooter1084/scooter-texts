package com.scooter1084.texts.watch

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.scooter1084.texts.R

/**
 * "See picture" / "Play video" on a text's alert, shown only on the watch. Tapping it there runs
 * this on the phone, which opens that picture or video in the Scooter Texts watch app. The watch
 * app then asks the phone for it like any other picture, with the same locked-chat and app-lock rules.
 */
class WatchMediaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD, 0L)
        val mmsId = intent.getLongExtra(MMS, 0L)
        if (threadId <= 0 || mmsId <= 0) return
        val open = Intent(Intent.ACTION_VIEW)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setData(Uri.parse("$SCHEME://$HOST/media?thread=$threadId&mms=$mmsId"))
        try {
            RemoteActivityHelper(context.applicationContext).startRemoteActivity(open)
        } catch (_: Exception) {
            // no watch app to open: nothing happens, as with any button on a watch that went away
        }
    }

    companion object {
        private const val THREAD = "thread"
        private const val MMS = "mms"

        /** Matches the watch app's own link: scootertexts://watch/media?thread=…&mms=… */
        private const val SCHEME = "scootertexts"
        private const val HOST = "watch"
        private const val REQUEST_OFFSET = 0x5C00_0000

        /** The watch-only button for a picture text, or null when [kind] is not a picture or video. */
        fun action(context: Context, notificationId: Int, threadId: Long, mmsId: Long, kind: String?): NotificationCompat.Action? {
            val (label, icon) = when (kind) {
                WatchMedia.IMAGE -> R.string.see_on_watch to R.drawable.ic_image_vector
                WatchMedia.VIDEO -> R.string.play_on_watch to R.drawable.ic_vector_play_circle_outline
                else -> return null
            }
            val intent = Intent(context, WatchMediaReceiver::class.java)
                .putExtra(THREAD, threadId)
                .putExtra(MMS, mmsId)
            val pending = PendingIntent.getBroadcast(
                context,
                notificationId xor REQUEST_OFFSET,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Action.Builder(icon, context.getString(label), pending).build()
        }
    }
}
