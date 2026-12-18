package com.scooter1084.texts.watch

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.bumptech.glide.Glide
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.scooter1084.texts.models.Message
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Pictures and videos for the watch. The watch asks for one ([prepare]): the phone makes a
 * watch-sized copy and answers with a one-time ticket. The watch then opens a channel named
 * after the ticket and the copy is streamed over it ([send]), over the watch's own connection.
 * Copies are deleted as soon as they are sent, and unused tickets run out after a few minutes.
 */
object WatchMedia {
    const val PATH_MEDIA = "/scooter/media"
    const val PATH_MEDIA_FILE = "/scooter/media-file/"
    const val IMAGE = "image"
    const val VIDEO = "video"
    const val TOO_BIG = "too_big"
    const val GONE = "gone"

    /** Big enough to zoom in on a watch, small enough to arrive in a second or two. */
    private const val PICTURE_PX = 1000
    private const val PICTURE_QUALITY = 82

    /** Videos sent by text are almost always far smaller than this. */
    private const val MAX_VIDEO_BYTES = 15L * 1024 * 1024
    private val TICKET_MILLIS = TimeUnit.MINUTES.toMillis(3)
    private const val FOLDER = "watch-media"

    private class Ticket(val file: File, val made: Long)

    private val tickets = ConcurrentHashMap<String, Ticket>()
    private val sender = Executors.newSingleThreadExecutor()

    fun kindOf(mime: String?): String? = when {
        mime == null -> null
        mime.startsWith("image/") -> IMAGE
        mime.startsWith("video/") -> VIDEO
        else -> null
    }

    /** "image" or "video" for the first picture or video in [message], or null. */
    fun kindOf(message: Message): String? = message.attachment?.attachments?.firstNotNullOfOrNull { kindOf(it.mimetype) }

    /** "image" or "video" for the picture text [mmsId], looked up in the phone's texts. */
    fun kindOfMms(context: Context, mmsId: Long): String? = try {
        context.contentResolver.query(
            Uri.parse("content://mms/part"),
            arrayOf("ct"),
            "mid = ?",
            arrayOf(mmsId.toString()),
            null,
        )?.use { cursor ->
            var kind: String? = null
            while (kind == null && cursor.moveToNext()) kind = kindOf(cursor.getString(0))
            kind
        }
    } catch (_: Exception) {
        null
    }

    /** Makes the watch's copy of the first picture or video in [message] and answers with its ticket. */
    fun prepare(context: Context, message: Message): JSONObject {
        val attachment = message.attachment?.attachments?.firstOrNull { kindOf(it.mimetype) != null }
            ?: return failed(GONE)
        val kind = kindOf(attachment.mimetype)!!
        val dir = File(context.cacheDir, FOLDER).apply { mkdirs() }
        clean(dir)
        val file = File(dir, UUID.randomUUID().toString())
        try {
            if (kind == IMAGE) {
                val picture = Glide.with(context.applicationContext)
                    .asBitmap()
                    .load(attachment.getUri())
                    .fitCenter()
                    .submit(PICTURE_PX, PICTURE_PX)
                    .get()
                file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }
            } else {
                val input = context.contentResolver.openInputStream(attachment.getUri()) ?: return failed(GONE)
                input.use { source ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(BUFFER)
                        var total = 0L
                        while (true) {
                            val read = source.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_VIDEO_BYTES) {
                                out.close()
                                file.delete()
                                return failed(TOO_BIG)
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        val token = UUID.randomUUID().toString()
        tickets[token] = Ticket(file, System.currentTimeMillis())
        return JSONObject().put("ok", true).put("token", token).put("kind", kind).put("bytes", file.length())
    }

    /** The watch opened the channel for a ticket: stream the copy, then delete it. */
    fun send(context: Context, channel: ChannelClient.Channel) {
        val app = context.applicationContext
        val channels = Wearable.getChannelClient(app)
        val ticket = tickets.remove(channel.path.removePrefix(PATH_MEDIA_FILE))
        sender.execute {
            try {
                if (ticket != null && System.currentTimeMillis() - ticket.made < TICKET_MILLIS && ticket.file.exists()) {
                    Tasks.await(channels.getOutputStream(channel), WAIT_SECONDS, TimeUnit.SECONDS).use { out ->
                        ticket.file.inputStream().use { it.copyTo(out) }
                    }
                }
            } catch (_: Exception) {
                // the watch sees the channel end early and says it could not get it
            } finally {
                ticket?.file?.delete()
                try {
                    channels.close(channel)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun failed(why: String) = JSONObject().put("ok", false).put("error", why)

    /** Drops copies and tickets the watch never came back for. */
    private fun clean(dir: File) {
        val old = System.currentTimeMillis() - TICKET_MILLIS
        tickets.entries.removeAll { (_, ticket) -> (ticket.made < old).also { if (it) ticket.file.delete() } }
        dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
    }

    private const val BUFFER = 64 * 1024
    private const val WAIT_SECONDS = 20L
}
