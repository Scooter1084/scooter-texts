package com.scooter1084.texts.helpers

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.CalendarContract
import android.text.Spannable
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.util.LruCache
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.NewConversationActivity
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Phone numbers, addresses, and days with times in a text can be tapped. A tap only opens a sheet that says what
 * was found; nothing happens until you pick: Call (opens the dialer) or Text, Open in Maps, or Add to calendar
 * (the calendar opens with it filled in, to check and save there).
 */
object TextActions {
    // what was found in each text, kept so scrolling stays smooth
    private val found = LruCache<String, List<TextFinds.Found>>(CACHE_SIZE)

    /** Underlines what can be tapped in a text view. Call after [LinkCheck.guardLinks]. */
    fun addTaps(view: TextView, activity: Activity, sentSeconds: Long, body: String) {
        val text = view.text as? Spannable ?: return
        if (body.isBlank() || text.toString() != body) return
        val key = "$sentSeconds:$body"
        val items = found.get(key) ?: run {
            val sent = LocalDateTime.ofInstant(Instant.ofEpochSecond(sentSeconds), ZoneId.systemDefault())
            (try {
                TextFinds.find(body, sent)
            } catch (_: Exception) {
                emptyList()
            }).also { found.put(key, it) }
        }
        if (items.isEmpty()) return
        // links Android already found stay as they are
        val taken = text.getSpans(0, text.length, ClickableSpan::class.java).map { text.getSpanStart(it) to text.getSpanEnd(it) }
        var added = false
        items.forEach { item ->
            if (item.end > text.length || taken.any { (start, end) -> item.start < end && start < item.end }) return@forEach
            text.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    LinkCheck.noteTap()
                    show(activity, item, body)
                }
            }, item.start, item.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            added = true
        }
        if (added && view.movementMethod !is LinkMovementMethod) view.movementMethod = LinkMovementMethod.getInstance()
    }

    private fun show(activity: Activity, item: TextFinds.Found, body: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        when (item.kind) {
            TextFinds.Kind.PHONE -> phone(activity, item.text)
            TextFinds.Kind.ADDRESS -> address(activity, item.text)
            TextFinds.Kind.WHEN -> calendar(activity, item, body)
        }
    }

    private fun phone(activity: Activity, number: String) {
        val digits = number.filter { it.isDigit() || it == '+' }
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(R.string.tap_phone_title))
            big(box, ui, number)
            PillSheet.twoButtons(
                box, ui,
                main = activity.getString(R.string.tap_phone_call),
                other = activity.getString(R.string.tap_phone_text),
                // the dialer opens with the number in it; the call starts only from there
                onMain = {
                    close()
                    open(activity, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")))
                },
                // a chat with that number opens here; nothing is sent
                onOther = {
                    close()
                    open(activity, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).setClass(activity, NewConversationActivity::class.java))
                },
            )
        }
    }

    private fun address(activity: Activity, place: String) {
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(R.string.tap_address_title))
            big(box, ui, place)
            PillSheet.twoButtons(
                box, ui,
                main = activity.getString(R.string.tap_address_open),
                other = activity.getString(org.fossify.commons.R.string.cancel),
                onMain = {
                    close()
                    open(activity, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))))
                },
                onOther = close,
            )
        }
    }

    private fun calendar(activity: Activity, item: TextFinds.Found, body: String) {
        val starts = item.starts ?: return
        val zone = ZoneId.systemDefault()
        val begin = starts.atZone(zone).toInstant().toEpochMilli()
        val end = (item.ends ?: starts.plusHours(1)).atZone(zone).toInstant().toEpochMilli()
        val shown = if (item.allDay) {
            activity.getString(R.string.tap_when_all_day, starts.format(DateTimeFormatter.ofPattern(DAY_PATTERN)))
        } else {
            starts.format(DateTimeFormatter.ofPattern(DAY_TIME_PATTERN))
        }
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(R.string.tap_when_title))
            big(box, ui, shown)
            ui.note(box, activity.getString(R.string.tap_when_note))
            PillSheet.twoButtons(
                box, ui,
                main = activity.getString(R.string.tap_when_add),
                other = activity.getString(org.fossify.commons.R.string.cancel),
                onMain = {
                    close()
                    val intent = Intent(Intent.ACTION_INSERT)
                        .setData(CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, item.allDay)
                        .putExtra(CalendarContract.Events.TITLE, body.trim().take(TITLE_LENGTH))
                        .putExtra(CalendarContract.Events.DESCRIPTION, body)
                    open(activity, intent)
                },
                onOther = close,
            )
        }
    }

    private fun big(box: LinearLayout, ui: PillUi, value: String) {
        val density = box.resources.displayMetrics.density
        val side = (SIDE_DP * density).toInt()
        box.addView(TextView(box.context).apply {
            text = value
            textSize = BIG_SP
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ui.text)
            setPadding(side, 0, side, 0)
            setTextIsSelectable(true)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun open(activity: Activity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            activity.toast(org.fossify.commons.R.string.no_app_found)
        } catch (_: SecurityException) {
            activity.toast(org.fossify.commons.R.string.unknown_error_occurred)
        }
    }

    private const val CACHE_SIZE = 300
    private const val TITLE_LENGTH = 80
    private const val BIG_SP = 24f
    private const val SIDE_DP = 20
    private const val DAY_PATTERN = "EEE, MMM d"
    private const val DAY_TIME_PATTERN = "EEE, MMM d 'at' h:mm a"
}
