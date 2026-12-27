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
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.PillUi

/** "Call Mom?" with one big Call pill and a Cancel pill. Nothing is dialled unless Call is tapped. */
class CallPromptDialog(activity: BaseSimpleActivity, name: String, number: String, onCall: () -> Unit) {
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
            text = activity.getString(R.string.call_question, name)
            setTextColor(textColor)
            textSize = TITLE_SP
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        if (number.isNotEmpty() && number != name) {
            holder.addView(TextView(activity).apply {
                text = number
                setTextColor(textColor.adjustAlpha(NUMBER_ALPHA))
                textSize = NUMBER_SP
                gravity = Gravity.CENTER
            })
        }
        val call = ui.bigPill(activity.getString(R.string.call_now), filled = true)
        val cancel = ui.bigPill(activity.getString(org.fossify.commons.R.string.cancel), filled = false)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        holder.addView(call, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(PADDING_DP) })
        holder.addView(cancel, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(GAP_DP) })

        activity.getAlertDialogBuilder().apply {
            activity.setupDialogStuff(holder, this) { dialog ->
                call.setOnClickListener {
                    dialog.dismiss()
                    onCall()
                }
                cancel.setOnClickListener { dialog.dismiss() }
            }
        }
    }

    companion object {
        private const val PADDING_DP = 24
        private const val GAP_DP = 12
        private const val TITLE_SP = 22f
        private const val NUMBER_SP = 15f
        private const val NUMBER_ALPHA = 0.7f
    }
}
