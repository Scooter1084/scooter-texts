package com.scooter1084.texts.activities

import android.content.Intent
import android.os.Bundle
import androidx.recyclerview.widget.LinearLayoutManager
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.ScooterListAdapter
import com.scooter1084.texts.adapters.ScooterListItem
import com.scooter1084.texts.databinding.ActivityScooterListBinding
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.stars
import com.scooter1084.texts.helpers.THREAD_ID

/** Every starred text from every chat. Tap one to open its chat, hold it to remove the star. */
class StarredTextsActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterListBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterList))
        setupMaterialScrollListener(scrollingView = binding.scooterList, topAppBar = binding.scooterListAppbar)
        binding.scooterListToolbar.title = getString(R.string.starred_texts)
        binding.scooterListEmpty.setText(R.string.no_starred_texts)
        binding.scooterList.layoutManager = LinearLayoutManager(this)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterListAppbar, NavigationIcon.Arrow)
        showStars()
    }

    private fun showStars() {
        val locked = chatFlags.lockedThreads
        val items = stars.all().map { star ->
            val date = (star.date * MILLIS).formatDateOrTime(this, hideTimeOnOtherDays = true, showCurrentYear = false)
            ScooterListItem.Row(
                title = if (star.threadId in locked) {
                    getString(R.string.locked_chat)
                } else {
                    star.body.ifEmpty { getString(R.string.photos_and_videos) }
                },
                subtitle = "${star.who} · $date",
                onClick = {
                    startActivity(Intent(this, ThreadActivity::class.java).putExtra(THREAD_ID, star.threadId))
                },
                onLongClick = {
                    ConfirmationDialog(this, "", R.string.unstar_text, R.string.unstar_text, org.fossify.commons.R.string.cancel) {
                        stars.unstar(star.key)
                        showStars()
                    }
                },
            )
        }
        binding.scooterListEmpty.beVisibleIf(items.isEmpty())
        binding.scooterList.adapter = ScooterListAdapter(items, getProperTextColor(), getProperPrimaryColor())
    }

    companion object {
        private const val MILLIS = 1000L
    }
}
