package com.scooter1084.texts.activities

import android.os.Bundle
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.TextCleanup

/**
 * "Clean up old texts" and "Sign-in codes clean themselves up". Old texts are never deleted without the user
 * first seeing how many will go and saying yes. Starred texts and locked or hidden chats are always kept.
 */
class CleanUpActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private var oldCount: Int? = null
    private var isWorking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.clean_up_title)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
        build()
        countOld()
    }

    private fun countOld() {
        oldCount = null
        val months = config.cleanUpOldMonths
        ensureBackgroundThread {
            val count = TextCleanup.countOld(applicationContext, months)
            runOnUiThread {
                oldCount = count
                if (!isDestroyed) build()
            }
        }
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        // ---------------------------------------------------------------- old texts
        val old = ui.card(holder, getString(R.string.clean_up_old_card))
        ui.toggle(
            parent = old,
            label = getString(R.string.clean_up_old),
            detail = getString(R.string.clean_up_old_detail),
            isOn = config.cleanUpOld,
            onText = getString(R.string.setting_on),
            offText = getString(R.string.setting_off),
        ) { on ->
            if (on) {
                askAndDelete(turningOn = true)
            } else {
                config.cleanUpOld = false
                build()
            }
        }
        ui.row(old, getString(R.string.clean_up_older_than))
        ui.choices(old, AGES.map { ageName(it) }, AGES.indexOf(config.cleanUpOldMonths)) { index ->
            config.cleanUpOldMonths = AGES[index]
            countOld()
            build()
        }
        val countText = when {
            isWorking -> getString(R.string.clean_up_working)
            oldCount == null -> getString(R.string.clean_up_counting)
            else -> resources.getQuantityString(R.plurals.clean_up_count, oldCount!!, oldCount!!)
        }
        ui.row(old, getString(R.string.clean_up_now), countText) { askAndDelete(turningOn = false) }
        ui.note(holder, getString(R.string.clean_up_old_note))

        // ---------------------------------------------------------------- sign-in codes
        val codes = ui.card(holder, getString(R.string.clean_up_codes_card))
        ui.toggle(
            parent = codes,
            label = getString(R.string.clean_up_codes),
            detail = getString(R.string.clean_up_codes_detail),
            isOn = config.cleanUpCodes,
            onText = getString(R.string.setting_on),
            offText = getString(R.string.setting_off),
        ) { on ->
            config.cleanUpCodes = on
            build()
        }
    }

    /** Shows how many texts would be deleted and only deletes them if the user says yes. */
    private fun askAndDelete(turningOn: Boolean) {
        if (isWorking) return
        val months = config.cleanUpOldMonths
        ensureBackgroundThread {
            val count = TextCleanup.countOld(applicationContext, months)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                oldCount = count
                if (count == 0) {
                    if (turningOn) config.cleanUpOld = true
                    toast(R.string.clean_up_nothing)
                    build()
                    return@runOnUiThread
                }
                val question = resources.getQuantityString(R.plurals.clean_up_confirm, count, count, ageName(months))
                ConfirmationDialog(
                    this,
                    question,
                    positive = R.string.clean_up_delete,
                    negative = org.fossify.commons.R.string.cancel,
                ) {
                    if (turningOn) config.cleanUpOld = true
                    deleteOld(months)
                }
            }
        }
    }

    private fun deleteOld(months: Int) {
        isWorking = true
        build()
        ensureBackgroundThread {
            val deleted = TextCleanup.deleteOld(applicationContext, months)
            runOnUiThread {
                isWorking = false
                toast(resources.getQuantityString(R.plurals.clean_up_done, deleted, deleted))
                if (!isDestroyed) countOld()
            }
        }
    }

    private fun ageName(months: Int) = when (months) {
        SIX_MONTHS -> getString(R.string.clean_up_6_months)
        ONE_YEAR -> getString(R.string.clean_up_1_year)
        else -> getString(R.string.clean_up_2_years)
    }

    companion object {
        private const val SIX_MONTHS = 6
        private const val ONE_YEAR = 12
        private const val TWO_YEARS = 24
        private val AGES = listOf(SIX_MONTHS, ONE_YEAR, TWO_YEARS)
    }
}
