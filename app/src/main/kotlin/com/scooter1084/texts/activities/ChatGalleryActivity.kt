package com.scooter1084.texts.activities

import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.ScooterListAdapter
import com.scooter1084.texts.adapters.ScooterListItem
import com.scooter1084.texts.databinding.ActivityScooterListBinding
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.isImageMimeType
import com.scooter1084.texts.extensions.isVideoMimeType
import com.scooter1084.texts.extensions.launchViewIntent
import com.scooter1084.texts.helpers.ChatFlags
import com.scooter1084.texts.helpers.Links
import com.scooter1084.texts.helpers.THREAD_ID

/** Every photo, video and web link in one chat, newest first. */
class ChatGalleryActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterListBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterList))
        setupMaterialScrollListener(scrollingView = binding.scooterList, topAppBar = binding.scooterListAppbar)
        binding.scooterListToolbar.title = getString(R.string.photos_and_links)
        binding.scooterListEmpty.setText(R.string.nothing_shared_yet)

        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        // a locked chat's photos stay out of screenshots and the recent-apps picture
        if (ChatFlags(applicationContext).isLocked(threadId)) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        ensureBackgroundThread {
            val items = try {
                buildItems(threadId)
            } catch (_: Exception) {
                emptyList()
            }
            runOnUiThread { show(items) }
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterListAppbar, NavigationIcon.Arrow)
    }

    private fun buildItems(threadId: Long): List<ScooterListItem> {
        val messages = getMessages(threadId, includeScheduledMessages = false, limit = MESSAGE_LIMIT)
            .sortedByDescending { it.date }

        val pictures = ArrayList<ScooterListItem>()
        val links = ArrayList<ScooterListItem>()
        for (message in messages) {
            message.attachment?.attachments.orEmpty().forEach { attachment ->
                val mimetype = attachment.mimetype
                if (mimetype.isImageMimeType() || mimetype.isVideoMimeType()) {
                    pictures.add(
                        ScooterListItem.Picture(attachment.getUri(), mimetype.isVideoMimeType()) {
                            launchViewIntent(attachment.getUri(), mimetype, attachment.filename)
                        }
                    )
                }
            }

            val who = if (message.isReceivedMessage()) message.senderName else getString(R.string.me)
            val date = message.millis().formatDateOrTime(this, hideTimeOnOtherDays = true, showCurrentYear = false)
            Links.find(message.body).forEach { link ->
                links.add(ScooterListItem.Row(title = link, subtitle = "$who · $date", onClick = { openLink(link) }))
            }
        }

        val items = ArrayList<ScooterListItem>()
        if (pictures.isNotEmpty()) {
            items.add(ScooterListItem.Heading(getString(R.string.photos_and_videos)))
            items.addAll(pictures)
        }
        if (links.isNotEmpty()) {
            items.add(ScooterListItem.Heading(getString(R.string.links)))
            items.addAll(links)
        }
        return items
    }

    private fun show(items: List<ScooterListItem>) {
        if (isDestroyed || isFinishing) return
        binding.scooterListEmpty.beVisibleIf(items.isEmpty())
        val adapter = ScooterListAdapter(items, getProperTextColor(), getProperPrimaryColor())
        binding.scooterList.layoutManager = adapter.layoutManager(binding.scooterList)
        binding.scooterList.adapter = adapter
    }

    /** Hands the link to the phone's browser. This app itself never goes online. */
    private fun openLink(link: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Links.withScheme(link).toUri()))
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    companion object {
        private const val MESSAGE_LIMIT = 5000
    }
}
