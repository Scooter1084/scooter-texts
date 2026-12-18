package com.scooter1084.texts.activities

import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.NotificationLooks
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.views.DrawPadView

/**
 * Draw your own status bar icon with a finger. A live preview shows it the way Android will:
 * small and in one colour. Save hands the drawing back to Chat look.
 */
class DrawIconActivity : PillScreenActivity() {
    override val screenTitle = R.string.draw_icon_title

    private lateinit var pad: DrawPadView
    private val previews = mutableListOf<ImageView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val match = LinearLayout.LayoutParams.MATCH_PARENT

        val drawCard = ui.card(holder, getString(R.string.draw_icon_card))
        ui.note(drawCard, getString(R.string.draw_icon_hint))
        pad = DrawPadView(this).apply {
            inkColor = getProperTextColor()
            padColor = getProperBackgroundColor()
            contentDescription = getString(R.string.draw_icon_pad)
            onChange = { updatePreview() }
        }
        drawCard.addView(pad, LinearLayout.LayoutParams(match, wrap).apply { setMargins(dp(PAD_SIDE_DP), dp(GAP_DP), dp(PAD_SIDE_DP), dp(GAP_DP)) })

        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER }
        listOf<Pair<Int, () -> Unit>>(R.string.undo to { pad.undo() }, R.string.draw_icon_clear to { pad.clear() }).forEach { (label, action) ->
            val button = ui.bigPill(getString(label), filled = false)
            button.setOnClickListener { action() }
            tools.addView(button, LinearLayout.LayoutParams(0, wrap, 1f).apply { setMargins(dp(GAP_DP), 0, dp(GAP_DP), dp(GAP_DP)) })
        }
        drawCard.addView(tools)

        // how it will look: tiny, on a light and on a dark status bar
        val previewCard = ui.card(holder, getString(R.string.draw_icon_preview))
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(GAP_DP), 0, dp(GAP_DP))
        }
        listOf(LIGHT_BAR to LIGHT_BAR_INK, DARK_BAR to DARK_BAR_INK).forEach { (back, ink) ->
            listOf(SMALL_PREVIEW_DP, BIG_PREVIEW_DP).forEach { size ->
                val image = ImageView(this).apply {
                    background = GradientDrawable().apply {
                        setColor(back)
                        cornerRadius = dp(GAP_DP).toFloat()
                    }
                    setPadding(dp(GAP_DP), dp(GAP_DP), dp(GAP_DP), dp(GAP_DP))
                    setColorFilter(ink)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                previews += image
                val side = dp(size + 2 * GAP_DP)
                row.addView(image, LinearLayout.LayoutParams(side, side).apply { setMargins(dp(GAP_DP), 0, dp(GAP_DP), 0) })
            }
        }
        previewCard.addView(row)

        val save = ui.bigPill(getString(R.string.draw_icon_save), filled = true)
        save.setOnClickListener { saveDrawing() }
        holder.addView(save, LinearLayout.LayoutParams(match, wrap).apply { setMargins(dp(PAD_SIDE_DP), dp(PAD_SIDE_DP), dp(PAD_SIDE_DP), dp(PAD_SIDE_DP)) })
    }

    private fun updatePreview() {
        val icon = if (pad.isEmpty) null else BitmapDrawable(resources, pad.toIcon(PREVIEW_PIXELS))
        previews.forEach { it.setImageDrawable(icon) }
    }

    private fun saveDrawing() {
        if (pad.isEmpty) {
            toast(R.string.draw_icon_empty)
            return
        }
        val threadId = intent.getLongExtra(EXTRA_THREAD_ID, 0L)
        val name = NotificationLooks(applicationContext).saveDrawing(threadId, pad.toIcon(NotificationLooks.STATUS_ICON_SIZE))
        if (name == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_DRAWING, name))
        finish()
    }

    companion object {
        const val EXTRA_THREAD_ID = "thread_id"
        const val EXTRA_DRAWING = "drawing"
        private const val PREVIEW_PIXELS = 96
        private const val PAD_SIDE_DP = 16
        private const val GAP_DP = 8
        private const val SMALL_PREVIEW_DP = 24
        private const val BIG_PREVIEW_DP = 40
        private const val LIGHT_BAR = 0xFFF2F2F2.toInt()
        private const val LIGHT_BAR_INK = 0xFF303030.toInt()
        private const val DARK_BAR = 0xFF202020.toInt()
        private const val DARK_BAR_INK = 0xFFFFFFFF.toInt()
    }
}
