package com.scooter1084.texts.helpers

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import androidx.core.graphics.ColorUtils
import com.scooter1084.texts.databinding.ItemConversationBinding

/**
 * Paints one chat row (the chat list's item) in the chat's own look: its card, the colors and shadow of its
 * words, the name's style, the ring around the round picture and the row's size. The chat list and the Customize
 * preview both use it, so the preview looks exactly like the row. Rows are reused while scrolling, so every
 * part is set each time, also back to the usual.
 */
class RowLookPainter(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val usualImageSize = context.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.list_icon_size_medium)
    private val usualMinHeight = context.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.two_line_list_item_min_height)

    /** The colors a row was painted in, for the bits the caller colors itself (the draft mark, the pin). */
    class Painted(val name: Int, val words: Int, val ownColors: Boolean)

    /**
     * [picture] is the row's picture, already left out for a locked chat. [style] is the usual text style (bold
     * for unread). [plainCard] makes the usual card, for a chat with no color, pattern or picture.
     */
    fun paint(
        row: ItemConversationBinding,
        look: RowLook,
        picture: Bitmap?,
        unread: Boolean,
        background: Int,
        usualText: Int,
        primary: Int,
        fontSize: Float,
        typeface: Typeface,
        style: Int,
        plainCard: () -> Drawable,
    ): Painted {
        val ownColor = look.color
        val fills = when {
            picture != null -> emptyList()
            ownColor != null -> listOfNotNull(
                RowColors.fill(background, ownColor, unread),
                look.color2?.let { RowColors.fill(background, it, unread) },
            )
            look.pattern != null -> listOf(RowColors.mix(background, primary, PLAIN_TINT + if (unread) UNREAD_EXTRA else 0f))
            else -> emptyList()
        }
        val words = when {
            picture != null -> Color.WHITE
            fills.isNotEmpty() -> RowColors.words(fills, usualText)
            else -> usualText
        }
        val name = when {
            picture != null -> Color.WHITE
            fills.isNotEmpty() && ownColor != null -> RowColors.name(fills, ownColor)
            else -> words
        }

        val corner = CARD_CORNER_DP * density
        row.root.background = when {
            picture != null -> {
                val dim = look.dim ?: RowLooks.DEFAULT_DIM
                val states = StateListDrawable().apply {
                    addState(
                        intArrayOf(android.R.attr.state_selected),
                        RowPictureDrawable(picture, corner, maxOf(dim, SELECTED_DIM), SELECTED_STROKE_DP * density, primary),
                    )
                    addState(intArrayOf(), RowPictureDrawable(picture, corner, dim, if (unread) UNREAD_STROKE_DP * density else 0f, primary))
                }
                RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(Color.WHITE, RIPPLE_ALPHA)), states, mask(corner))
            }

            fills.isNotEmpty() -> {
                val patternColor = ColorUtils.setAlphaComponent(name, PATTERN_ALPHA)
                val states = StateListDrawable().apply {
                    addState(
                        intArrayOf(android.R.attr.state_selected),
                        RowCardDrawable(fills, look.pattern, patternColor, corner, SELECTED_STROKE_DP * density, words, density),
                    )
                    addState(
                        intArrayOf(),
                        RowCardDrawable(fills, look.pattern, patternColor, corner, if (unread) UNREAD_STROKE_DP * density else 0f, name, density),
                    )
                }
                RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(words, RIPPLE_ALPHA)), states, mask(corner))
            }

            else -> plainCard()
        }

        // the words: the name in its own font, size and weight if picked
        val nameStyle = if (look.nameBold) boldOf(style) else style
        row.conversationAddress.setTypeface(fontFor(look.nameFont) ?: typeface, nameStyle)
        row.conversationBodyShort.setTypeface(typeface, style)
        row.conversationDate.setTypeface(typeface, style)
        val bigRow = if (look.big) BIG_ROW_TEXT else 1f
        row.conversationAddress.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * NAME_SIZE * bigRow * if (look.nameBig) BIGGER_NAME else 1f)
        row.conversationBodyShort.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * WORDS_SIZE * bigRow)
        row.conversationDate.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * DATE_SIZE)
        row.conversationAddress.setTextColor(name)
        row.conversationBodyShort.setTextColor(words)
        row.conversationDate.setTextColor(words)
        // on a picture, a soft shadow keeps the words clear
        val shadow = if (picture != null) SHADOW_DP * density else 0f
        listOf(row.conversationAddress, row.conversationBodyShort, row.conversationDate, row.draftIndicator).forEach {
            it.setShadowLayer(shadow, 0f, if (picture != null) 1f else 0f, if (picture != null) Color.BLACK else Color.TRANSPARENT)
        }

        // a ring around the round picture
        val ring = look.ringColor
        if (ring != null) {
            val gap = (RING_GAP_DP * density).toInt()
            row.conversationImage.setPadding(gap, gap, gap, gap)
            row.conversationImage.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke((RING_DP * density).toInt().coerceAtLeast(1), ring)
            }
        } else {
            row.conversationImage.setPadding(0, 0, 0, 0)
            row.conversationImage.background = null
        }

        // a big card: a taller row, a bigger round picture and two lines of the newest text
        val size = if (look.big) (BIG_PICTURE_DP * density).toInt() else usualImageSize
        val params = row.conversationImage.layoutParams
        if (params.width != size || params.height != size) {
            params.width = size
            params.height = size
            row.conversationImage.layoutParams = params
        }
        val lines = if (look.big) 2 else 1
        if (row.conversationBodyShort.maxLines != lines) row.conversationBodyShort.maxLines = lines
        val minHeight = if (look.big) (BIG_MIN_HEIGHT_DP * density).toInt() else usualMinHeight
        if (row.root.minHeight != minHeight) row.root.minHeight = minHeight

        return Painted(name, words, picture != null || fills.isNotEmpty())
    }

    private fun mask(corner: Float) = GradientDrawable().apply {
        cornerRadius = corner
        setColor(Color.BLACK)
    }

    companion object {
        const val FONT_SERIF = "serif"
        const val FONT_MONO = "mono"
        const val FONT_HANDWRITING = "handwriting"
        const val FONT_CASUAL = "casual"
        const val FONT_NARROW = "narrow"
        val FONTS = listOf(FONT_SERIF, FONT_MONO, FONT_HANDWRITING, FONT_CASUAL, FONT_NARROW)

        private val fonts = HashMap<String, Typeface>()

        /** The typeface for a name font picked in Customize (null: the app's usual one). */
        fun fontFor(key: String?): Typeface? {
            if (key == null) return null
            fonts[key]?.let { return it }
            val face = when (key) {
                FONT_SERIF -> Typeface.SERIF
                FONT_MONO -> Typeface.MONOSPACE
                FONT_HANDWRITING -> Typeface.create("cursive", Typeface.NORMAL)
                FONT_CASUAL -> Typeface.create("casual", Typeface.NORMAL)
                FONT_NARROW -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
                else -> return null
            }
            fonts[key] = face
            return face
        }

        private fun boldOf(style: Int) = if ((style and Typeface.ITALIC) != 0) Typeface.BOLD_ITALIC else Typeface.BOLD

        private const val CARD_CORNER_DP = 22f
        private const val PLAIN_TINT = 0.14f
        private const val UNREAD_EXTRA = 0.08f
        private const val UNREAD_STROKE_DP = 2f
        private const val SELECTED_STROKE_DP = 4f
        private const val SELECTED_DIM = 0xB4
        private const val RIPPLE_ALPHA = 0x40
        private const val PATTERN_ALPHA = 0x30
        private const val SHADOW_DP = 2f
        private const val NAME_SIZE = 1.2f
        private const val WORDS_SIZE = 0.9f
        private const val DATE_SIZE = 0.8f
        private const val BIGGER_NAME = 1.2f
        private const val BIG_ROW_TEXT = 1.1f
        private const val RING_DP = 2.5f
        private const val RING_GAP_DP = 3.5f
        private const val BIG_PICTURE_DP = 64f
        private const val BIG_MIN_HEIGHT_DP = 92f
    }
}
