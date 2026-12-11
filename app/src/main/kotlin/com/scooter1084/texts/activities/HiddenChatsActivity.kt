package com.scooter1084.texts.activities

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.helpers.ChatLock
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.models.Conversation

/**
 * The hidden chats. Opens only after the fingerprint or screen lock, and closes again as soon as
 * the user leaves it (other than to open one of the chats). Kept out of screenshots.
 */
class HiddenChatsActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private var unlocked = false
    private var openingChat = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.hidden_chats)
        binding.scooterCardsHolder.alpha = 0f
        if (!ChatLock.canLock(this)) {
            unlocked = true
            binding.scooterCardsHolder.alpha = 1f
        } else {
            ChatLock.ask(this, getString(R.string.hidden_chats)) { ok ->
                if (ok) {
                    unlocked = true
                    binding.scooterCardsHolder.alpha = 1f
                    load()
                } else {
                    finish()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
        openingChat = false
        if (unlocked) load()
    }

    override fun onStop() {
        super.onStop()
        // leaving for anything but one of the chats locks the hidden chats again
        if (!openingChat && !isChangingConfigurations) finish()
    }

    private fun load() {
        ensureBackgroundThread {
            val hidden = chatFlags.hiddenThreads
            val chats = try {
                conversationsDB.getNonArchived().plus(conversationsDB.getAllArchived()).filter { it.threadId in hidden }
            } catch (_: Exception) {
                emptyList()
            }.sortedByDescending { it.date }
            runOnUiThread { if (!isDestroyed) build(chats) }
        }
    }

    private fun build(chats: List<Conversation>) {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        if (chats.isEmpty()) {
            ui.note(holder, getString(R.string.hidden_chats_empty))
            return
        }
        val card = ui.card(holder)
        chats.forEach { chat ->
            val detail = if (chat.read) null else getString(R.string.hidden_chat_unread)
            ui.row(card, chat.title, detail) {
                openingChat = true
                ChatLock.markUnlocked(chat.threadId)
                startActivity(
                    Intent(this, ThreadActivity::class.java)
                        .putExtra(THREAD_ID, chat.threadId)
                        .putExtra(THREAD_TITLE, chat.title)
                )
            }
        }
        ui.note(holder, getString(R.string.hidden_chats_note))
    }
}
