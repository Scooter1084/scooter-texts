package com.scooter1084.texts.wear

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Keeps pill buttons whole on a round screen (the same as Scooter Household's watch app). After each layout it finds
 * where every pill landed and, if a rounded end would run past the circle's edge, shrinks the whole page around the
 * screen's center just enough that every pill fits. When they already fit, the page stays full size.
 */
object RoundFit {
    /** Something to tap is at least 48 dp (a fingertip), in pixels. */
    fun tapAtLeast(context: Context, px: Int): Int = max(px, (48 * context.resources.displayMetrics.density).roundToInt())

    /** Words are at least 12 sp tall, in pixels. */
    fun textAtLeast(context: Context, px: Float): Float =
        max(px, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.resources.displayMetrics))

    fun keepInside(page: View, vararg pills: View) {
        (page as? ViewGroup)?.let { noClipping(it) }
        pills.forEach { pill -> (pill.parent as? ViewGroup)?.let { noClipping(it) } }
        page.viewTreeObserver.addOnGlobalLayoutListener { fit(page, pills) }
    }

    private fun noClipping(group: ViewGroup) {
        group.clipChildren = false
        group.clipToPadding = false
    }

    private fun fit(page: View, pills: Array<out View>) {
        val width = page.width
        val height = page.height
        if (width == 0 || height == 0) return
        val centerX = width / 2f
        val centerY = height / 2f
        val side = min(width, height).toFloat()
        // a little in from the glass, so the curve never touches a pill
        val room = side / 2f - side * 0.025f
        var scale = 1f
        for (pill in pills) {
            if (!pill.isShown || pill.width == 0 || pill.height == 0) continue
            var left = 0f
            var top = 0f
            var at: View? = pill
            while (at != null && at !== page) {
                val parent = at.parent as? View
                left += at.left - (parent?.scrollX ?: 0)
                top += at.top - (parent?.scrollY ?: 0)
                at = parent
            }
            if (at !== page) continue
            val w = pill.width.toFloat()
            val h = pill.height.toFloat()
            val r = min(w, h) / 2f
            val endY = top + h / 2f
            var farthest = 0f
            for (endX in floatArrayOf(left + r, left + w - r)) {
                val dx = endX - centerX
                val dy = endY - centerY
                farthest = max(farthest, sqrt(dx * dx + dy * dy) + r)
            }
            if (farthest > room) scale = min(scale, room / farthest)
        }
        if (kotlin.math.abs(page.scaleX - scale) < 0.004f) return
        page.pivotX = centerX
        page.pivotY = centerY
        page.scaleX = scale
        page.scaleY = scale
    }
}
