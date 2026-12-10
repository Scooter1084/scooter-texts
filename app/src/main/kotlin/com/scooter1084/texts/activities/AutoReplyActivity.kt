package com.scooter1084.texts.activities

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.DialogInterface.BUTTON_POSITIVE
import android.os.Bundle
import android.text.InputType
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.SimpleContactsHelper
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.helpers.AutoReply
import com.scooter1084.texts.helpers.AutoReplyException
import com.scooter1084.texts.helpers.PillUi
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** The "out of office" reply: on or off, what it says, when it runs, and who never gets it. */
class AutoReplyActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private val autoReply by lazy { AutoReply(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.auto_reply)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        val status = when {
            !autoReply.isOn -> getString(R.string.auto_reply_status_off)
            autoReply.isActiveAt() -> getString(R.string.auto_reply_status_on_now)
            else -> getString(R.string.auto_reply_status_waiting)
        }
        ui.toggle(
            parent = ui.card(holder, getString(R.string.auto_reply)),
            label = getString(R.string.auto_reply_switch),
            detail = status,
            isOn = autoReply.isOn,
            onText = getString(R.string.setting_on),
            offText = getString(R.string.setting_off),
        ) {
            autoReply.isOn = it
            build()
        }

        val messageCard = ui.card(holder, getString(R.string.auto_reply_message))
        ui.row(messageCard, autoReply.message, getString(R.string.tap_to_change)) {
            askText(R.string.auto_reply_message, autoReply.message, InputType.TYPE_TEXT_FLAG_MULTI_LINE) {
                autoReply.message = it
                build()
            }
        }

        val whenCard = ui.card(holder, getString(R.string.auto_reply_when))
        val modes = listOf(R.string.auto_reply_always, R.string.auto_reply_hours, R.string.auto_reply_dates)
        ui.choices(whenCard, modes.map { getString(it) }, autoReply.whenMode) {
            autoReply.whenMode = it
            build()
        }
        when (autoReply.whenMode) {
            AutoReply.WHEN_HOURS -> {
                ui.row(whenCard, getString(R.string.auto_reply_from), value = time(autoReply.startMinutes)) {
                    pickTime(autoReply.startMinutes) { autoReply.startMinutes = it }
                }
                ui.row(whenCard, getString(R.string.auto_reply_until), value = time(autoReply.endMinutes)) {
                    pickTime(autoReply.endMinutes) { autoReply.endMinutes = it }
                }
            }

            AutoReply.WHEN_DATES -> {
                ui.row(whenCard, getString(R.string.auto_reply_first_day), value = date(autoReply.fromDay)) {
                    pickDay(autoReply.fromDay) {
                        autoReply.fromDay = it
                        if (autoReply.untilDay < it) autoReply.untilDay = it
                    }
                }
                ui.row(whenCard, getString(R.string.auto_reply_last_day), value = date(autoReply.untilDay)) {
                    pickDay(autoReply.untilDay) {
                        autoReply.untilDay = it
                        if (autoReply.fromDay == 0L || autoReply.fromDay > it) autoReply.fromDay = it
                    }
                }
            }
        }

        ui.toggle(
            parent = ui.card(holder, getString(R.string.auto_reply_who)),
            label = getString(R.string.auto_reply_contacts_only),
            detail = getString(R.string.auto_reply_contacts_only_detail),
            isOn = autoReply.contactsOnly,
            onText = getString(R.string.setting_on),
            offText = getString(R.string.setting_off),
        ) {
            autoReply.contactsOnly = it
            build()
        }

        val peopleCard = ui.card(holder, getString(R.string.auto_reply_exceptions))
        val exceptions = autoReply.exceptions
        exceptions.forEach { person ->
            val name = person.name.ifEmpty { person.number }
            val detail = if (person.name.isEmpty()) null else person.number
            ui.row(peopleCard, name, detail, value = getString(R.string.remove_person)) {
                org.fossify.commons.dialogs.ConfirmationDialog(
                    activity = this,
                    message = getString(R.string.remove_person_confirm, name),
                    positive = org.fossify.commons.R.string.yes,
                    negative = org.fossify.commons.R.string.no,
                ) {
                    autoReply.exceptions = autoReply.exceptions.filterNot { AutoReply.sameNumber(it.number, person.number) }
                    build()
                }
            }
        }
        ui.row(peopleCard, getString(R.string.auto_reply_add_contacts), value = "+") { pickContacts() }
        ui.row(peopleCard, getString(R.string.auto_reply_add_number), value = "+") {
            askText(R.string.auto_reply_add_number, "", InputType.TYPE_CLASS_PHONE) { number ->
                autoReply.exceptions = autoReply.exceptions + AutoReplyException("", number)
                build()
            }
        }
        ui.note(holder, getString(R.string.auto_reply_note))
    }

    private fun time(minutes: Int): String {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minutes / MINUTES_IN_HOUR)
            set(Calendar.MINUTE, minutes % MINUTES_IN_HOUR)
        }
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(calendar.time)
    }

    private fun date(day: Long): String =
        if (day == 0L) getString(R.string.auto_reply_pick_day) else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(day))

    private fun pickTime(start: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(
            this,
            { _, hour, minute ->
                onPicked(hour * MINUTES_IN_HOUR + minute)
                build()
            },
            start / MINUTES_IN_HOUR,
            start % MINUTES_IN_HOUR,
            baseConfig.use24HourFormat,
        ).show()
    }

    private fun pickDay(start: Long, onPicked: (Long) -> Unit) {
        val calendar = Calendar.getInstance()
        if (start > 0) calendar.timeInMillis = start
        DatePickerDialog(
            this,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    clear()
                    set(year, month, day)
                }
                onPicked(picked.timeInMillis)
                build()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH),
        ).show()
    }

    /** Tick the people who should never get the automatic reply. */
    private fun pickContacts() {
        SimpleContactsHelper(this).getAvailableContacts(false) { contacts ->
            runOnUiThread {
                val people = contacts
                    .filter { it.phoneNumbers.isNotEmpty() }
                    .distinctBy { it.name }
                    .sortedBy { it.name.lowercase() }
                if (people.isEmpty()) {
                    toast(R.string.auto_reply_no_contacts)
                    return@runOnUiThread
                }
                val current = autoReply.exceptions
                val names = people.map { it.name }.toTypedArray()
                val ticked = BooleanArray(people.size) { index ->
                    people[index].phoneNumbers.any { number -> current.any { AutoReply.sameNumber(it.number, number.normalizedNumber) } }
                }
                getAlertDialogBuilder()
                    .setTitle(R.string.auto_reply_exceptions)
                    .setMultiChoiceItems(names, ticked) { _, index, isTicked -> ticked[index] = isTicked }
                    .setNegativeButton(org.fossify.commons.R.string.cancel, null)
                    .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                        val contactNumbers = people.flatMap { person -> person.phoneNumbers.map { it.normalizedNumber } }
                        // keep the numbers that were typed in by hand, replace the ones that came from contacts
                        val typed = current.filter { old -> contactNumbers.none { AutoReply.sameNumber(it, old.number) } }
                        val picked = people.filterIndexed { index, _ -> ticked[index] }.flatMap { person ->
                            person.phoneNumbers.map { AutoReplyException(person.name, it.normalizedNumber) }
                        }
                        autoReply.exceptions = typed + picked
                        build()
                    }
                    .show()
            }
        }
    }

    private fun askText(titleId: Int, start: String, type: Int, onText: (String) -> Unit) {
        val input = AppCompatEditText(this).apply {
            inputType = if (type == InputType.TYPE_CLASS_PHONE) type else InputType.TYPE_CLASS_TEXT or type or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(start)
            setSelection(text?.length ?: 0)
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(holder, this, titleId) { alertDialog ->
                    alertDialog.showKeyboard(input)
                    alertDialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        val text = input.text?.toString()?.trim().orEmpty()
                        if (text.isEmpty()) {
                            toast(org.fossify.commons.R.string.empty_name)
                            return@setOnClickListener
                        }
                        alertDialog.dismiss()
                        onText(text)
                    }
                }
            }
    }

    companion object {
        private const val MINUTES_IN_HOUR = 60
    }
}
