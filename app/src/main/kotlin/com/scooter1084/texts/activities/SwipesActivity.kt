package com.scooter1084.texts.activities

import com.scooter1084.texts.R
import com.scooter1084.texts.helpers.ChatSwipes
import com.scooter1084.texts.helpers.PillUi

/** Picks what swiping a chat left or right does on the main list. */
class SwipesActivity : PillScreenActivity() {
    override val screenTitle = R.string.swipes
    private val swipes by lazy { ChatSwipes(applicationContext) }


    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        val names = ChatSwipes.ALL.map { getString(ChatSwipes.nameOf(it)) }

        val rightCard = ui.card(holder, getString(R.string.swipe_left_to_right))
        ui.choices(rightCard, names, ChatSwipes.ALL.indexOf(swipes.leftToRight)) {
            swipes.leftToRight = ChatSwipes.ALL[it]
            build()
        }

        val leftCard = ui.card(holder, getString(R.string.swipe_right_to_left))
        ui.choices(leftCard, names, ChatSwipes.ALL.indexOf(swipes.rightToLeft)) {
            swipes.rightToLeft = ChatSwipes.ALL[it]
            build()
        }

        ui.note(holder, getString(R.string.swipes_note))
    }
}
