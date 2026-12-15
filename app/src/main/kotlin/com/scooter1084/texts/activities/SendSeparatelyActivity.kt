package com.scooter1084.texts.activities

import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.InputType
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.dialogs.ChoicesDialog
import com.scooter1084.texts.extensions.draftsDB
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.sendMessageForOutcome
import com.scooter1084.texts.models.Draft

/**
 * Text several people, each on their own (from the new-chat screen): the same words go to each person as their own
 * plain text, so their replies come back to each person's own chat, never a group. Nothing goes until a last
 * question naming everyone is answered with "Send". Someone it couldn't go to keeps the words as a draft in their
 * chat, and the user is told who.
 */
class SendSeparatelyActivity : PillScreenActivity() {
    override val screenTitle = R.string.send_separately_title

    /** Who gets it: name, then number. */
    private val people = ArrayList<Pair<String, String>>()
    private var sending = false

    private val box by lazy {
        AppCompatEditText(this).apply {
            hint = getString(R.string.send_separately_hint)
            setTextColor(getProperTextColor())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
        }
    }

    private val pickPerson = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@registerForActivityResult
        ensureBackgroundThread {
            val picked = try {
                contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
                    if (it.moveToFirst()) (it.getString(0).orEmpty()) to (it.getString(1).orEmpty()) else null
                }
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (picked == null || picked.second.isBlank()) {
                    toast(R.string.send_separately_no_number)
                } else {
                    addPerson(picked.first.ifBlank { picked.second }, picked.second)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    private fun addPerson(name: String, number: String) {
        val digits = sameNumber(number)
        when {
            people.any { sameNumber(it.second) == digits } -> toast(R.string.send_separately_already)
            people.size >= MOST_PEOPLE -> toast(getString(R.string.send_separately_too_many, MOST_PEOPLE))
            else -> {
                people += name to number
                build()
            }
        }
    }

    /** The number's last 10 digits, so "+1 (555) 010-0123" and "5550100123" are the same person. */
    private fun sameNumber(number: String) = number.filter { it.isDigit() }.takeLast(SAME_NUMBER_DIGITS)

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        ui.note(holder, getString(R.string.send_separately_note))

        val who = ui.card(holder, getString(R.string.send_separately_who))
        people.toList().forEachIndexed { index, (name, number) ->
            ui.row(who, name, number.takeIf { it != name }, getString(R.string.send_separately_remove), arrow = false) {
                if (!sending && index < people.size) {
                    people.removeAt(index)
                    build()
                }
            }
        }
        ui.button(who, getString(R.string.send_separately_add)) {
            if (!sending) {
                try {
                    pickPerson.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
                } catch (_: Exception) {
                    toast(R.string.send_separately_no_contacts_app)
                }
            }
        }
        // someone not in the contacts
        ui.button(who, getString(R.string.send_separately_type_number)) { if (!sending) askNumber() }

        val words = ui.card(holder, getString(R.string.send_separately_words))
        (box.parent as? ViewGroup)?.removeView(box)
        words.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val label = when {
            sending -> getString(R.string.send_separately_sending)
            people.isEmpty() -> getString(R.string.send_separately_send_nobody)
            else -> resources.getQuantityString(R.plurals.send_separately_send, people.size, people.size)
        }
        val send = ui.bigPill(label, filled = people.isNotEmpty() && !sending)
        val margin = (resources.displayMetrics.density * SEND_MARGIN_DP).toInt()
        holder.addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = margin
            bottomMargin = margin
        })
        send.setOnClickListener { confirm() }
    }

    private fun askNumber() {
        val input = AppCompatEditText(this).apply {
            hint = getString(R.string.send_separately_number_hint)
            inputType = InputType.TYPE_CLASS_PHONE
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(R.string.send_separately_add_number) { _, _ ->
                val number = input.text?.toString()?.trim().orEmpty()
                if (number.count { it.isDigit() } < MIN_DIGITS) {
                    toast(R.string.send_separately_bad_number)
                    return@setPositiveButton
                }
                // the contact's name when the number is in the contacts
                ensureBackgroundThread {
                    val name = try {
                        getNameFromAddress(number)
                    } catch (_: Exception) {
                        number
                    }
                    runOnUiThread { if (!isDestroyed) addPerson(name.ifBlank { number }, number) }
                }
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(holder, this, R.string.send_separately_type_number) { dialog -> dialog.showKeyboard(input) }
            }
    }

    /** The last question: everyone it goes to, by name. Only "Send" there sends. */
    private fun confirm() {
        if (sending) return
        val text = box.text?.toString()?.trim().orEmpty()
        when {
            people.isEmpty() -> toast(R.string.send_separately_send_nobody)
            text.isEmpty() -> toast(R.string.send_separately_no_words)
            else -> {
                hideKeyboard()
                val names = people.joinToString(", ") { it.first }
                ChoicesDialog(
                    this,
                    resources.getQuantityString(R.plurals.send_separately_confirm_title, people.size, people.size),
                    getString(R.string.send_separately_confirm_detail, names),
                    listOf(resources.getQuantityString(R.plurals.send_separately_yes_send, people.size, people.size)),
                ) { send(text, people.toList()) }
            }
        }
    }

    private fun send(text: String, to: List<Pair<String, String>>) {
        if (sending) return
        sending = true
        build()
        ensureBackgroundThread {
            val notSent = ArrayList<String>()
            to.forEachIndexed { index, (name, number) ->
                // one at a time, a moment apart, so the phone company never takes them for a flood
                if (index > 0) Thread.sleep(BETWEEN_MILLIS)
                val outcome = try {
                    sendMessageForOutcome(text, listOf(number), subId = null, attachments = emptyList(), showErrors = false)
                } catch (_: Throwable) {
                    SendOutcome.FAILED
                }
                if (outcome != SendOutcome.HANDED_OFF) {
                    notSent += name
                    keepAsDraft(number, text)
                }
            }
            refreshMessages()
            refreshConversations()
            runOnUiThread {
                sending = false
                if (notSent.isEmpty()) {
                    toast(resources.getQuantityString(R.plurals.send_separately_sent, to.size, to.size))
                    finish()
                } else {
                    // the ones that went come off the list; the rest stay, to try again
                    people.removeAll { person -> person.first !in notSent }
                    build()
                    ChoicesDialog(
                        this,
                        getString(R.string.send_separately_some_failed, to.size - notSent.size, to.size),
                        getString(R.string.send_separately_some_failed_detail, notSent.joinToString(", ")),
                        listOf(getString(org.fossify.commons.R.string.ok)),
                        showCancel = false,
                    ) {}
                }
            }
        }
    }

    /** The words wait as a draft in that person's chat, unless the chat already has a draft of its own. */
    private fun keepAsDraft(number: String, text: String) {
        try {
            val threadId = getThreadId(number)
            if (threadId == 0L) return
            if (draftsDB.getDraftById(threadId)?.body.isNullOrBlank()) {
                draftsDB.insertOrUpdate(Draft(threadId = threadId, body = text, date = System.currentTimeMillis()))
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        /** The most people at once: past about 30 texts in a row, Android itself stops and asks. */
        private const val MOST_PEOPLE = 25
        private const val SAME_NUMBER_DIGITS = 10
        private const val MIN_DIGITS = 3
        private const val BETWEEN_MILLIS = 600L
        private const val SEND_MARGIN_DP = 16
    }
}
