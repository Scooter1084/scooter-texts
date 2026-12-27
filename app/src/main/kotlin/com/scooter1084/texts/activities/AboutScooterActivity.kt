package com.scooter1084.texts.activities

import com.scooter1084.texts.BuildConfig
import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.PillUi

/** About Scooter Texts: the version, how it keeps texts private, and the open-source parts it is built from. */
class AboutScooterActivity : PillScreenActivity() {
    override val screenTitle = R.string.about_title


    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        val app = ui.card(holder, getString(R.string.app_name))
        ui.row(app, getString(R.string.about_version), value = BuildConfig.VERSION_NAME)
        ui.note(app, getString(R.string.about_private))

        val parts = ui.card(holder, getString(R.string.about_made_with))
        PARTS.forEach { (name, license) -> ui.row(parts, name, license) }
        ui.note(parts, getString(R.string.about_source))
    }

    companion object {
        private val PARTS = listOf(
            "Fossify Messages and Fossify Commons" to "GPL-3.0",
            "android-smsmms" to "Apache-2.0",
            "EventBus" to "Apache-2.0",
            "sherpa-onnx (built-in voice)" to "Apache-2.0",
            "piper-phonemize and espeak-ng (built-in voice)" to "GPL-3.0",
            "KittenTTS voice model" to "Apache-2.0",
        )
    }
}
