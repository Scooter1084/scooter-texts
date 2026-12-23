package com.scooter1084.texts.helpers

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.style.ClickableSpan
import android.text.Spannable
import android.text.style.URLSpan
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R

/**
 * "Show the real link first": tapping a link in a text never opens it straight away. A sheet shows where the
 * link really goes, in big letters, with anything worth knowing about it, and only "Open" opens it.
 */
object LinkCheck {
    /** Swaps the plain links Android made in a text view for ones that ask first. Call after setting the text. */
    fun guardLinks(view: TextView, activity: Activity) {
        val text = view.text as? Spannable ?: return
        text.getSpans(0, text.length, URLSpan::class.java).forEach { span ->
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val flags = text.getSpanFlags(span)
            val url = span.url
            text.removeSpan(span)
            text.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    lastLinkTap = android.os.SystemClock.uptimeMillis()
                    show(activity, url)
                }
            }, start, end, flags)
        }
    }

    private var lastLinkTap = 0L

    /** A tap on something in a text (a link, a phone number, a day and time): the bubble's own tap stays quiet. */
    fun noteTap() {
        lastLinkTap = android.os.SystemClock.uptimeMillis()
    }

    /** True right after a link was tapped, so the bubble's own tap (which Android also fires) can stay quiet. */
    fun linkJustTapped() = android.os.SystemClock.uptimeMillis() - lastLinkTap < LINK_TAP_MILLIS

    private const val LINK_TAP_MILLIS = 600L

    /** Shows the sheet for one link. */
    fun show(activity: Activity, url: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val isEmail = url.startsWith("mailto:", ignoreCase = true)
        val shown = if (isEmail) url.substringAfter(':') else ScamCheck.hostOf(url) ?: url
        val reasons = if (isEmail) emptyList() else ScamCheck.linkReasons(url)
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(if (isEmail) R.string.link_check_email_title else R.string.link_check_title))
            val density = activity.resources.displayMetrics.density
            val side = (SIDE_DP * density).toInt()
            box.addView(TextView(activity).apply {
                text = shown
                textSize = HOST_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(ui.text)
                setPadding(side, 0, side, 0)
                contentDescription = activity.getString(R.string.link_check_goes_to, shown)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            if (!isEmail && url != shown) {
                box.addView(TextView(activity).apply {
                    text = url
                    textSize = FULL_SP
                    typeface = Typeface.MONOSPACE
                    setTextColor(ui.text)
                    alpha = FULL_ALPHA
                    setPadding(side, (GAP_DP * density).toInt(), side, 0)
                    setTextIsSelectable(true)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            if (reasons.isNotEmpty()) {
                ui.note(box, activity.getString(R.string.link_check_careful) + "\n" + ScamCheck.reasonsText(activity, reasons))
            }
            PillSheet.twoButtons(
                box, ui,
                main = activity.getString(R.string.link_check_open),
                other = activity.getString(org.fossify.commons.R.string.cancel),
                onMain = {
                    close()
                    open(activity, url)
                },
                onOther = close,
            )
        }
    }

    private fun open(activity: Activity, url: String) {
        val uri = Uri.parse(if (url.contains(':')) url else "https://$url")
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            activity.toast(org.fossify.commons.R.string.no_app_found)
        } catch (_: SecurityException) {
            activity.toast(org.fossify.commons.R.string.unknown_error_occurred)
        }
    }

    private const val HOST_SP = 26f
    private const val FULL_SP = 13f
    private const val FULL_ALPHA = 0.7f
    private const val SIDE_DP = 20
    private const val GAP_DP = 6
}
