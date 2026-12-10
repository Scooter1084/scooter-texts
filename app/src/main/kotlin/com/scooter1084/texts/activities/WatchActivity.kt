package com.scooter1084.texts.activities

import android.os.Bundle
import android.text.InputType
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.watch.WatchSettings

/** Settings for the watch app, kept on the phone: the quick replies you can tap on the watch. */
class WatchActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private val settings by lazy { WatchSettings(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.watch)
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

        val card = ui.card(holder, getString(R.string.watch_quick_replies))
        val phrases = settings.phrases
        phrases.forEachIndexed { index, phrase ->
            ui.row(card, phrase, getString(R.string.tap_to_change)) { editPhrase(index, phrase) }
        }
        if (phrases.size < WatchSettings.MAX_PHRASES) {
            ui.row(card, getString(R.string.watch_add_quick_reply), value = "+") { editPhrase(-1, "") }
        }
        ui.note(holder, getString(R.string.watch_quick_replies_note))
        ui.note(holder, getString(R.string.watch_privacy_note))
    }

    /** Adds a quick reply ([index] below 0) or changes or removes an existing one. */
    private fun editPhrase(index: Int, start: String) {
        val input = AppCompatEditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(start)
            setSelection(text?.length ?: 0)
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        val builder = getAlertDialogBuilder()
            .setTitle(R.string.watch_quick_reply)
            .setView(holder)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    toast(R.string.watch_quick_reply_empty)
                } else {
                    val phrases = settings.phrases.toMutableList()
                    if (index in phrases.indices) phrases[index] = text else phrases.add(text)
                    settings.phrases = phrases
                    build()
                }
            }
        if (index >= 0) {
            builder.setNeutralButton(R.string.remove_person) { _, _ ->
                settings.phrases = settings.phrases.filterIndexed { position, _ -> position != index }
                build()
            }
        }
        builder.show()
    }
}
