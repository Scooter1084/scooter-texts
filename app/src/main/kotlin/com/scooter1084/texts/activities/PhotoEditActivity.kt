package com.scooter1084.texts.activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import androidx.exifinterface.media.ExifInterface
import org.fossify.commons.extensions.getMyFileUri
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.PillUi
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Crop or turn a photo before it is sent. The original photo is never changed: the edited copy is
 * saved in the app's own cache and replaces it in the message box only.
 */
class PhotoEditActivity : SimpleActivity() {
    private lateinit var cropView: CropView
    private var photo: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: run { finish(); return }
        val ui = PillUi(this)
        val density = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
        }
        cropView = CropView(this, getProperPrimaryColor())
        root.addView(cropView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getProperBackgroundColor())
            val pad = (PAD_DP * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        ui.choices(bar, listOf(getString(R.string.photo_turn_left), getString(R.string.photo_turn_right), getString(R.string.photo_reset)), -1) { index ->
            when (index) {
                0 -> turn(-90f)
                1 -> turn(90f)
                else -> cropView.resetCrop()
            }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancel = ui.bigPill(getString(org.fossify.commons.R.string.cancel), filled = false).apply {
            setOnClickListener { finish() }
        }
        val use = ui.bigPill(getString(R.string.photo_use), filled = true).apply {
            setOnClickListener { save() }
        }
        val gap = (PAD_DP * density).toInt()
        buttons.addView(cancel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap })
        buttons.addView(use, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(buttons)
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        ensureBackgroundThread {
            val loaded = load(uri)
            runOnUiThread {
                if (loaded == null) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    finish()
                } else {
                    photo = loaded
                    cropView.setPhoto(loaded)
                }
            }
        }
    }

    /** Reads the photo at a size that is plenty for a text, upright as the camera meant it. */
    private fun load(uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        val degrees = try {
            contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        } catch (_: Exception) {
            0
        }
        if (bitmap != null && degrees != 0) rotate(bitmap, degrees.toFloat()) else bitmap
    } catch (_: Throwable) {
        null
    }

    private fun rotate(bitmap: Bitmap, degrees: Float): Bitmap =
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)

    private fun turn(degrees: Float) {
        val current = photo ?: return
        val turned = rotate(current, degrees)
        photo = turned
        cropView.setPhoto(turned)
    }

    private fun save() {
        val current = photo ?: return
        val area = cropView.cropInPhoto()
        ensureBackgroundThread {
            val result = try {
                val cropped = Bitmap.createBitmap(
                    current,
                    area.left.toInt().coerceIn(0, current.width - 1),
                    area.top.toInt().coerceIn(0, current.height - 1),
                    area.width().toInt().coerceIn(1, current.width - area.left.toInt().coerceIn(0, current.width - 1)),
                    area.height().toInt().coerceIn(1, current.height - area.top.toInt().coerceIn(0, current.height - 1)),
                )
                val dir = File(cacheDir, "attachments").apply { mkdirs() }
                val file = File(dir, "edited_${System.currentTimeMillis()}.jpg")
                file.outputStream().use { cropped.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                getMyFileUri(file)
            } catch (_: Throwable) {
                null
            }
            runOnUiThread {
                if (result == null) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                } else {
                    setResult(Activity.RESULT_OK, Intent().setData(result).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    finish()
                }
            }
        }
    }

    companion object {
        private const val MAX_SIDE = 2048
        private const val JPEG_QUALITY = 92
        private const val PAD_DP = 12
    }
}

/** Shows the photo with a frame that can be dragged by its corners or moved as a whole. */
private class CropView(context: Context, private val accent: Int) : View(context) {
    private var photo: Bitmap? = null
    private val shown = RectF()      // where the photo is drawn on screen
    private val crop = RectF()       // the frame, in screen pixels
    private val density = resources.displayMetrics.density
    private val dim = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        color = Color.WHITE
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private var dragging = NONE
    private var lastX = 0f
    private var lastY = 0f

    init {
        contentDescription = context.getString(R.string.photo_crop_area)
    }

    fun setPhoto(bitmap: Bitmap) {
        photo = bitmap
        layoutPhoto()
        resetCrop()
    }

    fun resetCrop() {
        crop.set(shown)
        invalidate()
    }

    /** The frame in the photo's own pixels. */
    fun cropInPhoto(): RectF {
        val bitmap = photo ?: return RectF()
        val scale = bitmap.width / shown.width()
        return RectF(
            (crop.left - shown.left) * scale,
            (crop.top - shown.top) * scale,
            (crop.right - shown.left) * scale,
            (crop.bottom - shown.top) * scale,
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutPhoto()
        resetCrop()
    }

    private fun layoutPhoto() {
        val bitmap = photo ?: return
        if (width == 0 || height == 0) return
        val margin = MARGIN_DP * density
        val scale = min((width - 2 * margin) / bitmap.width, (height - 2 * margin) / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        shown.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = photo ?: return
        canvas.drawBitmap(bitmap, null, shown, null)
        canvas.drawRect(shown.left, shown.top, shown.right, crop.top, dim)
        canvas.drawRect(shown.left, crop.bottom, shown.right, shown.bottom, dim)
        canvas.drawRect(shown.left, crop.top, crop.left, crop.bottom, dim)
        canvas.drawRect(crop.right, crop.top, shown.right, crop.bottom, dim)
        canvas.drawRect(crop, frame)
        val r = HANDLE_DP * density
        listOf(crop.left to crop.top, crop.right to crop.top, crop.left to crop.bottom, crop.right to crop.bottom).forEach {
            canvas.drawCircle(it.first, it.second, r, handle)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (photo == null) return false
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val reach = TOUCH_DP * density
                dragging = when {
                    near(x, y, crop.left, crop.top, reach) -> TOP_LEFT
                    near(x, y, crop.right, crop.top, reach) -> TOP_RIGHT
                    near(x, y, crop.left, crop.bottom, reach) -> BOTTOM_LEFT
                    near(x, y, crop.right, crop.bottom, reach) -> BOTTOM_RIGHT
                    crop.contains(x, y) -> MOVE
                    else -> NONE
                }
                lastX = x
                lastY = y
                parent?.requestDisallowInterceptTouchEvent(dragging != NONE)
                return dragging != NONE
            }
            MotionEvent.ACTION_MOVE -> {
                val smallest = MIN_DP * density
                when (dragging) {
                    TOP_LEFT -> { crop.left = x.coerceIn(shown.left, crop.right - smallest); crop.top = y.coerceIn(shown.top, crop.bottom - smallest) }
                    TOP_RIGHT -> { crop.right = x.coerceIn(crop.left + smallest, shown.right); crop.top = y.coerceIn(shown.top, crop.bottom - smallest) }
                    BOTTOM_LEFT -> { crop.left = x.coerceIn(shown.left, crop.right - smallest); crop.bottom = y.coerceIn(crop.top + smallest, shown.bottom) }
                    BOTTOM_RIGHT -> { crop.right = x.coerceIn(crop.left + smallest, shown.right); crop.bottom = y.coerceIn(crop.top + smallest, shown.bottom) }
                    MOVE -> {
                        val dx = (x - lastX).coerceIn(shown.left - crop.left, shown.right - crop.right)
                        val dy = (y - lastY).coerceIn(shown.top - crop.top, shown.bottom - crop.bottom)
                        crop.offset(dx, dy)
                    }
                }
                lastX = x
                lastY = y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun near(x: Float, y: Float, px: Float, py: Float, reach: Float) = abs(x - px) <= reach && abs(y - py) <= reach

    companion object {
        private const val NONE = 0
        private const val TOP_LEFT = 1
        private const val TOP_RIGHT = 2
        private const val BOTTOM_LEFT = 3
        private const val BOTTOM_RIGHT = 4
        private const val MOVE = 5
        private const val MARGIN_DP = 24
        private const val HANDLE_DP = 9
        private const val TOUCH_DP = 36
        private const val MIN_DP = 48
    }
}
