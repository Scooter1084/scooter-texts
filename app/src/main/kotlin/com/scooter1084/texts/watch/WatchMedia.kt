package com.scooter1084.texts.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import com.scooter1084.texts.helpers.CardTexts
import com.scooter1084.texts.models.Message
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pictures, voice notes and Read it's voice for the Scooter Texts watch app. They go over the watch's own Bluetooth
 * link, a piece at a time (the link takes about 100 KB at once), and nothing here uses the internet. A picture goes
 * small, sized for the watch's screen; a video goes as a still from its start.
 */
object WatchMedia {
    /** How long a side of a picture is at most, in dots (a Galaxy Watch screen is about 480 across). */
    private const val PICTURE_SIDE = 480
    private const val PICTURE_QUALITY = 80

    /** A voice note longer than this stays on the phone (about 3 MB). */
    private const val MOST_SOUND_BYTES = 3 * 1024 * 1024

    /** Ready answers kept for the next pieces (the newest few). */
    private const val KEEP = 6

    const val PHOTO_MIME = "image/jpeg"

    class Prepared(val mime: String, val bytes: ByteArray)

    private val kept = object : LinkedHashMap<String, Prepared>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Prepared>?) = size > KEEP
    }

    fun find(key: String): Prepared? = synchronized(kept) { kept[key] }

    fun keep(key: String, prepared: Prepared) {
        synchronized(kept) { kept[key] = prepared }
    }

    /** The answer for piece [part] of [prepared]: what it is, how many pieces there are, and this piece. */
    fun answer(prepared: Prepared, part: Int): JSONObject {
        val count = Parts.count(prepared.bytes.size)
        val range = Parts.range(prepared.bytes.size, part.coerceIn(0, count - 1))
        val data = if (range.isEmpty()) ByteArray(0) else prepared.bytes.copyOfRange(range.first, range.last + 1)
        return JSONObject()
            .put("ok", true)
            .put("mime", prepared.mime)
            .put("parts", count)
            .put("part", part)
            .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
    }

    /** What the watch gets for [message]: a small picture, a still of a video, or a voice note. Null for anything else. */
    fun prepare(context: Context, message: Message): Prepared? {
        val attachment = message.attachment?.attachments?.firstOrNull { !it.mimetype.startsWith("text/") } ?: return null
        val uri = attachment.getUri()
        return when (CardTexts.mediaKind(attachment.mimetype)) {
            CardTexts.PHOTO -> picture(context, uri)?.let { Prepared(PHOTO_MIME, it) }
            CardTexts.VIDEO -> still(context, uri)?.let { Prepared(PHOTO_MIME, it) }
            CardTexts.VOICE -> sound(context, uri)?.let { Prepared(attachment.mimetype.ifBlank { "audio/amr" }, it) }
            else -> null
        }
    }

    private fun picture(context: Context, uri: Uri): ByteArray? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PICTURE_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        bitmap?.let { jpeg(it) }
    } catch (_: Exception) {
        null
    }

    private fun still(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(0)?.let { jpeg(it) }
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun sound(context: Context, uri: Uri): ByteArray? {
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MOST_SOUND_BYTES) return null
                }
                return out.toByteArray()
            }
        } catch (_: Exception) {
        }
        return null
    }

    /** A picture made small enough for the watch, as a JPEG. */
    fun jpeg(bitmap: Bitmap): ByteArray {
        val longest = max(bitmap.width, bitmap.height)
        val small = if (longest > PICTURE_SIDE) {
            val scale = PICTURE_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1), (bitmap.height * scale).roundToInt().coerceAtLeast(1), true)
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, out)
        return out.toByteArray()
    }

    /** How a thing is cut into pieces for the watch link. */
    object Parts {
        /** Each piece is at most this big (the watch link takes about 100 KB at once, and the piece is sent as text). */
        const val SIZE = 48 * 1024

        fun count(total: Int): Int = if (total <= 0) 1 else (total + SIZE - 1) / SIZE

        /** The bytes in piece [part] of [total] (an empty range for nothing at all). */
        fun range(total: Int, part: Int): IntRange {
            val start = part * SIZE
            if (start >= total) return IntRange.EMPTY
            return start until minOf(total, start + SIZE)
        }
    }
}
