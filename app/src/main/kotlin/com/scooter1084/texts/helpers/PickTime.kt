package com.scooter1084.texts.helpers

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.widget.Toast
import com.scooter1084.texts.R
import java.util.Calendar

/**
 * "Pick a time…" for the Remind me choices: the phone's own calendar, then its clock. A time that
 * has already gone by is refused, so a reminder never fires straight away by mistake.
 * [cancelled] runs if either is closed without picking.
 */
object PickTime {
    fun ask(activity: Activity, picked: (Long) -> Unit, cancelled: () -> Unit = {}) {
        val start = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
        var done = false
        val date = DatePickerDialog(
            activity,
            { _, year, month, day ->
                done = true
                askTime(activity, year, month, day, start, picked, cancelled)
            },
            start.get(Calendar.YEAR), start.get(Calendar.MONTH), start.get(Calendar.DAY_OF_MONTH),
        )
        date.datePicker.minDate = System.currentTimeMillis() - 1000
        date.setOnDismissListener { if (!done) cancelled() }
        date.show()
    }

    private fun askTime(
        activity: Activity, year: Int, month: Int, day: Int, start: Calendar,
        picked: (Long) -> Unit, cancelled: () -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        var done = false
        val time = TimePickerDialog(
            activity,
            { _, hour, minute ->
                done = true
                val at = Calendar.getInstance().apply {
                    set(year, month, day, hour, minute, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (at <= System.currentTimeMillis()) {
                    Toast.makeText(activity, R.string.pick_time_in_future, Toast.LENGTH_LONG).show()
                    askTime(activity, year, month, day, start, picked, cancelled)
                } else {
                    picked(at)
                }
            },
            start.get(Calendar.HOUR_OF_DAY), start.get(Calendar.MINUTE), DateFormat.is24HourFormat(activity),
        )
        time.setOnDismissListener { if (!done) cancelled() }
        time.show()
    }
}
