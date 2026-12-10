package com.scooter1084.texts.activities

import android.os.Bundle
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.helpers.ChatSwipes
import com.scooter1084.texts.helpers.PillUi

/** Picks what swiping a chat left or right does on the main list. */
class SwipesActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private val swipes by lazy { ChatSwipes(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.swipes)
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
