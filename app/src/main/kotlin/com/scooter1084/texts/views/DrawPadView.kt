package com.scooter1084.texts.views

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * A square to draw on with a finger, for a home-made status bar icon. Lines are fairly bold and round,
 * because Android shows status bar icons tiny and in one colour: bold shapes read best.
 */
class DrawPadView(context: Context) : View(context) {
    /** Called after every change, so the preview can follow along. */
    var onChange: (() -> Unit)? = null

    var inkColor = Color.BLACK
        set(value) {
            field = value
            invalidate()
        }
    var padColor = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    // strokes are kept in 0..1 units, so the same drawing can be painted at any size
    private val strokes = mutableListOf<MutableList<Float>>()
    private var current: MutableList<Float>? = null

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pad = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    val isEmpty get() = strokes.isEmpty()

    fun undo() {
        if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex)
        changed()
    }

    fun clear() {
        strokes.clear()
        changed()
    }

    private fun changed() {
        invalidate()
        onChange?.invoke()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(side, side)
    }

    override fun onDraw(canvas: Canvas) {
        val side = width.toFloat()
        pad.color = padColor
        canvas.drawRoundRect(RectF(0f, 0f, side, side), side * CORNER, side * CORNER, pad)
        // a faint circle shows roughly where the icon will sit
        guide.color = (inkColor and RGB_MASK) or (GUIDE_ALPHA shl ALPHA_SHIFT)
        guide.strokeWidth = side * GUIDE_WIDTH
        canvas.drawCircle(side / 2, side / 2, side * GUIDE_RADIUS, guide)
        ink.color = inkColor
        paintStrokes(canvas, side)
    }

    private fun paintStrokes(canvas: Canvas, side: Float) {
        ink.strokeWidth = side * STROKE
        (strokes + listOfNotNull(current)).forEach { points ->
            if (points.size <= 2) {
                // a single tap makes a dot
                ink.style = Paint.Style.FILL
                canvas.drawCircle(points[0] * side, points[1] * side, side * STROKE / 2, ink)
                ink.style = Paint.Style.STROKE
                return@forEach
            }
            val path = Path()
            path.moveTo(points[0] * side, points[1] * side)
            var i = 2
            while (i + 1 < points.size) {
                path.lineTo(points[i] * side, points[i + 1] * side)
                i += 2
            }
            canvas.drawPath(path, ink)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val side = width.toFloat().takeIf { it > 0 } ?: return false
        val x = (event.x / side).coerceIn(0f, 1f)
        val y = (event.y / side).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true) // drawing, not scrolling the page
                current = mutableListOf(x, y)
            }
            MotionEvent.ACTION_MOVE -> current?.apply {
                add(x)
                add(y)
            }
            MotionEvent.ACTION_UP -> {
                current?.let { strokes.add(it) }
                current = null
                changed()
                return true
            }
            MotionEvent.ACTION_CANCEL -> current = null
        }
        invalidate()
        return true
    }

    /** The drawing as a one-colour icon: white lines on a see-through square of [size] pixels. */
    fun toIcon(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val savedColor = ink.color
        ink.color = Color.WHITE
        paintStrokes(Canvas(bitmap), size.toFloat())
        ink.color = savedColor
        return bitmap
    }

    companion object {
        private const val STROKE = 0.075f
        private const val CORNER = 0.08f
        private const val GUIDE_ALPHA = 0x30
        private const val GUIDE_WIDTH = 0.006f
        private const val GUIDE_RADIUS = 0.45f
        private const val RGB_MASK = 0x00FFFFFF
        private const val ALPHA_SHIFT = 24
    }
}
