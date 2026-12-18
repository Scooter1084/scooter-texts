package com.scooter1084.texts.watch

import android.content.Context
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
 * Playing a text's video on the watch. The watch asks for it ([prepare]): the phone copies the video and answers
 * with a one-time ticket. The watch then opens a channel named after the ticket and the copy is streamed over it
 * ([send]), over the watch's own connection: far quicker than the 48 KB pieces that pictures and voice notes come in.
 * Copies are deleted as soon as they are sent, and unused tickets run out after a few minutes.
 */
object WatchVideo {
    const val PATH_FILE = "/scooter/video-file/"
    const val TOO_BIG = "too_big"
    const val GONE = "gone"

    /** Videos sent by text are almost always far smaller than this. */
    const val MAX_BYTES = 15L * 1024 * 1024
    private val TICKET_MILLIS = TimeUnit.MINUTES.toMillis(3)
    private const val FOLDER = "watch-video"
    private const val BUFFER = 64 * 1024
    private const val WAIT_SECONDS = 20L

    private class Ticket(val file: File, val made: Long)

    private val tickets = ConcurrentHashMap<String, Ticket>()
    private val sender = Executors.newSingleThreadExecutor()

    /** Copies the first video in [message] and answers with its ticket. */
    fun prepare(context: Context, message: Message): JSONObject {
        val attachment = message.attachment?.attachments?.firstOrNull { it.mimetype.startsWith("video/") }
            ?: return failed(GONE)
        val dir = File(context.cacheDir, FOLDER).apply { mkdirs() }
        clean(dir)
        val file = File(dir, UUID.randomUUID().toString())
        try {
            val input = context.contentResolver.openInputStream(attachment.getUri()) ?: return failed(GONE)
            input.use { source ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) {
                            out.close()
                            file.delete()
                            return failed(TOO_BIG)
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        val token = UUID.randomUUID().toString()
        tickets[token] = Ticket(file, System.currentTimeMillis())
        return JSONObject().put("ok", true).put("token", token).put("mime", attachment.mimetype).put("bytes", file.length())
    }

    /** The watch opened the channel for a ticket: stream the copy, then delete it. */
    fun send(context: Context, channel: ChannelClient.Channel) {
        val channels = Wearable.getChannelClient(context.applicationContext)
        val ticket = tickets.remove(channel.path.removePrefix(PATH_FILE))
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
}
