package com.scooter1084.texts.helpers

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.fossify.commons.extensions.getProperBackgroundColor

/** A rounded sheet that slides up from the bottom, built from the app's pill pieces. */
object PillSheet {
    /** Builds and shows a sheet. [build] fills the sheet's column and gets a way to close it. */
    fun show(activity: Activity, build: (box: LinearLayout, ui: PillUi, close: () -> Unit) -> Unit): BottomSheetDialog {
        val ui = PillUi(activity)
        val sheet = BottomSheetDialog(activity)
        val density = activity.resources.displayMetrics.density
        val radius = RADIUS_DP * density
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (PADDING_DP * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(activity.getProperBackgroundColor())
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
        }
        build(box, ui) { sheet.dismiss() }
        // a long sheet scrolls instead of running off the screen
        val scroller = androidx.core.widget.NestedScrollView(activity).apply {
            addView(box)
            background = box.background
            box.background = null
        }
        sheet.setContentView(scroller)
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        }
        sheet.show()
        return sheet
    }

    /** A sheet with a title and a list of rows to pick one from. The [selected] row is marked with a tick. */
    fun pickRow(activity: Activity, title: String?, labels: List<String>, selected: Int = -1, onPick: (Int) -> Unit) {
        show(activity) { box, ui, close ->
            val card = ui.card(box, title)
            labels.forEachIndexed { index, label ->
                ui.row(card, label, value = if (index == selected) TICK else null, arrow = false) {
                    close()
                    onPick(index)
                }
            }
        }
    }

    private const val TICK = "✓"

    /** Two big pills side by side, the main one filled in. */
    fun twoButtons(box: LinearLayout, ui: PillUi, main: String, other: String, onMain: () -> Unit, onOther: () -> Unit) {
        val density = box.resources.displayMetrics.density
        val gap = (GAP_DP * density).toInt()
        val row = LinearLayout(box.context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, gap, 0, 0)
        }
        val otherPill = ui.bigPill(other, filled = false).apply { setOnClickListener { onOther() } }
        val mainPill = ui.bigPill(main, filled = true).apply { setOnClickListener { onMain() } }
        row.addView(otherPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap })
        row.addView(mainPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private const val RADIUS_DP = 28
    private const val PADDING_DP = 20
    private const val GAP_DP = 12
}
