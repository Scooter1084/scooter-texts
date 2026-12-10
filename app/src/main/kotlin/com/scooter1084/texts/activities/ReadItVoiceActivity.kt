package com.scooter1084.texts.activities

import android.os.Bundle
import android.widget.LinearLayout
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.helpers.BuiltInVoice
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.ReadAloud
import com.scooter1084.texts.helpers.ReadItVoice

/** Picks the voice that "Read it" uses, and how fast it talks. */
class ReadItVoiceActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private val choice by lazy { ReadItVoice(applicationContext) }
    private var readAloud: ReadAloud? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.read_it_voice)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
        build()
    }

    override fun onPause() {
        super.onPause()
        readAloud?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        readAloud?.shutdown()
        readAloud = null
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        // the built-in voices, then the phone's own voice as the last choice
        val names = resources.getStringArray(R.array.read_it_voice_names).take(BuiltInVoice.VOICE_COUNT) +
            getString(R.string.read_it_phone_voice)
        val picked = if (choice.voice == ReadItVoice.PHONE) names.lastIndex else choice.voice
        val voiceCard = ui.card(holder, getString(R.string.read_it_voice_pick))
        ui.choices(voiceCard, names, picked) {
            choice.voice = if (it == names.lastIndex) ReadItVoice.PHONE else it
            build()
            tryIt()
        }

        val speedCard = ui.card(holder, getString(R.string.read_it_speed))
        val speeds = listOf(R.string.read_it_slower, R.string.read_it_normal, R.string.read_it_faster).map { getString(it) }
        ui.choices(speedCard, speeds, choice.speed) {
            choice.speed = it
            build()
            tryIt()
        }

        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val tryPill = ui.bigPill(getString(R.string.read_it_try), filled = true)
        tryPill.setOnClickListener { tryIt() }
        holder.addView(
            tryPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(margin, margin, margin, margin / 2)
            }
        )
        ui.note(holder, getString(R.string.read_it_voice_note))
    }

    /** Says a sample sentence with the chosen voice. Only runs from a tap on this screen. */
    private fun tryIt() {
        val voice = readAloud ?: ReadAloud(applicationContext).also { readAloud = it }
        voice.speak(getString(R.string.read_it_sample)) { wasRead ->
            if (!wasRead && !isDestroyed) toast(R.string.no_reading_voice)
        }
    }
}
