package com.scooter1084.texts.activities

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.content.IntentCompat
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.Nicknames
import com.scooter1084.texts.helpers.PersonSounds
import com.scooter1084.texts.helpers.PillSheet

/**
 * The chat menu's tools for one person: a nickname (shown only in Scooter Texts) and the chat's own
 * notification sound and buzz. The chat screen says how to find the chat and what to do once a nickname is saved.
 */
class ChatPersonSheets(
    private val activity: Activity,
    private val threadId: () -> Long,
    private val chatTitle: () -> String,
    private val onNicknameSaved: (number: String, name: String?) -> Unit,
) {
    private val sounds by lazy { PersonSounds(activity.applicationContext) }

    /**
     * Asks for a nickname for [number]; an existing one can also be removed. With no nickname yet, the box
     * starts with [suggested] (a name the chat was given before), if there is one.
     */
    fun askNickname(number: String, suggested: String? = null) {
        val current = Nicknames(activity.applicationContext).get(number)
        val density = activity.resources.displayMetrics.density
        val field = EditText(activity).apply {
            setText(current ?: suggested.orEmpty())
            setSelection(text.length)
            hint = activity.getString(R.string.nickname_hint)
            // typed letters in the normal text colour, the hint lighter, so it's clear what was typed
            val textColor = activity.getProperTextColor()
            setTextColor(textColor)
            setHintTextColor(Color.argb(HINT_ALPHA, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            isSingleLine = true
        }
        val holder = FrameLayout(activity).apply {
            val pad = (NICKNAME_PADDING_DP * density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(field)
        }
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.nickname_save) { _, _ -> onNicknameSaved(number, field.text.toString()) }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
        if (current != null) builder.setNeutralButton(R.string.nickname_remove) { _, _ -> onNicknameSaved(number, null) }
        activity.setupDialogStuff(holder, builder, R.string.give_nickname) {
            field.requestFocus()
            activity.showKeyboard(field)
        }
    }

    /** This chat's own notification sound and buzz. [onChanged] is told when the buzz or "back to normal" is picked here. */
    fun pickSound(onChanged: () -> Unit = {}) {
        val thread = threadId()
        val hasOwn = sounds.hasOwn(thread)
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(R.string.chat_sound_title, chatTitle()))
            ui.row(box, activity.getString(R.string.chat_sound_sound), value = sounds.soundName(thread)) {
                close()
                val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, activity.getString(R.string.chat_sound_sound))
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    // no own sound yet: the picker starts on the phone's normal sound, not on "Silent"
                    val existing = sounds.soundFor(thread)?.takeIf { it != Uri.EMPTY }
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                }
                try {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(picker, PICK_SOUND_REQUEST)
                } catch (_: Exception) {
                    activity.toast(org.fossify.commons.R.string.no_app_found)
                }
            }
            ui.caption(box, activity.getString(R.string.chat_sound_buzz))
            val buzzes = PersonSounds.choices(activity)
            val current = if (hasOwn) buzzes.indexOfFirst { it.first == sounds.buzzFor(thread) } else 0
            ui.choices(box, buzzes.map { it.second }, current) { index ->
                PersonSounds.tryOut(activity, buzzes[index].first)
                close()
                sounds.setBuzz(thread, buzzes[index].first, chatTitle())
                activity.toast(activity.getString(R.string.buzz_set, buzzes[index].second))
                onChanged()
            }
            ui.button(box, activity.getString(R.string.make_buzz_open)) {
                close()
                activity.startActivity(BuzzMakerActivity.forChat(activity, thread, chatTitle()))
            }
            if (hasOwn) {
                ui.row(box, activity.getString(R.string.chat_sound_back_to_normal), arrow = false) {
                    close()
                    sounds.clear(thread)
                    activity.toast(R.string.chat_sound_normal_again)
                    onChanged()
                }
            }
        }
    }

    /** The sound picker's answer. Nothing picked means the user chose "Silent". */
    fun onSoundPicked(resultData: Intent?) {
        val picked = resultData?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
        val thread = threadId()
        sounds.setSound(thread, picked ?: Uri.EMPTY, chatTitle())
        activity.toast(activity.getString(R.string.sound_set, sounds.soundName(thread)))
    }

    companion object {
        const val PICK_SOUND_REQUEST = 8402
        private const val NICKNAME_PADDING_DP = 24
        private const val HINT_ALPHA = 128
    }
}
