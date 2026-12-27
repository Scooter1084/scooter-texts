package com.scooter1084.texts.dialogs

import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.PillUi

/**
 * Swiping a chat left to right: "Mom" with a big Mark as read pill, a Mark as unread pill and Cancel. Nothing
 * changes unless one of them is tapped. The one that changes the chat (read for an unread chat, unread for a read
 * one) is the filled pill.
 */
class ReadPromptDialog(activity: BaseSimpleActivity, name: String, isRead: Boolean, onChoose: (read: Boolean) -> Unit) {
    init {
        val ui = PillUi(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val holder = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP), dp(GAP_DP))
        }
        holder.addView(TextView(activity).apply {
            text = name
            setTextColor(activity.getProperTextColor())
            textSize = TITLE_SP
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        val read = ui.bigPill(activity.getString(R.string.mark_as_read), filled = !isRead)
        val unread = ui.bigPill(activity.getString(R.string.mark_as_unread), filled = isRead)
        val cancel = ui.bigPill(activity.getString(org.fossify.commons.R.string.cancel), filled = false)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        holder.addView(read, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(PADDING_DP) })
        holder.addView(unread, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(GAP_DP) })
        holder.addView(cancel, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(GAP_DP) })

        activity.getAlertDialogBuilder().apply {
            activity.setupDialogStuff(holder, this) { dialog ->
                read.setOnClickListener {
                    dialog.dismiss()
                    onChoose(true)
                }
                unread.setOnClickListener {
                    dialog.dismiss()
                    onChoose(false)
                }
                cancel.setOnClickListener { dialog.dismiss() }
            }
        }
    }

    companion object {
        private const val PADDING_DP = 24
        private const val GAP_DP = 12
        private const val TITLE_SP = 22f
    }
}
