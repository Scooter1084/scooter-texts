package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A copy of a received picture, sized for the screen, kept for a couple of days so its
 * notification (and the watch) can show the picture itself at full width instead of a tiny circle.
 * Only the phone's own notification system is let in to read it.
 */
object NotificationPictures {
    private const val FOLDER = "attachments/notification"
    private const val QUALITY = 85
    private val KEEP_MILLIS = TimeUnit.DAYS.toMillis(2)

    private fun folder(context: Context) = File(context.cacheDir, FOLDER)

    private fun file(context: Context, messageId: Long) = File(folder(context), "$messageId.jpg")

    /** Saves [picture] for the text [messageId], and clears out ones from earlier days. */
    fun save(context: Context, messageId: Long, picture: Bitmap) {
        try {
            val dir = folder(context)
            dir.mkdirs()
            val old = System.currentTimeMillis() - KEEP_MILLIS
            dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
            file(context, messageId).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        } catch (_: Exception) {
            // no copy just means the notification shows the person's picture, as before
        }
    }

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
