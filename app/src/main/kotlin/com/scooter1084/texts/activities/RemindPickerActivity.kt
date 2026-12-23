package com.scooter1084.texts.activities

import android.content.Context
import android.content.Intent
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.PickTime
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.QuietChats
import com.scooter1084.texts.helpers.Reminders
import com.scooter1084.texts.helpers.THREAD_ID

/**
 * The "Remind me" button on a text's notification: a small pop-up to pick when. The notification
 * goes away and comes back as a reminder then. The text stays unread, and opening the chat before
 * then cancels the reminder.
 */
class RemindPickerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        if (threadId == 0L) {
            finish()
            return
        }
        val who = intent.getStringExtra(WHO).orEmpty()
        val body = intent.getStringExtra(BODY).orEmpty()
        // which text, so it can come back as if it just came in
        val messageId = intent.getLongExtra(MESSAGE_ID, 0L)
        val isMms = intent.getBooleanExtra(IS_MMS, false)
        val address = intent.getStringExtra(ADDRESS).orEmpty()
        val groupLabel = intent.getStringExtra(GROUP_LABEL).orEmpty()
        val now = System.currentTimeMillis()
        val times = MINUTES.map { minutes ->
            val name = if (minutes < MINUTES_IN_HOUR) getString(R.string.remind_in_minutes, minutes) else getString(R.string.remind_in_1_hour)
            name to now + minutes * MILLIS_IN_MINUTE
        }.toMutableList()
        // "Tonight" (8 PM) only while there's still a good part of the day left
        if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < LAST_HOUR_FOR_TONIGHT) {
            times += getString(R.string.remind_tonight) to QuietChats.tonight()
        }
        times += getString(R.string.remind_tomorrow_morning) to QuietChats.tomorrowMorning()
        val names = times.map { it.first } + getString(R.string.remind_pick_time)
        // a small rounded card in the middle of the screen
        val density = resources.displayMetrics.density
        val ui = PillUi(this)
        val dialog = Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (CARD_PADDING_DP * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(getProperBackgroundColor())
                cornerRadius = CARD_RADIUS_DP * density
            }
        }
        ui.note(box, getString(R.string.remind_me_when))
        var picked = false // a fast double tap sets only one reminder
        var pickingOwnTime = false
        fun remindAt(at: Long) {
            notificationManager.cancel(threadId.hashCode())
            Reminders(applicationContext).add(threadId, who, body, at, fromNotification = true, messageId, isMms, address, groupLabel)
            toast(R.string.reminder_set)
        }
        ui.choices(box, names, -1) { index ->
            if (picked) return@choices
            picked = true
            if (index == times.size) {
                // "Pick a time…": the calendar and clock take over; the notification stays until a time is picked
                pickingOwnTime = true
                dialog.dismiss()
                PickTime.ask(this, picked = { at ->
                    remindAt(at)
                    finish()
                }, cancelled = { finish() })
                return@choices
            }
            remindAt(times[index].second)
            dialog.dismiss()
        }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            val side = (CARD_SIDE_DP * density).toInt()
            setLayout(resources.displayMetrics.widthPixels - 2 * side, WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnDismissListener { if (!pickingOwnTime) finish() }
        dialog.show()
    }

    companion object {
        const val WHO = "who"
        const val BODY = "body"
        private val MINUTES = listOf(5, 20, 30, 60)
        private const val MINUTES_IN_HOUR = 60
        private const val LAST_HOUR_FOR_TONIGHT = 19
        private const val MILLIS_IN_MINUTE = 60_000L
        private const val CARD_PADDING_DP = 20
        private const val CARD_RADIUS_DP = 28
        private const val CARD_SIDE_DP = 24

        private const val MESSAGE_ID = "remind_message_id"
        private const val IS_MMS = "remind_is_mms"
        private const val ADDRESS = "remind_address"
        private const val GROUP_LABEL = "remind_group_label"

        fun intent(
            context: Context,
            threadId: Long,
            who: String,
            body: String,
            messageId: Long = 0L,
            isMms: Boolean = false,
            address: String = "",
            groupLabel: String? = null,
        ) =
            Intent(context, RemindPickerActivity::class.java)
                .putExtra(THREAD_ID, threadId)
                .putExtra(WHO, who)
                .putExtra(BODY, body)
                .putExtra(MESSAGE_ID, messageId)
                .putExtra(IS_MMS, isMms)
                .putExtra(ADDRESS, address)
                .putExtra(GROUP_LABEL, groupLabel.orEmpty())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
    }
}
