package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * How one chat's row looks in the chat list: its own color, a picture behind the words, and an emoji tag after the
 * name. Every value is optional; a chat with none looks like every other chat.
 */
data class RowLook(val color: Int? = null, val picture: String? = null, val emoji: String? = null) {
    fun isEmpty() = color == null && picture == null && emoji.isNullOrBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        color?.let { put("color", it) }
        picture?.let { put("picture", it) }
        emoji?.takeIf { it.isNotBlank() }?.let { put("emoji", it) }
    }

    companion object {
        fun fromJson(json: JSONObject?): RowLook {
            if (json == null) return RowLook()
            return RowLook(
                color = if (json.has("color")) json.optInt("color") else null,
                picture = json.optString("picture").takeIf { it.isNotBlank() },
                emoji = json.optString("emoji").takeIf { it.isNotBlank() },
            )
        }
    }
}

/** Stores each chat's [RowLook]; the pictures are small copies in the app's own files. */
class RowLooks(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val folder: File
        get() = File(app.filesDir, FOLDER).apply { mkdirs() }

    fun get(threadId: Long): RowLook = try {
        RowLook.fromJson(prefs.getString(KEY + threadId, null)?.let { JSONObject(it) })
    } catch (_: Exception) {
        RowLook()
    }

    /** Every chat with a look of its own. */
    fun all(): Map<Long, RowLook> = prefs.all.mapNotNull { (key, value) ->
        val threadId = key.removePrefix(KEY).toLongOrNull() ?: return@mapNotNull null
        val look = try {
            RowLook.fromJson(JSONObject(value as? String ?: return@mapNotNull null))
        } catch (_: Exception) {
            return@mapNotNull null
        }
        threadId to look
    }.toMap()

    /** Saves [look] for the chat (none at all puts it back to normal). A picture no longer used is deleted. */
    fun set(threadId: Long, look: RowLook) {
        val before = get(threadId)
        if (look.isEmpty()) prefs.edit().remove(KEY + threadId).apply() else prefs.edit().putString(KEY + threadId, look.toJson().toString()).apply()
        if (before.picture != null && before.picture != look.picture) {
            bitmaps.remove(before.picture)
            File(folder, before.picture).delete()
        }
        changes.incrementAndGet()
    }

    /** A deleted chat leaves no look behind (a new chat could get its number later). */
    fun forgetThread(threadId: Long) = set(threadId, RowLook())

    fun pictureFile(look: RowLook): File? = look.picture?.let { File(folder, it) }?.takeIf { it.isFile }

    /**
     * Makes a small, wide copy of a picked photo for the chat's row (its middle strip), and gives its file name.
     * Null when it can't be read. Not on the main thread.
     */
    fun savePicture(threadId: Long, uri: Uri): String? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        // small enough to be quick and safe, but still wider than the row: by width, and by size for long screenshots
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PICTURE_WIDTH ||
            bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > MOST_PIXELS
        ) sample *= 2
        val full = app.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val strip = wideStrip(upright(full, uri))
        val name = "${threadId}_${System.currentTimeMillis()}.jpg"
        File(folder, name).outputStream().use { strip.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }
        name
    } catch (_: Throwable) {
        // a photo too big to open (out of memory) must not stop the app
        null
    }

    /** Turns a photo the camera saved sideways the right way up. */
    private fun upright(bitmap: Bitmap, uri: Uri): Bitmap {
        val orientation = try {
            app.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
    }

    /** The middle of the photo, as wide as a chat row (about 4 to 1), at most [PICTURE_WIDTH] across. */
    private fun wideStrip(full: Bitmap): Bitmap {
        val width = full.width
        val height = minOf(full.height, width / PICTURE_ASPECT)
        // a little above the middle, where faces usually are
        val top = (full.height - height) / 3
        val cut = Bitmap.createBitmap(full, 0, top, width, height.coerceAtLeast(1))
        if (width <= PICTURE_WIDTH) return cut
        val scale = PICTURE_WIDTH.toFloat() / width
        return Bitmap.createScaledBitmap(cut, PICTURE_WIDTH, (cut.height * scale).toInt().coerceAtLeast(1), true)
    }

    /** A row's picture, ready to draw (kept for a while, so scrolling the list stays smooth). */
    fun bitmap(look: RowLook): Bitmap? {
        val name = look.picture ?: return null
        bitmaps.get(name)?.let { return it }
        val file = pictureFile(look) ?: return null
        return BitmapFactory.decodeFile(file.path)?.also { bitmaps.put(name, it) }
    }

    companion object {
        private const val PREFS = "row_looks"
        private const val FOLDER = "row_looks"
        private const val KEY = "row_"
        private const val PICTURE_WIDTH = 1080
        private const val PICTURE_ASPECT = 4
        private const val PICTURE_QUALITY = 85
        // row pictures kept ready while scrolling: about a dozen
        private const val KEEP_BYTES = 12 * 1024 * 1024

        private val bitmaps = object : LruCache<String, Bitmap>(KEEP_BYTES) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

        private const val MOST_PIXELS = 4_000_000L
        private val changes = AtomicInteger()

        /** Goes up with every change, so the chat list knows to redraw its rows. */
        val version: Int get() = changes.get()

        /** The emoji tags offered first (any other can be typed). */
        val EMOJI = listOf("❤️", "⭐", "🏠", "💼", "👶", "🐶", "🐱", "🎉", "🌸", "⚽", "🎮", "😂")
    }
}

/**
 * Readable colors for a chat row with a color of its own. Plain math (no Android), so it can be checked in tests.
 * Contrast follows the usual web rule: 4.5 for words, 3 for big bold names.
 */
object RowColors {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    private const val WORDS_CONTRAST = 4.5
    private const val NAME_CONTRAST = 3.0
    private const val FILL_STRENGTH = 0.38f
    private const val UNREAD_EXTRA = 0.08f
    private const val NAME_STEPS = 4

    /** The color dots offered first (any other color can be picked too). */
    val CHOICES = listOf(
        0xFFFF7B1C.toInt(), // Scooter orange
        0xFFE53935.toInt(), // red
        0xFFEC407A.toInt(), // pink
        0xFFAB47BC.toInt(), // purple
        0xFF5C6BC0.toInt(), // indigo
        0xFF29B6F6.toInt(), // sky blue
        0xFF26A69A.toInt(), // teal
        0xFF66BB6A.toInt(), // green
        0xFFFFCA28.toInt(), // sunshine
        0xFF8D6E63.toInt(), // cocoa
        0xFF78909C.toInt(), // slate
    )

    /** The row's fill: the chat's color softly over the list's background. */
    fun fill(background: Int, color: Int, unread: Boolean): Int =
        mix(background, color, FILL_STRENGTH + if (unread) UNREAD_EXTRA else 0f)

    /** The words on the row: the usual text color when it reads well there, else black or white. */
    fun words(fill: Int, usual: Int): Int = if (contrast(usual, fill) >= WORDS_CONTRAST) usual else plain(fill)

    /** The name: in the chat's own color, made darker or lighter until it reads well on the fill. */
    fun name(fill: Int, color: Int): Int {
        val toward = plain(fill)
        for (step in 0..NAME_STEPS) {
            val tried = mix(color, toward, step.toFloat() / NAME_STEPS)
            if (contrast(tried, fill) >= NAME_CONTRAST) return tried
        }
        return toward
    }

    /** Black or white, whichever reads better on [fill]. */
    fun plain(fill: Int): Int = if (contrast(BLACK, fill) >= contrast(WHITE, fill)) BLACK else WHITE

    fun mix(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * t + 0.5f).toInt().coerceIn(0, 0xFF)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val c = ((color shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }
}

/**
 * A chat row's picture: the photo filling the rounded card (its middle, cropped to fit), darkened so white words
 * stay easy to read, with an outline when the chat has new texts.
 */
class RowPictureDrawable(
    private val bitmap: Bitmap,
    private val cornerPx: Float,
    private val dim: Int,
    private val strokePx: Float,
    private val strokeColor: Int,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val clip = Path()
    private val box = RectF()
    private val matrix = Matrix()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        box.set(bounds)
        clip.reset()
        clip.addRoundRect(box, cornerPx, cornerPx, Path.Direction.CW)
        val scale = maxOf(bounds.width().toFloat() / bitmap.width, bounds.height().toFloat() / bitmap.height)
        matrix.reset()
        matrix.setScale(scale, scale)
        matrix.postTranslate(
            bounds.left + (bounds.width() - bitmap.width * scale) / 2f,
            bounds.top + (bounds.height() - bitmap.height * scale) / 2f,
        )
    }

    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(bitmap, matrix, paint)
        shade.color = (dim.coerceIn(0, 0xFF) shl 24)
        canvas.drawRect(box, shade)
        canvas.restoreToCount(saved)
        if (strokePx > 0f) {
            outline.strokeWidth = strokePx
            outline.color = strokeColor
            val inset = strokePx / 2f
            canvas.drawRoundRect(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset, cornerPx, cornerPx, outline)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
