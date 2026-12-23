package com.scooter1084.texts.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValue
import org.fossify.commons.extensions.queryCursor
import org.fossify.commons.helpers.isQPlus
import com.scooter1084.texts.extensions.messagesDB

/**
 * Finds how much room each chat's pictures and videos take on the phone, and removes old ones
 * when asked. Only the pictures and videos go: the texts, and any words sent with a picture, stay.
 */
class StorageSaver(private val context: Context) {
    class Part(val id: Long, val messageId: Long, val date: Long, val bytes: Long, val isVideo: Boolean)

    class Chat(val threadId: Long, val parts: List<Part>) {
        val bytes get() = parts.sumOf { it.bytes }
        val pictures get() = parts.count { !it.isVideo }
        val videos get() = parts.count { it.isVideo }
        fun olderThan(cutoff: Long) = parts.filter { it.date < cutoff }
    }

    /** Every chat with pictures or videos, biggest first. [progress] is told how many were measured. */
    @SuppressLint("NewApi")
    fun scan(progress: (Int) -> Unit = {}): List<Chat> {
        // which chat and date each picture message belongs to
        val messages = HashMap<Long, Pair<Long, Long>>()
        // only received and sent picture messages: never drafts or ones still waiting to go out,
        // so nothing can later be sent without its picture
        val boxes = "${Mms.MESSAGE_BOX} IN (${Mms.MESSAGE_BOX_INBOX}, ${Mms.MESSAGE_BOX_SENT})"
        context.queryCursor(Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.THREAD_ID, Mms.DATE), selection = boxes) { cursor ->
            messages[cursor.getLongValue(Mms._ID)] = cursor.getLongValue(Mms.THREAD_ID) to cursor.getLongValue(Mms.DATE) * MILLIS
        }
        val byChat = HashMap<Long, MutableList<Part>>()
        var measured = 0
        context.queryCursor(partsUri(), arrayOf(Mms.Part._ID, Mms.Part.MSG_ID, Mms.Part.CONTENT_TYPE)) { cursor ->
            val type = cursor.getStringValue(Mms.Part.CONTENT_TYPE).orEmpty().lowercase()
            val isVideo = type.startsWith("video/")
            if (!isVideo && !type.startsWith("image/")) return@queryCursor
            val id = cursor.getLongValue(Mms.Part._ID)
            val messageId = cursor.getLongValue(Mms.Part.MSG_ID)
            val (threadId, date) = messages[messageId] ?: return@queryCursor
            byChat.getOrPut(threadId) { ArrayList() }.add(Part(id, messageId, date, sizeOf(id), isVideo))
            measured++
            if (measured % PROGRESS_EVERY == 0) progress(measured)
        }
        return byChat.map { (threadId, parts) -> Chat(threadId, parts) }.sortedByDescending { it.bytes }
    }

    /** Removes [parts] of one chat from the phone and from the app's own copy of its texts. Returns how many went. */
    fun remove(threadId: Long, parts: List<Part>): Int {
        var removed = 0
        val gone = HashSet<Long>()
        parts.forEach { part ->
            try {
                val uri = partUri(part.id)
                if (context.contentResolver.delete(uri, null, null) > 0) {
                    removed++
                    gone += part.id
                }
            } catch (_: Exception) {
                // a part that can't be removed just stays
            }
        }
        // the chat shows texts from the app's own copy, so the pictures come out of there too
        try {
            context.messagesDB.getThreadMessages(threadId).forEach { message ->
                val attachment = message.attachment ?: return@forEach
                val kept = attachment.attachments.filterNot { isMmsPart(it.uriString) && partIdOf(it.uriString) in gone }
                if (kept.size != attachment.attachments.size) {
                    attachment.attachments = ArrayList(kept)
                    context.messagesDB.insertOrUpdate(message)
                }
            }
        } catch (_: Exception) {
            // the chat reloads from the phone next time it opens anyway
        }
        return removed
    }

    private fun partIdOf(uri: String): Long? = uri.substringAfterLast('/').toLongOrNull()

    private fun isMmsPart(uri: String) = uri.startsWith("content://mms/part/") || uri.contains("/part/")

    private fun sizeOf(partId: Long): Long = try {
        context.contentResolver.openFileDescriptor(partUri(partId), "r")?.use { it.statSize.coerceAtLeast(0) } ?: 0L
    } catch (_: Exception) {
        0L
    }

    @SuppressLint("NewApi")
    private fun partsUri(): Uri = if (isQPlus()) Mms.Part.CONTENT_URI else Uri.parse("content://mms/part")

    private fun partUri(id: Long): Uri = Uri.parse("content://mms/part/$id")

    companion object {
        private const val MILLIS = 1000L
        private const val PROGRESS_EVERY = 50
    }
}
