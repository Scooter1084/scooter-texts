package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor

/**
 * Sideways swipes on the chat list. A coloured pill with the action's name shows behind the row
 * as it moves. Past the threshold, letting go runs the action and the row slides back.
 */
class ChatSwipeCallback(
    private val context: Context,
    private val swipes: ChatSwipes,
    private val canSwipe: () -> Boolean,
    /** The word to show for this chat and action, or null when this chat cannot do it. */
    private val labelFor: (position: Int, action: Int) -> String?,
    private val onSwipe: (position: Int, action: Int) -> Unit,
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
    private val density = context.resources.displayMetrics.density
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = LABEL_SP * context.resources.displayMetrics.scaledDensity
    }
    private val pill = RectF()

    private fun actionFor(direction: Int) = if (direction == ItemTouchHelper.RIGHT) swipes.leftToRight else swipes.rightToLeft

    override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
        if (!canSwipe()) return 0
        val position = viewHolder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return 0
        var dirs = 0
        for (direction in intArrayOf(ItemTouchHelper.LEFT, ItemTouchHelper.RIGHT)) {
            val action = actionFor(direction)
            if (action != ChatSwipes.NONE && labelFor(position, action) != null) dirs = dirs or direction
        }
        return dirs
    }

    override fun onMove(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder) = SWIPE_THRESHOLD

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        val position = viewHolder.bindingAdapterPosition
        if (position != RecyclerView.NO_POSITION) onSwipe(position, actionFor(direction))
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean,
    ) {
        val position = viewHolder.bindingAdapterPosition
        val direction = if (dX > 0) ItemTouchHelper.RIGHT else ItemTouchHelper.LEFT
        val label = if (dX == 0f || position == RecyclerView.NO_POSITION) null else labelFor(position, actionFor(direction))
        if (label != null) {
            val item = viewHolder.itemView
            val inset = INSET_DP * density
            // the pill behind a swiped chat is in the app colour he picked
            val pillColor = context.getProperPrimaryColor()
            pillPaint.color = pillColor
            textPaint.color = pillColor.getContrastColor()
            pill.set(item.left + inset, item.top + inset, item.right - inset, item.bottom - inset)

            c.save()
            // only the part of the pill the row has uncovered is drawn
            if (dX > 0) {
                c.clipRect(item.left.toFloat(), item.top.toFloat(), item.left + dX, item.bottom.toFloat())
            } else {
                c.clipRect(item.right + dX, item.top.toFloat(), item.right.toFloat(), item.bottom.toFloat())
            }
            val radius = pill.height() / 2
            c.drawRoundRect(pill, radius, radius, pillPaint)
            val textY = pill.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
            val padding = LABEL_PADDING_DP * density
            val textX = if (dX > 0) pill.left + padding else pill.right - padding - textPaint.measureText(label)
            c.drawText(label, textX, textY, textPaint)
            c.restore()
        }
        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
    }

    companion object {
        private const val SWIPE_THRESHOLD = 0.4f
        private const val INSET_DP = 6
        private const val LABEL_PADDING_DP = 28
        private const val LABEL_SP = 17f
    }
}
