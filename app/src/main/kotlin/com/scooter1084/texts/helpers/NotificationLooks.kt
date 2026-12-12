package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.graphics.drawable.IconCompat
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.json.JSONObject
import com.scooter1084.texts.R
import java.io.File

/**
 * How a chat's notifications look. Every value is optional: a chat only holds what was changed for it,
 * anything left empty comes from the settings for all chats, and after that from the app's defaults.
 */
data class NotificationLook(
    val icon: String? = null,        // status bar icon: a shape name, "letter" or "picture"
    val letter: String? = null,      // the character drawn when icon is "letter"
    val drawing: String? = null,     // the file of a home-made icon when icon is "drawn"
    val picture: String? = null,     // round picture: "contact", "chat" or "emoji"
    val emoji: String? = null,
    val emojiColor: Int? = null,
    val photoPreviews: Boolean? = null,
    val hideOnLockScreen: Boolean? = null,
) {
    fun isEmpty() = this == NotificationLook()

    fun over(other: NotificationLook) = NotificationLook(
        icon = icon ?: other.icon,
        letter = letter ?: other.letter,
        drawing = drawing ?: other.drawing,
        picture = picture ?: other.picture,
        emoji = emoji ?: other.emoji,
        emojiColor = emojiColor ?: other.emojiColor,
        photoPreviews = photoPreviews ?: other.photoPreviews,
        hideOnLockScreen = hideOnLockScreen ?: other.hideOnLockScreen,
    )

    fun toJson() = JSONObject().apply {
        icon?.let { put("icon", it) }
        letter?.let { put("letter", it) }
        drawing?.let { put("drawing", it) }
        picture?.let { put("picture", it) }
        emoji?.let { put("emoji", it) }
        emojiColor?.let { put("emojiColor", it) }
        photoPreviews?.let { put("photoPreviews", it) }
        hideOnLockScreen?.let { put("hideOnLockScreen", it) }
    }

    companion object {
        const val ICON_APP = "app"
        const val ICON_LETTER = "letter"
        const val ICON_PICTURE = "picture"
        const val ICON_DRAWN = "drawn"
        const val PICTURE_CONTACT = "contact"
        const val PICTURE_CHAT = "chat"
        const val PICTURE_EMOJI = "emoji"

        /** The ready-made status bar shapes, in the order they are offered. */
        val shapes = linkedMapOf(
            ICON_APP to R.drawable.ic_messenger,
            "heart" to org.fossify.commons.R.drawable.ic_heart_vector,
            "star" to org.fossify.commons.R.drawable.ic_star_vector,
            "bell" to org.fossify.commons.R.drawable.ic_bell_vector,
            "pin" to org.fossify.commons.R.drawable.ic_pin_filled_vector,
            "person" to org.fossify.commons.R.drawable.ic_person_vector,
            "people" to org.fossify.commons.R.drawable.ic_people_vector,
            "phone" to org.fossify.commons.R.drawable.ic_phone_vector,
            "tag" to org.fossify.commons.R.drawable.ic_label_vector,
        )

        fun fromJson(json: JSONObject?): NotificationLook {
            if (json == null) return NotificationLook()
            fun string(key: String) = if (json.has(key)) json.optString(key).ifEmpty { null } else null
            return NotificationLook(
                icon = string("icon"),
                letter = string("letter"),
                drawing = string("drawing"),
                picture = string("picture"),
                emoji = string("emoji"),
                emojiColor = if (json.has("emojiColor")) json.optInt("emojiColor") else null,
                photoPreviews = if (json.has("photoPreviews")) json.optBoolean("photoPreviews") else null,
                hideOnLockScreen = if (json.has("hideOnLockScreen")) json.optBoolean("hideOnLockScreen") else null,
            )
        }
    }
}

/** Stores notification looks (one for all chats, one per chat) and draws their icons. */
class NotificationLooks(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var defaultLook: NotificationLook
        get() = read(KEY_DEFAULT)
        set(value) = write(KEY_DEFAULT, value)

    fun lookFor(threadId: Long): NotificationLook = read(KEY_THREAD + threadId)

    fun setLookFor(threadId: Long, look: NotificationLook) = write(KEY_THREAD + threadId, look)

    /** What a chat's notifications actually use. A [threadId] of 0 gives the settings for all chats. */
    fun resolve(threadId: Long): NotificationLook =
        if (threadId == 0L) defaultLook else lookFor(threadId).over(defaultLook)

    fun forgetThread(threadId: Long) = prefs.edit().remove(KEY_THREAD + threadId).apply()

    /**
     * The small icon for the status bar at the top of the screen, or null for the app's own icon.
     * Android draws these in one colour, so only the shape matters.
     */
    fun statusBarIcon(look: NotificationLook, threadId: Long, name: String): IconCompat? = try {
        when (val icon = look.icon ?: NotificationLook.ICON_APP) {
            NotificationLook.ICON_APP -> null
            NotificationLook.ICON_LETTER -> IconCompat.createWithBitmap(letterShape(look.letter ?: name))
            NotificationLook.ICON_PICTURE -> pictureShape(threadId)?.let { IconCompat.createWithBitmap(it) }
            NotificationLook.ICON_DRAWN -> look.drawing?.let { drawingFile(it) }?.takeIf { it.exists() }
                ?.let { BitmapFactory.decodeFile(it.path) }?.let { IconCompat.createWithBitmap(it) }
            else -> NotificationLook.shapes[icon]?.let { IconCompat.createWithResource(context, it) }
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Keeps a home-made icon drawn for a chat (or, with [threadId] 0, for all chats) and gives back
     * its file name. Each save gets a new name so notifications pick up the new drawing; the
     * chat's older drawings are removed.
     */
    fun saveDrawing(threadId: Long, icon: Bitmap): String? = try {
        val dir = File(context.filesDir, DRAWINGS_DIR).apply { mkdirs() }
        val prefix = "icon_${threadId}_"
        dir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
        val name = "$prefix${System.currentTimeMillis()}.png"
        File(dir, name).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        name
    } catch (_: Exception) {
        null
    }

    private fun drawingFile(name: String): File? =
        name.takeIf { it.matches(Regex("icon_-?\\d+_\\d+\\.png")) }?.let { File(File(context.filesDir, DRAWINGS_DIR), it) }

    /** The round picture on the notification, or null to keep the contact photo. */
    fun roundPicture(look: NotificationLook, threadId: Long): Bitmap? = try {
        when (look.picture) {
            NotificationLook.PICTURE_CHAT -> chatPicture(threadId, ROUND_PICTURE_SIZE)?.let { circle(it) }
            NotificationLook.PICTURE_EMOJI -> look.emoji?.let { emojiPicture(it, look.emojiColor) }
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun letterShape(text: String): Bitmap {
        val letter = text.trim().ifEmpty { "?" }.let { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()
        val bitmap = Bitmap.createBitmap(STATUS_ICON_SIZE, STATUS_ICON_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val half = STATUS_ICON_SIZE / 2f
        canvas.drawCircle(half, half, half, paint)
        // the letter is cut out of the circle, so it stays readable in one colour
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        drawCentered(canvas, letter, paint.apply { typeface = Typeface.DEFAULT_BOLD }, STATUS_ICON_SIZE * LETTER_SCALE)
        return bitmap
    }

    /** Turns the chat's picture into a one-colour shape: its dark parts become the icon. */
    private fun pictureShape(threadId: Long): Bitmap? {
        val source = chatPicture(threadId, STATUS_ICON_SIZE) ?: return null
        val size = STATUS_ICON_SIZE
        val pixels = IntArray(size * size)
        source.getPixels(pixels, 0, size, 0, 0, size, size)
        val brightness = IntArray(pixels.size) { index ->
            val pixel = pixels[index]
            (Color.red(pixel) * RED_WEIGHT + Color.green(pixel) * GREEN_WEIGHT + Color.blue(pixel) * BLUE_WEIGHT) / WEIGHT_TOTAL
        }
        val middle = brightness.sorted()[brightness.size / 2]
        val half = size / 2f
        for (index in pixels.indices) {
            val x = index % size - half
            val y = index / size - half
            val insideCircle = x * x + y * y <= half * half
            pixels[index] = if (insideCircle && brightness[index] <= middle) Color.WHITE else Color.TRANSPARENT
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun emojiPicture(emoji: String, color: Int?): Bitmap {
        val size = ROUND_PICTURE_SIZE
        val background = color ?: context.getProperPrimaryColor()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = background }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = background.getContrastColor()
        drawCentered(canvas, emoji.trim(), paint, size * EMOJI_SCALE)
        return bitmap
    }

    private fun drawCentered(canvas: Canvas, text: String, paint: Paint, textSize: Float) {
        paint.textSize = textSize
        paint.textAlign = Paint.Align.CENTER
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        canvas.drawText(text, canvas.width / 2f, canvas.height / 2f - bounds.exactCenterY(), paint)
    }

    /** The picture chosen for the chat in Chat look, cropped to a square of [size] pixels. */
    private fun chatPicture(threadId: Long, size: Int): Bitmap? {
        val file: File = ChatLooks(context).chatPhotoFor(threadId) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(square, size, size, true)
    }

    private fun circle(square: Bitmap): Bitmap {
        val size = square.width
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(square, 0f, 0f, paint)
        return bitmap
    }

    private fun read(key: String): NotificationLook = try {
        NotificationLook.fromJson(prefs.getString(key, null)?.let { JSONObject(it) })
    } catch (_: Exception) {
        NotificationLook()
    }

    private fun write(key: String, look: NotificationLook) {
        if (look.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, look.toJson().toString()).apply()
        }
    }

    companion object {
        private const val PREFS = "notification_looks"
        private const val KEY_DEFAULT = "default"
        private const val KEY_THREAD = "thread_"
        const val STATUS_ICON_SIZE = 96
        private const val DRAWINGS_DIR = "drawn_icons"
        private const val PNG_QUALITY = 100
        private const val ROUND_PICTURE_SIZE = 192
        private const val LETTER_SCALE = 0.68f
        private const val EMOJI_SCALE = 0.55f
        private const val RED_WEIGHT = 30
        private const val GREEN_WEIGHT = 59
        private const val BLUE_WEIGHT = 11
        private const val WEIGHT_TOTAL = 100
    }
}
