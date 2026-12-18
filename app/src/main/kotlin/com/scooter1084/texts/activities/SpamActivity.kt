package com.scooter1084.texts.activities

import android.content.Intent
import android.os.Bundle
import androidx.recyclerview.widget.LinearLayoutManager
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.ScooterListAdapter
import com.scooter1084.texts.adapters.ScooterListItem
import com.scooter1084.texts.databinding.ActivityScooterListBinding
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.refreshConversations

/** The Spam folder: chats moved here stay quiet. Tap one to read it, hold it to move it back. */
class SpamActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterListBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterList))
        setupMaterialScrollListener(scrollingView = binding.scooterList, topAppBar = binding.scooterListAppbar)
        binding.scooterListToolbar.title = getString(R.string.spam_folder)
        binding.scooterListEmpty.setText(R.string.no_spam)
        binding.scooterList.layoutManager = LinearLayoutManager(this)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterListAppbar, NavigationIcon.Arrow)
        showSpam()
    }

    private fun showSpam() {
        ensureBackgroundThread {
            val flags = chatFlags
            val chats = flags.spamThreads.mapNotNull { threadId ->
                try {
                    conversationsDB.getConversationWithThreadId(threadId)
                } catch (_: Exception) {
                    null
                }
            }.sortedByDescending { it.date }

            val items = chats.map { chat ->
                ScooterListItem.Row(
                    title = chat.title,
                    subtitle = if (flags.isLocked(chat.threadId)) getString(R.string.locked_chat) else chat.snippet,
                    onClick = {
                        startActivity(Intent(this, ThreadActivity::class.java).putExtra(THREAD_ID, chat.threadId))
                    },
                    onLongClick = {
                        ConfirmationDialog(this, "", R.string.not_spam, R.string.not_spam, org.fossify.commons.R.string.cancel) {
                            flags.setSpam(chat.threadId, false)
                            refreshConversations()
                            showSpam()
                        }
                    },
                )
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                binding.scooterListEmpty.beVisibleIf(items.isEmpty())
                binding.scooterList.adapter = ScooterListAdapter(items, getProperTextColor(), getProperPrimaryColor())
            }
        }
    }
}
