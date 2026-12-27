package com.scooter1084.texts.activities

import android.os.Bundle
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding

/**
 * The shared frame of every pill-style screen: a top bar with a back arrow and a scrolling column of cards.
 * A screen only says its title and fills [ActivityScooterCardsBinding.scooterCardsHolder].
 */
abstract class PillScreenActivity : SimpleActivity() {
    protected val binding by viewBinding(ActivityScooterCardsBinding::inflate)

    /** The screen's name in the top bar. */
    protected abstract val screenTitle: Int

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(screenTitle)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
    }
}
