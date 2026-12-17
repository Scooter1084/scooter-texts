package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.sin

/**
 * How one chat's row looks in the chat list (🎨 Customize). Every value is optional; a chat with none looks like
 * every other chat.
 * - [color], and [color2] to fade into; a [pattern] over them
 * - [picture]: a wide strip cut from [source] (a bigger copy of the photo), at [focus] (0 top … 1 bottom),
 *   darkened by [dim] (out of 255)
 * - [emoji] by the name; the name in [nameFont], [nameBig], [nameBold]
 * - [ringColor] around the round picture; [big]: a taller row with a bigger round picture
 */
data class RowLook(
    val color: Int? = null,
    val color2: Int? = null,
    val pattern: String? = null,
    val picture: String? = null,
    val source: String? = null,
    val focus: Float? = null,
    val dim: Int? = null,
    val emoji: String? = null,
    val nameFont: String? = null,
    val nameBig: Boolean = false,
    val nameBold: Boolean = false,
    val ringColor: Int? = null,
    val big: Boolean = false,
) {
    fun isEmpty() = copy(emoji = emoji?.takeIf { it.isNotBlank() }, focus = null, dim = null) == RowLook()

    /** True when the row is drawn in colors of its own (so the screen's usual text color must not be put back). */
    val hasOwnColors get() = color != null || picture != null || pattern != null

    fun toJson(): JSONObject = JSONObject().apply {
        color?.let { put("color", it) }
        color2?.let { put("color2", it) }
        pattern?.let { put("pattern", it) }
        picture?.let { put("picture", it) }
        source?.let { put("source", it) }
        focus?.let { put("focus", it.toDouble()) }
        dim?.let { put("dim", it) }
        emoji?.takeIf { it.isNotBlank() }?.let { put("emoji", it) }
        nameFont?.let { put("nameFont", it) }
        if (nameBig) put("nameBig", true)
        if (nameBold) put("nameBold", true)
        ringColor?.let { put("ring", it) }
        if (big) put("big", true)
    }

    companion object {
        fun fromJson(json: JSONObject?): RowLook {
            if (json == null) return RowLook()
            fun text(key: String) = json.optString(key).takeIf { it.isNotBlank() }
            fun number(key: String) = if (json.has(key)) json.optInt(key) else null
            return RowLook(
                color = number("color"),
                color2 = number("color2"),
                pattern = text("pattern"),
                picture = text("picture"),
                source = text("source"),
                focus = if (json.has("focus")) json.optDouble("focus").toFloat().coerceIn(0f, 1f) else null,
                dim = number("dim"),
                emoji = text("emoji"),
                nameFont = text("nameFont"),
                nameBig = json.optBoolean("nameBig"),
                nameBold = json.optBoolean("nameBold"),
                ringColor = number("ring"),
                big = json.optBoolean("big"),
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

    /** Saves [look] for the chat (none at all puts it back to normal). Pictures no longer used are deleted. */
    @Synchronized
    fun set(threadId: Long, look: RowLook) {
        val before = get(threadId)
        val kept = if (look.isEmpty()) RowLook() else look
        if (kept.isEmpty()) prefs.edit().remove(KEY + threadId).apply() else prefs.edit().putString(KEY + threadId, kept.toJson().toString()).apply()
        for (old in listOfNotNull(before.picture, before.source)) {
            if (old != kept.picture && old != kept.source) {
                bitmaps.remove(old)
                File(folder, old).delete()
            }
        }
        changes.incrementAndGet()
    }

    /**
     * Changes the chat's look from what it is now, in one step, so a slow photo finishing doesn't undo a change made
     * meanwhile. [change] gives null to leave it as it is.
     */
    @Synchronized
    fun update(threadId: Long, change: (RowLook) -> RowLook?) {
        change(get(threadId))?.let { set(threadId, it) }
    }

    /** Deletes a picture that was made but is not used after all. */
    fun discard(name: String?) {
        if (name == null) return
        bitmaps.remove(name)
        File(folder, name).delete()
    }

    /** A deleted chat leaves no look behind (a new chat could get its number later). */
    fun forgetThread(threadId: Long) = set(threadId, RowLook())

    /** Gives each of [targets] the same look as [from], with copies of its pictures. Not on the main thread. */
    fun copyTo(from: Long, targets: Collection<Long>) {
        val look = get(from)
        for (target in targets) {
            if (target == from) continue
            val stamp = System.currentTimeMillis()
            set(
                target,
                look.copy(
                    picture = look.picture?.let { copyFile(it, "${target}_${stamp}_row.jpg") },
                    source = look.source?.let { copyFile(it, "${target}_${stamp}_photo.jpg") },
                ),
            )
        }
    }

    private fun copyFile(name: String, newName: String): String? = try {
        File(folder, name).takeIf { it.isFile }?.copyTo(File(folder, newName), overwrite = true)?.name
    } catch (_: Exception) {
        null
    }

    fun pictureFile(look: RowLook): File? = look.picture?.let { File(folder, it) }?.takeIf { it.isFile }

    /**
     * Keeps a picked photo for the chat's row: a copy small enough to be quick (the right way up), and a wide strip
     * cut from it at the look's focus. Gives [look] with both in it, or null when the photo can't be read.
     * Not on the main thread.
     */
    fun savePicture(threadId: Long, uri: Uri, look: RowLook): RowLook? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        // small enough to be quick and safe, but still wider than the row: by width, and by size for long screenshots
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PICTURE_WIDTH ||
            bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > MOST_PIXELS
        ) sample *= 2
        val full = app.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        if (full == null) {
            null
        } else {
            val photo = upright(full, uri)
            val stamp = System.currentTimeMillis()
            val sourceName = "${threadId}_${stamp}_photo.jpg"
            File(folder, sourceName).outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }
            val focus = look.focus ?: DEFAULT_FOCUS
            val stripName = "${threadId}_${stamp}_row.jpg"
            File(folder, stripName).outputStream().use { wideStrip(photo, focus).compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }
            look.copy(picture = stripName, source = sourceName, focus = focus)
        }
    } catch (_: Throwable) {
        // a photo too big to open (out of memory) must not stop the app
        null
    }

    /** Cuts the row's strip again from the kept photo, at [focus]. Gives the new look, or null. Not on the main thread. */
    fun moveStrip(threadId: Long, look: RowLook, focus: Float): RowLook? = try {
        val source = look.source?.let { File(folder, it) }?.takeIf { it.isFile }
        val photo = source?.let { BitmapFactory.decodeFile(it.path) }
        if (photo == null) {
            null
        } else {
            val stripName = "${threadId}_${System.currentTimeMillis()}_row.jpg"
            File(folder, stripName).outputStream().use { wideStrip(photo, focus).compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }
            look.copy(picture = stripName, focus = focus)
        }
    } catch (_: Throwable) {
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

    /** A strip of the photo as wide as a chat row (about 4 to 1), at most [PICTURE_WIDTH] across, at [focus]. */
    private fun wideStrip(full: Bitmap, focus: Float): Bitmap {
        val width = full.width
        val height = minOf(full.height, width / PICTURE_ASPECT).coerceAtLeast(1)
        val top = ((full.height - height) * focus.coerceIn(0f, 1f)).toInt()
        val cut = Bitmap.createBitmap(full, 0, top, width, height)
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

    /** A tiny copy of the row's picture for the watch's chat list, as text (Base64), or null. */
    fun watchPicture(look: RowLook): String? = try {
        bitmap(look)?.let { strip ->
            val small = Bitmap.createScaledBitmap(strip, WATCH_WIDTH, (WATCH_WIDTH * strip.height / strip.width).coerceAtLeast(1), true)
            val bytes = ByteArrayOutputStream().use { small.compress(Bitmap.CompressFormat.JPEG, WATCH_QUALITY, it); it.toByteArray() }
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }
    } catch (_: Throwable) {
        null
    }

    companion object {
        private const val PREFS = "row_looks"
        private const val FOLDER = "row_looks"
        private const val KEY = "row_"
        private const val PICTURE_WIDTH = 1080
        private const val PICTURE_ASPECT = 4
        private const val PICTURE_QUALITY = 85
        private const val MOST_PIXELS = 4_000_000L
        private const val WATCH_WIDTH = 280
        private const val WATCH_QUALITY = 60

        /** Where the strip is cut when none was picked: a little above the middle, where faces usually are. */
        const val DEFAULT_FOCUS = 0.33f
        /** How dark the picture gets when none was picked (out of 255). */
        const val DEFAULT_DIM = 0x8C

        // row pictures kept ready while scrolling: about a dozen
        private const val KEEP_BYTES = 12 * 1024 * 1024
        private val bitmaps = object : LruCache<String, Bitmap>(KEEP_BYTES) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

        private val changes = AtomicInteger()

        /** Goes up with every change, so the chat list knows to redraw its rows. */
        val version: Int get() = changes.get()

        /** The emoji tags offered first (any other can be typed). */
        val EMOJI = listOf("❤️", "⭐", "🏠", "💼", "👶", "🐶", "🐱", "🎉", "🌸", "⚽", "🎮", "😂")
    }
}

/**
 * Readable colors for a chat row with a color of its own. Plain math (no Android), so it can be checked in tests.
 * Contrast follows the usual web rule: 4.5 for words, 3 for big bold names. A fade has two fills: the words and the
 * name must read well on both.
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
    fun words(fill: Int, usual: Int): Int = words(listOf(fill), usual)

    fun words(fills: List<Int>, usual: Int): Int =
        if (fills.all { contrast(usual, it) >= WORDS_CONTRAST }) usual else plain(fills)

    /** The name: in the chat's own color, made darker or lighter until it reads well on the fill. */
    fun name(fill: Int, color: Int): Int = name(listOf(fill), color)

    fun name(fills: List<Int>, color: Int): Int {
        val toward = plain(fills)
        for (step in 0..NAME_STEPS) {
            val tried = mix(color, toward, step.toFloat() / NAME_STEPS)
            if (fills.all { contrast(tried, it) >= NAME_CONTRAST }) return tried
        }
        return toward
    }

    /** Black or white, whichever reads better on [fill]. */
    fun plain(fill: Int): Int = plain(listOf(fill))

    /** Black or white, whichever reads better on the harder of [fills]. */
    fun plain(fills: List<Int>): Int {
        val onBlack = fills.minOf { contrast(BLACK, it) }
        val onWhite = fills.minOf { contrast(WHITE, it) }
        return if (onBlack >= onWhite) BLACK else WHITE
    }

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

/** The patterns a chat row can have: small shapes in the chat's color, soft enough to read over. */
object RowPatterns {
    const val DOTS = "dots"
    const val STRIPES = "stripes"
    const val HEARTS = "hearts"
    const val STARS = "stars"
    val ALL = listOf(DOTS, STRIPES, HEARTS, STARS)

    private const val DOT_STEP_DP = 18f
    private const val DOT_RADIUS_DP = 2.5f
    private const val SHAPE_STEP_DP = 30f
    private const val HEART_SIZE_DP = 5f
    private const val STAR_SIZE_DP = 6.5f
    private const val STRIPE_GAP_DP = 16f
    const val STRIPE_WIDTH_DP = 3f

    /** Adds [pattern]'s shapes over [box] to [path] (stripes are lines, the rest are filled shapes). */
    fun addTo(path: Path, pattern: String?, box: RectF, density: Float) {
        when (pattern) {
            DOTS -> grid(box, DOT_STEP_DP * density) { x, y -> path.addCircle(x, y, DOT_RADIUS_DP * density, Path.Direction.CW) }
            HEARTS -> grid(box, SHAPE_STEP_DP * density) { x, y -> heart(path, x, y, HEART_SIZE_DP * density) }
            STARS -> grid(box, SHAPE_STEP_DP * density) { x, y -> star(path, x, y, STAR_SIZE_DP * density) }
            STRIPES -> {
                val gap = STRIPE_GAP_DP * density
                var x = box.left - box.height()
                while (x < box.right) {
                    path.moveTo(x, box.bottom)
                    path.lineTo(x + box.height(), box.top)
                    x += gap
                }
            }
        }
    }

    private inline fun grid(box: RectF, step: Float, add: (Float, Float) -> Unit) {
        if (step <= 0f) return
        var row = 0
        var y = box.top + step / 2
        while (y < box.bottom + step) {
            val shift = if (row % 2 == 1) step / 2 else 0f
            var x = box.left + step / 2 + shift - step
            while (x < box.right + step) {
                add(x, y)
                x += step
            }
            y += step
            row++
        }
    }

    private fun heart(path: Path, x: Float, y: Float, s: Float) {
        path.moveTo(x, y + s)
        path.cubicTo(x - 2f * s, y - 0.2f * s, x - 0.9f * s, y - 1.6f * s, x, y - 0.6f * s)
        path.cubicTo(x + 0.9f * s, y - 1.6f * s, x + 2f * s, y - 0.2f * s, x, y + s)
        path.close()
    }

    private fun star(path: Path, x: Float, y: Float, s: Float) {
        for (i in 0 until 10) {
            val radius = if (i % 2 == 0) s else s * 0.45f
            val angle = Math.toRadians(-90.0 + i * 36.0)
            val px = x + (radius * cos(angle)).toFloat()
            val py = y + (radius * sin(angle)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
    }
}

/** A chat row's card in its own color (or a fade of two), with an optional pattern and outline. */
class RowCardDrawable(
    private val fills: List<Int>,
    private val pattern: String?,
    patternColor: Int,
    private val cornerPx: Float,
    private val strokePx: Float,
    strokeColor: Int,
    private val density: Float,
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = patternColor
        if (pattern == RowPatterns.STRIPES) {
            style = Paint.Style.STROKE
            strokeWidth = RowPatterns.STRIPE_WIDTH_DP * density
        }
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        color = strokeColor
    }
    private val box = RectF()
    private val clip = Path()
    private val shapes = Path()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        box.set(bounds)
        clip.reset()
        clip.addRoundRect(box, cornerPx, cornerPx, Path.Direction.CW)
        if (fills.size > 1) {
            fillPaint.color = Color.BLACK
            fillPaint.shader = LinearGradient(box.left, 0f, box.right, 0f, fills[0], fills[1], Shader.TileMode.CLAMP)
        } else {
            fillPaint.shader = null
            fillPaint.color = fills.firstOrNull() ?: Color.TRANSPARENT
        }
        shapes.reset()
        RowPatterns.addTo(shapes, pattern, box, density)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(box, cornerPx, cornerPx, fillPaint)
        if (!shapes.isEmpty) {
            val saved = canvas.save()
            canvas.clipPath(clip)
            canvas.drawPath(shapes, patternPaint)
            canvas.restoreToCount(saved)
        }
        if (strokePx > 0f) {
            val inset = strokePx / 2f
            canvas.drawRoundRect(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset, cornerPx, cornerPx, outline)
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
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
