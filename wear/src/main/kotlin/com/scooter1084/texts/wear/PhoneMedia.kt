package com.scooter1084.texts.wear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Pictures, voice notes and Read it's voice from the phone. They come over the watch's own link to the phone a piece
 * at a time, and are kept on the watch for a little while so they show again at once (never the internet).
 */
object PhoneMedia {
    const val PATH_MEDIA = "/scooter/media"
    const val PATH_SAY = "/scooter/say"

    /** Never more pieces than this (about 3 MB). */
    private const val MOST_PARTS = 64
    /** Making Read it's voice takes the phone a moment. */
    private const val SAY_WAIT_MILLIS = 45_000L
    /** Read it's voice is kept a short while only, so a voice or speed picked on the phone is heard soon. */
    private const val SAY_KEEP_MILLIS = 10 * 60 * 1000L
    /** Kept pictures and sounds go after this long. */
    private const val KEEP_MILLIS = 2 * 24 * 60 * 60 * 1000L
    /** Read it's voice for the last few texts is kept. */
    private const val KEEP_SAID = 8

    class Got(val mime: String, val file: File)

    /**
     * A text's picture, video still or voice note, from the phone or from what's kept. [card]: for a new-text card
     * (the phone checks that pictures may show in that chat's notifications). Null if there's nothing to show.
     * Throws [NoPhoneException] when the phone can't be reached.
     */
    suspend fun media(context: Context, thread: Long, id: Long, card: Boolean = false): Got? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "media").apply { mkdirs() }
        val name = "${thread}_$id"
        dir.listFiles()?.firstOrNull { it.nameWithoutExtension == name && it.length() > 0 }?.let { kept ->
            return@withContext Got(mimeOf(kept), kept)
        }
        tidy(dir)
        val request = JSONObject().put("thread", thread).put("id", id).put("card", card)
        val (mime, bytes) = fetch(context, PATH_MEDIA, request, null) ?: return@withContext null
        val file = File(dir, "$name.${extensionOf(mime)}")
        file.writeBytes(bytes)
        Got(mime, file)
    }

    /** A text's picture (or its video's still), ready to show; null if there isn't one. */
    suspend fun picture(context: Context, thread: Long, id: Long, card: Boolean = false): Bitmap? {
        val got = media(context, thread, id, card) ?: return null
        if (!got.mime.startsWith("image/")) return null
        return withContext(Dispatchers.IO) { BitmapFactory.decodeFile(got.file.path) }
    }

    /**
     * Read it's voice saying [text], made on the phone in the voice picked there. Null when the watch's own voice should
     * read it instead. Throws [NoPhoneException] when the phone can't be reached.
     */
    suspend fun say(context: Context, text: String): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "say").apply { mkdirs() }
        val name = Integer.toHexString(text.hashCode())
        dir.listFiles()?.firstOrNull {
            it.nameWithoutExtension == name && it.length() > 0 && System.currentTimeMillis() - it.lastModified() < SAY_KEEP_MILLIS
        }?.let { return@withContext it }
        // only the last few are kept
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP_SAID - 1)?.forEach { it.delete() }
        val (mime, bytes) = fetch(context, PATH_SAY, JSONObject().put("text", text), SAY_WAIT_MILLIS) ?: return@withContext null
        val file = File(dir, "$name.${extensionOf(mime)}")
        file.writeBytes(bytes)
        file
    }

    /** Asks the phone for each piece in turn. Null when the phone says no. */
    private suspend fun fetch(context: Context, path: String, request: JSONObject, firstWait: Long?): Pair<String, ByteArray>? {
        val link = PhoneLink(context)
        val first = link.ask(path, JSONObject(request.toString()).put("part", 0).toString(), firstWait)
        if (!first.optBoolean("ok")) return null
        val parts = first.optInt("parts", 1)
        if (parts < 1 || parts > MOST_PARTS) return null
        val mime = first.optString("mime")
        val key = first.optString("key")
        val out = ByteArrayOutputStream()
        out.write(Base64.decode(first.optString("data"), Base64.NO_WRAP))
        for (part in 1 until parts) {
            val next = JSONObject(request.toString()).put("part", part)
            if (key.isNotEmpty()) next.put("key", key)
            val answer = link.ask(path, next.toString())
            if (!answer.optBoolean("ok")) return null
            out.write(Base64.decode(answer.optString("data"), Base64.NO_WRAP))
        }
        if (out.size() == 0) return null
        return mime to out.toByteArray()
    }

    private fun fresh(file: File) = System.currentTimeMillis() - file.lastModified() < KEEP_MILLIS

    private fun tidy(dir: File) {
        dir.listFiles()?.filterNot { fresh(it) }?.forEach { it.delete() }
    }

    fun extensionOf(mime: String): String = when (mime.lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "audio/aac" -> "aac"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/amr" -> "amr"
        "audio/3gpp" -> "3gp"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
        "audio/mpeg", "audio/mp3" -> "mp3"
        "audio/ogg" -> "ogg"
        else -> "bin"
    }

    private fun mimeOf(file: File): String = when (file.extension) {
        "jpg" -> "image/jpeg"
        "png" -> "image/png"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "amr" -> "audio/amr"
        "3gp" -> "audio/3gpp"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "ogg" -> "audio/ogg"
        else -> "application/octet-stream"
    }

    /** A made-up picture for the test build's made-up chats (the simulated watch has no phone). */
    fun demoPicture(): Bitmap {
        val size = 360
        val bitmap = Bitmap.createBitmap(size, size * 3 / 4, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size * 0.75f, 0xFFFF7B1C.toInt(), 0xFF3A1F0C.toInt(), Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawRect(0f, 0f, size.toFloat(), size * 0.75f, paint)
        return bitmap
    }
}
