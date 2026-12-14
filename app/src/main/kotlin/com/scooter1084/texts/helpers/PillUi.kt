package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import com.scooter1084.texts.R

/**
 * The app's friendly settings look: rounded cards, big tappable rows and pill-shaped choices.
 * Screens build themselves from these pieces so they all feel the same.
 */
class PillUi(private val context: Context) {
    private val density = context.resources.displayMetrics.density
    val primary = context.getProperPrimaryColor()
    val text = context.getProperTextColor()

    private fun dp(value: Int) = (value * density).toInt()

    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * density
        setColor(color)
        if (strokeColor != null) setStroke(dp(1).coerceAtLeast(1), strokeColor)
    }

    private fun pressable(shape: GradientDrawable) =
        RippleDrawable(ColorStateList.valueOf(text.adjustAlpha(RIPPLE_ALPHA)), shape, shape)

    /** A rounded card that groups related settings. Add rows to the returned layout. */
    fun card(parent: ViewGroup, title: String? = null): LinearLayout {
        if (title != null) {
            parent.addView(TextView(context).apply {
                this.text = title
                // a pale app colour would be hard to read as text: lean it toward the text colour
                setTextColor(ColorUtils.blendARGB(primary, this@PillUi.text, TITLE_TEXT_BLEND))
                textSize = TITLE_SP
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(CARD_PADDING_DP), dp(SECTION_GAP_DP), dp(CARD_PADDING_DP), dp(SMALL_GAP_DP))
            })
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(primary.adjustAlpha(CARD_ALPHA), CARD_RADIUS_DP)
            setPadding(dp(SMALL_GAP_DP), dp(SMALL_GAP_DP), dp(SMALL_GAP_DP), dp(SMALL_GAP_DP))
        }
        parent.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(SMALL_GAP_DP) })
        return card
    }

    /** A row with a label, an optional smaller line under it, and an optional value pill at the end. */
    fun row(
        parent: ViewGroup,
        label: String,
        detail: String? = null,
        value: String? = null,
        arrow: Boolean = true,
        onClick: (() -> Unit)? = null,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ROW_MIN_HEIGHT_DP)
            setPadding(dp(ROW_PADDING_DP), dp(SMALL_GAP_DP), dp(ROW_PADDING_DP), dp(SMALL_GAP_DP))
            if (onClick != null) {
                background = pressable(rounded(0, ROW_RADIUS_DP))
                setOnClickListener { onClick() }
            }
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = label
            setTextColor(this@PillUi.text)
            textSize = LABEL_SP
        })
        if (!detail.isNullOrEmpty()) {
            texts.addView(TextView(context).apply {
                text = detail
                setTextColor(this@PillUi.text.adjustAlpha(DETAIL_ALPHA))
                textSize = DETAIL_SP
            })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        val opensPage = onClick != null && arrow
        if (value != null && (opensPage || onClick == null)) {
            // a row that opens a page, or can't be tapped at all, shows its value as soft text,
            // so it never looks like an on/off switch
            row.addView(TextView(context).apply {
                text = value
                setTextColor(this@PillUi.text.adjustAlpha(DETAIL_ALPHA))
                textSize = DETAIL_SP
                // a long value (a ringtone name, say) never squeezes the label away
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = (context.resources.displayMetrics.widthPixels * VALUE_MAX_SHARE).toInt()
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(SMALL_GAP_DP) })
        } else if (value != null) {
            // a value is shown softly; only "On" is filled in, so an "Off" never looks switched on
            val isOn = value == context.getString(R.string.setting_on)
            row.addView(pill(value, selected = isOn, readAsChosen = false), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(SMALL_GAP_DP) })
        }
        if (opensPage) {
            // rows that open another page get an arrow, so they don't look like plain labels
            row.addView(TextView(context).apply {
                text = ARROW
                textSize = ARROW_SP
                setTextColor(this@PillUi.text.adjustAlpha(DETAIL_ALPHA))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(SMALL_GAP_DP) })
        }
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return row
    }

    /** A heading for the pills under it, so it doesn't look like a row that can be tapped. */
    fun caption(parent: ViewGroup, label: String, detail: String? = null): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ROW_PADDING_DP), dp(SMALL_GAP_DP + SMALL_GAP_DP), dp(ROW_PADDING_DP), 0)
        }
        box.addView(TextView(context).apply {
            text = label
            setTextColor(this@PillUi.text)
            textSize = LABEL_SP
            typeface = Typeface.DEFAULT_BOLD
        })
        if (!detail.isNullOrEmpty()) {
            box.addView(TextView(context).apply {
                text = detail
                setTextColor(this@PillUi.text.adjustAlpha(DETAIL_ALPHA))
                textSize = DETAIL_SP
            })
        }
        parent.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        return box
    }

    /** A big on/off pill: filled when on, outlined when off. */
    fun toggle(parent: ViewGroup, label: String, detail: String?, isOn: Boolean, onText: String, offText: String, onChange: (Boolean) -> Unit): View =
        row(parent, label, detail, arrow = false, onClick = { onChange(!isOn) }).also { row ->
            // read out (and findable) as "Label: On" or "Label: Off"
            row.contentDescription = listOfNotNull("$label: ${if (isOn) onText else offText}", detail).joinToString(". ")
            (row as LinearLayout).addView(
                pill(if (isOn) onText else offText, selected = isOn),
                LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(SMALL_GAP_DP) }
            )
        }

    /** A line of pills to pick one of. The chosen one is filled in. */
    fun choices(parent: ViewGroup, options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        // pills that do not fit on a line move down to the next one, measured against the room really
        // there (a pop-up card is narrower than the screen), so none is ever squeezed or cut off
        val lines = PillFlow(context, dp(SMALL_GAP_DP)).apply {
            setPadding(dp(ROW_PADDING_DP), dp(SMALL_GAP_DP), dp(ROW_PADDING_DP), 0)
        }
        options.forEachIndexed { index, option ->
            val chip = pill(option, selected = index == selected)
            chip.setOnClickListener { onPick(index) }
            lines.addView(chip, ViewGroup.LayoutParams(WRAP, WRAP))
        }
        parent.addView(lines, LinearLayout.LayoutParams(MATCH, WRAP))
        return lines
    }

    /** Lays pills out left to right, starting a new line when the next one would not fit. */
    private class PillFlow(context: Context, private val gap: Int) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxWidth = MeasureSpec.getSize(widthMeasureSpec)
            val room = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
            else maxWidth - paddingLeft - paddingRight
            var x = 0
            var y = 0
            var lineHeight = 0
            var widest = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                child.measure(MeasureSpec.makeMeasureSpec(room.coerceAtLeast(0), MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
                if (x > 0 && x + child.measuredWidth > room) {
                    x = 0
                    y += lineHeight + gap
                    lineHeight = 0
                }
                x += child.measuredWidth + gap
                widest = maxOf(widest, x - gap)
                lineHeight = maxOf(lineHeight, child.measuredHeight)
            }
            val height = y + lineHeight + gap + paddingTop + paddingBottom
            val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) maxWidth else widest + paddingLeft + paddingRight
            setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val room = r - l - paddingLeft - paddingRight
            var x = 0
            var y = 0
            var lineHeight = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                if (x > 0 && x + child.measuredWidth > room) {
                    x = 0
                    y += lineHeight + gap
                    lineHeight = 0
                }
                child.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + child.measuredWidth, paddingTop + y + child.measuredHeight)
                x += child.measuredWidth + gap
                lineHeight = maxOf(lineHeight, child.measuredHeight)
            }
        }
    }

    /** One pill. Filled with the app's colour when [selected], outlined otherwise. */
    fun pill(label: String, selected: Boolean, readAsChosen: Boolean = true): TextView = TextView(context).apply {
        text = label
        textSize = PILL_SP
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minHeight = dp(PILL_MIN_HEIGHT_DP)
        minWidth = dp(PILL_MIN_HEIGHT_DP)
        setPadding(dp(PILL_PADDING_DP), 0, dp(PILL_PADDING_DP), 0)
        isSelected = selected
        if (selected) {
            if (readAsChosen) contentDescription = context.getString(R.string.pill_chosen, label)
            setTextColor(primary.getContrastColor())
            background = pressable(rounded(primary, PILL_RADIUS_DP))
        } else {
            setTextColor(this@PillUi.text)
            background = pressable(rounded(0, PILL_RADIUS_DP, strokeColor = this@PillUi.text.adjustAlpha(OUTLINE_ALPHA)))
        }
    }

    /**
     * A row of round colour samples to tap, with a "More" pill at the end for any other colour.
     * The chosen colour has a thick ring. [names] are read out for each colour.
     */
    fun swatches(parent: ViewGroup, colors: List<Int>, names: List<String>, selected: Int?, moreLabel: String, onPick: (Int) -> Unit, onMore: () -> Unit): View {
        val lines = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ROW_PADDING_DP), dp(SMALL_GAP_DP), dp(ROW_PADDING_DP), 0)
        }
        val size = dp(SWATCH_DP)
        val gap = dp(SMALL_GAP_DP)
        val room = context.resources.displayMetrics.widthPixels - dp(SCREEN_SIDE_SPACE_DP)
        val perLine = (room / (size + gap)).coerceAtLeast(1)
        var line: LinearLayout? = null
        colors.forEachIndexed { index, color ->
            if (index % perLine == 0) {
                line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }.also {
                    lines.addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = gap })
                }
            }
            val chosen = selected != null && (selected or OPAQUE) == (color or OPAQUE)
            val dot = View(context).apply {
                background = pressable(GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(if (chosen) dp(SWATCH_RING_DP) else dp(1).coerceAtLeast(1), if (chosen) this@PillUi.text else this@PillUi.text.adjustAlpha(OUTLINE_ALPHA))
                })
                isSelected = chosen
                contentDescription = names.getOrElse(index) { "" }.let { if (chosen) context.getString(R.string.pill_chosen, it) else it }
                setOnClickListener { onPick(color) }
            }
            line?.addView(dot, LinearLayout.LayoutParams(size, size).apply { marginEnd = gap })
        }
        val more = pill(moreLabel, selected = false).apply { setOnClickListener { onMore() } }
        lines.addView(more, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = gap })
        parent.addView(lines, LinearLayout.LayoutParams(MATCH, WRAP))
        return lines
    }

    /** A large pill button for the main choices on a prompt. */
    fun bigPill(label: String, filled: Boolean): TextView = TextView(context).apply {
        text = label
        textSize = BIG_PILL_SP
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minHeight = dp(BIG_PILL_MIN_HEIGHT_DP)
        setPadding(dp(PILL_PADDING_DP), 0, dp(PILL_PADDING_DP), 0)
        if (filled) {
            setTextColor(primary.getContrastColor())
            background = pressable(rounded(primary, BIG_PILL_MIN_HEIGHT_DP / 2))
        } else {
            setTextColor(this@PillUi.text)
            background = pressable(rounded(0, BIG_PILL_MIN_HEIGHT_DP / 2, strokeColor = this@PillUi.text.adjustAlpha(OUTLINE_ALPHA)))
        }
    }

    /** A pill button on a line of its own, for a step like opening the phone's own settings. */
    fun button(parent: ViewGroup, label: String, onClick: () -> Unit): View {
        val box = FrameLayout(context).apply {
            setPadding(dp(ROW_PADDING_DP), dp(SMALL_GAP_DP), dp(ROW_PADDING_DP), dp(SMALL_GAP_DP))
        }
        val chip = pill(label, selected = false).apply { setOnClickListener { onClick() } }
        box.addView(chip, FrameLayout.LayoutParams(WRAP, WRAP))
        parent.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        return chip
    }

    /** A short explanation in smaller, softer text. */
    fun note(parent: ViewGroup, message: String): View = TextView(context).apply {
        text = message
        setTextColor(this@PillUi.text.adjustAlpha(DETAIL_ALPHA))
        textSize = DETAIL_SP
        setPadding(dp(CARD_PADDING_DP), dp(SMALL_GAP_DP), dp(CARD_PADDING_DP), dp(SMALL_GAP_DP))
    }.also { parent.addView(it, LinearLayout.LayoutParams(MATCH, WRAP)) }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val CARD_ALPHA = 0.10f
        private const val RIPPLE_ALPHA = 0.15f
        private const val DETAIL_ALPHA = 0.7f
        private const val OUTLINE_ALPHA = 0.4f
        private const val CARD_RADIUS_DP = 28
        private const val ROW_RADIUS_DP = 22
        private const val PILL_RADIUS_DP = 24
        private const val CARD_PADDING_DP = 20
        private const val ROW_PADDING_DP = 14
        private const val SECTION_GAP_DP = 18
        private const val SMALL_GAP_DP = 8
        private const val SCREEN_SIDE_SPACE_DP = 76
        private const val ROW_MIN_HEIGHT_DP = 60
        private const val PILL_MIN_HEIGHT_DP = 48
        private const val PILL_PADDING_DP = 18
        private const val TITLE_SP = 15f
        private const val TITLE_TEXT_BLEND = 0.4f
        private const val VALUE_MAX_SHARE = 0.4f
        private const val LABEL_SP = 17f
        private const val DETAIL_SP = 14f
        private const val PILL_SP = 15f
        private const val BIG_PILL_MIN_HEIGHT_DP = 64
        private const val BIG_PILL_SP = 20f
        private const val SWATCH_DP = 48
        private const val SWATCH_RING_DP = 4
        private const val OPAQUE = 0xFF000000.toInt()
        private const val ARROW = "›"
        private const val ARROW_SP = 24f
    }
}
