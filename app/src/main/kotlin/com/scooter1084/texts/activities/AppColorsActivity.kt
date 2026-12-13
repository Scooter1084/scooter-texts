package com.scooter1084.texts.activities

import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.ColorThemes
import com.scooter1084.texts.helpers.PillUi

/** App colours, made simple: tap a ready-made look. Picking colours one by one is tucked away below. */
class AppColorsActivity : PillScreenActivity() {
    override val screenTitle = R.string.app_colors

    override fun onResume() {
        super.onResume()
        if (pickingOwn) {
            // whatever you picked becomes your Scooter look
            pickingOwn = false
            ColorThemes.rememberAsScooter(this)
        }
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        val looks = ui.card(holder, getString(R.string.pick_a_look))
        ui.note(looks, getString(R.string.pick_a_look_detail))
        val all = ColorThemes.all(this)
        val current = ColorThemes.current(this)
        ui.choices(looks, all.map { getString(it.name) }, all.indexOf(current)) { index ->
            ColorThemes.apply(this, all[index])
            recreate()
        }

        val own = ui.card(holder, getString(R.string.own_colors))
        ui.row(own, getString(R.string.own_colors_row), getString(R.string.own_colors_detail)) {
            pickingOwn = true
            startCustomizationActivity()
        }
    }

    companion object {
        /** True while you are away picking colours one by one (kept even if this screen is rebuilt). */
        private var pickingOwn = false
    }
}
