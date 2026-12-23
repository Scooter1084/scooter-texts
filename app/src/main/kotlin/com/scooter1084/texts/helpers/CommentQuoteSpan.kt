package com.scooter1084.texts.helpers

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LineBackgroundSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/**
 * Draws a comment's quote line (see [Comments]) as a small tinted box at the top of its bubble, in smaller, softer
 * letters, and makes it tappable. The words stay exactly as sent; only how they look changes.
 */
class CommentQuoteSpan(
    private val color: Int,
    private val end: Int,
    private val padPx: Float,
    /** The quote's letters are drawn this much smaller than the paint given here measures them. */
    private val sizeScale: Float,
) : LineBackgroundSpan {
    private val rect = RectF()

    override fun drawBackground(
        canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, lineEnd: Int, lineNumber: Int,
    ) {
        if (start >= end) return
        val upTo = minOf(lineEnd, end)
        val width = paint.measureText(text, start, upTo) * sizeScale
        val before = paint.color
        paint.color = color
        rect.set(left - padPx, top.toFloat(), left + width + padPx, bottom.toFloat())
        canvas.drawRoundRect(rect, padPx * 2, padPx * 2, paint)
        paint.color = before
    }

    companion object {
        private const val BOX_ALPHA = 0.16f
        private const val WORDS_ALPHA = 0.8f
        private const val WORDS_SIZE = 0.85f
        private const val PAD_DP = 4f

        /**
         * Styles the quote line at the top of [view]'s text when the text is a comment. [textColor] is the bubble's
         * own text colour; [onTap] runs when the quote is tapped.
         */
        fun apply(view: TextView, textColor: Int, onTap: () -> Unit): Boolean {
            val text = view.text as? Spannable ?: return false
            val parsed = Comments.parse(text.toString()) ?: return false
            val end = parsed.quoteLine.length
            val pad = PAD_DP * view.resources.displayMetrics.density
            val box = ColorUtils.setAlphaComponent(textColor, (BOX_ALPHA * 255).toInt())
            val words = ColorUtils.setAlphaComponent(textColor, (WORDS_ALPHA * 255).toInt())
            text.setSpan(CommentQuoteSpan(box, end, pad, WORDS_SIZE), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(RelativeSizeSpan(WORDS_SIZE), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(words), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    LinkCheck.noteTap()
                    onTap()
                }

                override fun updateDrawState(ds: TextPaint) {
                    // looks like the quote, not like a link
                    ds.isUnderlineText = false
                }
            }, 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (view.movementMethod !is LinkMovementMethod) view.movementMethod = LinkMovementMethod.getInstance()
            return true
        }
    }
}
