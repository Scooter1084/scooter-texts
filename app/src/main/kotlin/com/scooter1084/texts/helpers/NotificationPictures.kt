package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A copy of a received picture (or a still from a received video), sized for the screen, kept for a
 * couple of days so its notification can show it: small on the right, and at full width when the
 * notification is opened up. The notification only holds a link to this private copy, which other apps
 * can't open; Android lets its notification system read it. The watch most likely doesn't get the picture
 * (the link probably doesn't make it across), so there it shows the words that stand in for it.
 */
object NotificationPictures {
    private const val FOLDER = "attachments/notification"
    private const val QUALITY = 85
    private val KEEP_MILLIS = TimeUnit.DAYS.toMillis(2)

    private fun folder(context: Context) = File(context.cacheDir, FOLDER)

    private fun file(context: Context, messageId: Long) = File(folder(context), "$messageId.jpg")

    /** An empty file next to the picture, saying it is a still from a video. */
    private fun videoMark(context: Context, messageId: Long) = File(folder(context), "$messageId.video")

    /** Saves [picture] for the text [messageId], and clears out ones from earlier days. */
    fun save(context: Context, messageId: Long, picture: Bitmap, isVideo: Boolean = false) {
        try {
            val dir = folder(context)
            dir.mkdirs()
            val old = System.currentTimeMillis() - KEEP_MILLIS
            dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
            file(context, messageId).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            if (isVideo) videoMark(context, messageId).createNewFile()
        } catch (_: Exception) {
            // no copy just means the notification shows the person's picture, as before
        }
    }

    /** True when the saved picture for [messageId] is a still from a video. */
    fun isVideo(context: Context, messageId: Long): Boolean = videoMark(context, messageId).exists()

    /** The saved picture for [messageId], ready for a notification, or null. */
    fun find(context: Context, messageId: Long): Uri? {
        val file = file(context, messageId)
        if (!file.exists()) return null
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } catch (_: Exception) {
            null
        }
    }
}
