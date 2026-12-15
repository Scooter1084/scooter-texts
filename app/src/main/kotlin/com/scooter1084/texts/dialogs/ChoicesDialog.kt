package com.scooter1084.texts.dialogs

import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import com.scooter1084.texts.helpers.PillUi

/**
 * A question with big pills to pick from (the first one filled) and Cancel. Nothing happens unless one is tapped.
 * With [showCancel] false it is just a message with its one pill (like OK).
 */
class ChoicesDialog(
    activity: BaseSimpleActivity,
    title: String,
    detail: String?,
    choices: List<String>,
    showCancel: Boolean = true,
    onPick: (Int) -> Unit,
) {
    init {
        val ui = PillUi(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val textColor = activity.getProperTextColor()

        val holder = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP), dp(GAP_DP))
        }
        holder.addView(TextView(activity).apply {
            text = title
            setTextColor(textColor)
            textSize = TITLE_SP
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        if (!detail.isNullOrBlank()) {
            holder.addView(TextView(activity).apply {
                text = detail
                setTextColor(textColor.adjustAlpha(DETAIL_ALPHA))
                textSize = DETAIL_SP
                gravity = Gravity.CENTER
                setPadding(0, dp(GAP_DP), 0, 0)
            })
        }
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val pills = choices.mapIndexed { index, label ->
            ui.bigPill(label, filled = index == 0).also {
                holder.addView(it, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(if (index == 0) PADDING_DP else GAP_DP) })
            }
        }
        val cancel = ui.bigPill(activity.getString(org.fossify.commons.R.string.cancel), filled = false)
        if (showCancel) holder.addView(cancel, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(GAP_DP) })

        activity.getAlertDialogBuilder().apply {
            activity.setupDialogStuff(holder, this) { dialog ->
                pills.forEachIndexed { index, pill ->
                    pill.setOnClickListener {
                        dialog.dismiss()
                        onPick(index)
                    }
                }
                cancel.setOnClickListener { dialog.dismiss() }
            }
        }
    }

    companion object {
        private const val PADDING_DP = 24
        private const val GAP_DP = 12
        private const val TITLE_SP = 22f
        private const val DETAIL_SP = 15f
        private const val DETAIL_ALPHA = 0.75f
    }
}
