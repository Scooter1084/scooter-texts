package com.scooter1084.texts.activities

import android.annotation.SuppressLint
import androidx.recyclerview.widget.ItemTouchHelper
import com.scooter1084.texts.helpers.CodeClipboard
import com.scooter1084.texts.helpers.TextCleanup
import com.scooter1084.texts.dialogs.CallPromptDialog
import com.scooter1084.texts.dialogs.ReadPromptDialog
import com.scooter1084.texts.extensions.dialNumber
import com.scooter1084.texts.extensions.markThreadMessagesRead
import com.scooter1084.texts.extensions.markThreadMessagesUnread
import com.scooter1084.texts.helpers.ChatSwipeCallback
import com.scooter1084.texts.helpers.ChatSwipes
import com.scooter1084.texts.helpers.QuietChats
import com.scooter1084.texts.helpers.ReceiveProblems
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.receivers.MmsDownloads
import com.scooter1084.texts.receivers.RescuedTexts
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import org.fossify.commons.extensions.notificationManager
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.provider.Telephony
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.appcompat.content.res.AppCompatResources
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.appLaunched
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.checkAppSideloading
import org.fossify.commons.extensions.convertToBitmap
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.LOWER_ALPHA
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.PERMISSION_READ_SMS
import org.fossify.commons.helpers.PERMISSION_SEND_SMS
import org.fossify.commons.helpers.SHORT_ANIMATION_DURATION
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isQPlus
import com.scooter1084.texts.BuildConfig
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.ConversationsAdapter
import com.scooter1084.texts.adapters.SearchResultsAdapter
import com.scooter1084.texts.databinding.ActivityMainBinding
import com.scooter1084.texts.extensions.checkAndDeleteOldRecycleBinMessages
import com.scooter1084.texts.extensions.clearAllMessagesIfNeeded
import com.scooter1084.texts.extensions.clearExpiredScheduledMessages
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getPrivateContacts
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.recycleBinCheck
import com.scooter1084.texts.helpers.showScooterWhatsNew
import com.scooter1084.texts.helpers.SEARCHED_MESSAGE_ID
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.models.Conversation
import com.scooter1084.texts.models.Events
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.Stars
import com.scooter1084.texts.extensions.isImageMimeType
import com.scooter1084.texts.models.SearchResult
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true
    
    private val MAKE_DEFAULT_APP_REQUEST = 1

    private var storedTextColor = 0
    private var storedFontSize = 0
    private var lastSearchedText = ""
    private var bus: EventBus? = null

    private val binding by viewBinding(ActivityMainBinding::inflate)

    @SuppressLint("InlinedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)
        setupOptionsMenu()
        refreshMenuItems()

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.conversationsList))

        checkAndDeleteOldRecycleBinMessages()
        clearAllMessagesIfNeeded {
            loadMessages()
        }

        if (checkAppSideloading()) {
            return
        }
    }

    private var shownLockedThreads: Set<Long>? = null
    private val topCards by lazy {
        TopCards(this, binding.mainTopCards, binding.mainFavourites, binding.conversationsList, binding.conversationsFab).also {
            it.onFilterChanged = { setupConversations(allChats) }
        }
    }
    private var allChats = ArrayList<Conversation>()
    private var shownChats: List<Conversation> = emptyList()
    private var chatSwipesAttached = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets the app read the clipboard while it has focus: the moment to clear an old sign-in code
        if (hasFocus) CodeClipboard.clearIfDue(this)
    }

    override fun onResume() {
        super.onResume()
        updateMenuColors()
        refreshMenuItems()
        checkRecycleBin()

        getOrCreateConversationsAdapter().apply {
            if (storedTextColor != getProperTextColor()) {
                updateTextColor(getProperTextColor())
            }

            if (storedFontSize != config.fontSize) {
                updateFontSize()
            }

            updateDrafts()

            // a chat locked or unlocked elsewhere must show or hide its last text right away
            val locked = chatFlags.lockedThreads
            if (locked != shownLockedThreads) {
                shownLockedThreads = locked
                notifyDataSetChanged()
            }
        }

        updateTextColors(binding.mainCoordinator)
        // that painted every chat's words in the usual color: chats with their own color get theirs back
        (binding.conversationsList.adapter as? ConversationsAdapter)?.repaintCustomRows()
        // a chat's emoji may have changed in Customize: an emoji pill's list follows
        if (topCards.emojiFilter != null && filteredAtLooks != RowLooks.version) {
            filteredAtLooks = RowLooks.version
            setupConversations(allChats)
        }
        // the backup reminder and favourites may have changed while away (a backup, a setting)
        topCards.show(shownChats)
        binding.searchHolder.setBackgroundColor(getProperBackgroundColor())
        showSearchFilters()

        // sign-in codes clean themselves up; a copied code is cleared from the clipboard after a minute
        TextCleanup.schedule(applicationContext)
        TextCleanup.cleanUpCodesIfDue(applicationContext)

        // a text the phone wouldn't save, and a picture or group text that couldn't download (mobile data was
        // off): tried again now that the app is open
        val app = applicationContext
        ensureBackgroundThread {
            try {
                RescuedTexts.retry(app)
            } catch (e: Throwable) {
                ReceiveProblems.note(app, "open-rescued-texts", e)
            }
            try {
                MmsDownloads.retryWaiting(app, byUser = true)
            } catch (e: Throwable) {
                ReceiveProblems.note(app, "open-mms-retry", e)
            }
        }

        val properPrimaryColor = getProperPrimaryColor()
        binding.noConversationsPlaceholder2.setTextColor(properPrimaryColor)
        binding.noConversationsPlaceholder2.underlineText()
        binding.conversationsFastscroller.updateColors(properPrimaryColor)
        binding.conversationsProgressBar.setIndicatorColor(properPrimaryColor)
        binding.conversationsProgressBar.trackColor = properPrimaryColor.adjustAlpha(LOWER_ALPHA)
        checkShortcut()
    }

    override fun onPause() {
        super.onPause()
        storeStateVariables()
    }

    override fun onDestroy() {
        super.onDestroy()
        bus?.unregister(this)
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else {
            appLockManager.lock()
            false
        }
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.requireToolbar().inflateMenu(R.menu.menu_main)
        binding.mainMenu.toggleHideOnScroll(true)
        binding.mainMenu.setupMenu()

        binding.mainMenu.onSearchClosedListener = {
            fadeOutSearch()
        }

        binding.mainMenu.onSearchTextChangedListener = { text ->
            if (text.isNotEmpty()) {
                if (binding.searchHolder.alpha < 1f) {
                    binding.searchHolder.fadeIn()
                }
                // the favourites would cover the last search results
                topCards.searching(true)
            } else {
                fadeOutSearch()
            }
            searchTextChanged(text)
        }

        binding.mainMenu.requireToolbar().setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.starred_texts -> startActivity(Intent(this, StarredTextsActivity::class.java))
                R.id.spam_folder -> startActivity(Intent(this, SpamActivity::class.java))
                R.id.security_checkup -> startActivity(Intent(this, SecurityCheckupActivity::class.java))
                R.id.hidden_chats -> startActivity(Intent(this, HiddenChatsActivity::class.java))
                R.id.show_recycle_bin -> launchRecycleBin()
                R.id.show_archived -> launchArchivedConversations()
                R.id.settings -> launchSettings()
                R.id.about -> launchAbout()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    /** The recycle bin has texts in it: then it can be opened (to bring them back or empty it) even when switched off. */
    private var binHasTexts = false

    /** Looks (off the main thread) whether the recycle bin has anything in it, and shows or hides its menu entry. */
    private fun checkRecycleBin() {
        ensureBackgroundThread {
            val hasTexts = try {
                messagesDB.getRecycleBinCount() > 0
            } catch (_: Exception) {
                false
            }
            runOnUiThread {
                if (isDestroyed || hasTexts == binHasTexts) return@runOnUiThread
                binHasTexts = hasTexts
                refreshMenuItems()
            }
        }
    }

    private fun refreshMenuItems() {
        binding.mainMenu.requireToolbar().menu.apply {
            // the bin switched off only sends texts deleted from now on straight away: what is in it stays reachable
            findItem(R.id.show_recycle_bin).isVisible = config.useRecycleBin || binHasTexts
            findItem(R.id.show_archived).isVisible = config.isArchiveAvailable
            // the Spam entry says how many chats are waiting there, so nothing hides there unnoticed
            val spam = chatFlags.spamThreads.size
            findItem(R.id.spam_folder).title = if (spam > 0) getString(R.string.spam_folder_count, spam) else getString(R.string.spam_folder)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == MAKE_DEFAULT_APP_REQUEST) {
            if (resultCode == RESULT_OK) {
                askPermissions()
            } else {
                finish()
            }
        }
    }

    private fun storeStateVariables() {
        storedTextColor = getProperTextColor()
        storedFontSize = config.fontSize
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
    }

    private fun loadMessages() {
        if (isQPlus()) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager!!.isRoleAvailable(RoleManager.ROLE_SMS)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_SMS)) {
                    askPermissions()
                } else {
                    val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
                    startActivityForResult(intent, MAKE_DEFAULT_APP_REQUEST)
                }
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
                finish()
            }
        } else {
            if (Telephony.Sms.getDefaultSmsPackage(this) == packageName) {
                askPermissions()
            } else {
                val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
                startActivityForResult(intent, MAKE_DEFAULT_APP_REQUEST)
            }
        }
    }

    // while SEND_SMS and READ_SMS permissions are mandatory, READ_CONTACTS is optional.
    // If we don't have it, we just won't be able to show the contact name in some cases
    private fun askPermissions() {
        handlePermission(PERMISSION_READ_SMS) {
            if (it) {
                handlePermission(PERMISSION_SEND_SMS) {
                    if (it) {
                        handlePermission(PERMISSION_READ_CONTACTS) {
                            handleNotificationPermission { granted ->
                                if (!granted) {
                                    PermissionRequiredDialog(
                                        activity = this,
                                        textId = org.fossify.commons.R.string.allow_notifications_incoming_messages,
                                        positiveActionCallback = { openNotificationSettings() })
                                }
                            }

                            initMessenger()
                            bus = EventBus.getDefault()
                            try {
                                bus!!.register(this)
                            } catch (_: Exception) {
                            }
                        }
                    } else {
                        finish()
                    }
                }
            } else {
                finish()
            }
        }
    }

    private fun initMessenger() {
        if (!wasWhatsNewChecked) {
            // once per screen: this function also runs every time a text arrives or is sent
            wasWhatsNewChecked = true
            checkWhatsNewDialog()
        }
        storeStateVariables()
        getCachedConversations()
        binding.noConversationsPlaceholder2.setOnClickListener {
            launchNewConversation()
        }

        binding.conversationsFab.setOnClickListener {
            launchNewConversation()
        }
    }

    private fun getCachedConversations() {
        ensureBackgroundThread {
            val conversations = try {
                conversationsDB.getNonArchived().toMutableList() as ArrayList<Conversation>
            } catch (_: Exception) {
                ArrayList()
            }

            val archived = try {
                conversationsDB.getAllArchived()
            } catch (_: Exception) {
                listOf()
            }

            runOnUiThread {
                setupConversations(conversations, cached = true)
                getNewConversations(
                    (conversations + archived).toMutableList() as ArrayList<Conversation>
                )
            }
            conversations.forEach {
                clearExpiredScheduledMessages(it.threadId)
            }
        }
    }

    // Reading every chat from the phone takes a while, and a burst of texts (or opening a chat, which marks it read)
    // used to start one full read per text, all at once. Now one runs at a time; any asked for meanwhile become a
    // single one more after it. (The app's own copy of the list still shows at once each time.) Screen's thread only.
    private var chatListReading = false
    private var chatListReadAgain = false

    private fun getNewConversations(cachedConversations: ArrayList<Conversation>) {
        if (chatListReading) {
            chatListReadAgain = true
            return
        }
        chatListReading = true
        ensureBackgroundThread {
            var fromPhone: List<Conversation> = emptyList()
            try {
                fromPhone = readChatsFromPhone(cachedConversations)
            } finally {
                runOnUiThread { chatListReadDone() }
            }
            // the very first time the app runs, every chat's newest texts are copied into the app (this takes
            // long, so the next read of the list doesn't wait for it)
            if (config.appRunCount == 1) {
                fromPhone.map { it.threadId }.forEach { threadId ->
                    val messages = getMessages(threadId, includeScheduledMessages = false)
                    messages.chunked(30).forEach { currentMessages ->
                        messagesDB.insertMessages(*currentMessages.toTypedArray())
                    }
                }
            }
        }
    }

    /** The full read is done: if more were asked for meanwhile, one more (with the app's list as it is now). */
    private fun chatListReadDone() {
        chatListReading = false
        if (chatListReadAgain && !isDestroyed && !isFinishing) {
            chatListReadAgain = false
            getCachedConversations()
        }
    }

    /** Reads every chat from the phone into the app's own list, then shows it. Gives back the phone's chats. */
    private fun readChatsFromPhone(cachedConversations: ArrayList<Conversation>): List<Conversation> {
        return run {
            // the cursor is opened (and closed) here, off the screen's thread
            val privateContacts = getPrivateContacts()
            // when the phone's list came back incomplete, no chat is taken as deleted (it would vanish from the list)
            var loadIncomplete = false
            val conversations = getConversations(privateContacts = privateContacts, onLoadProblem = { loadIncomplete = true })

            // quick lookups instead of searching the whole list again for every chat (thousands of texts made this slow)
            val cachedIds = cachedConversations.mapTo(HashSet()) { it.threadId }
            val phoneIds = conversations.associateBy { it.threadId }
            val byNumber = conversations.groupBy { it.phoneNumber }
            conversations.forEach { clonedConversation ->
                if (cachedIds.add(clonedConversation.threadId)) {
                    conversationsDB.insertOrUpdate(clonedConversation)
                    cachedConversations.add(clonedConversation)
                }
            }

            cachedConversations.forEach { cachedConversation ->
                val threadId = cachedConversation.threadId

                val isTemporaryThread = cachedConversation.isScheduled
                val isConversationDeleted = threadId !in phoneIds && !loadIncomplete
                if (isConversationDeleted && !isTemporaryThread) {
                    conversationsDB.deleteThreadId(threadId)
                }

                val newConversation = byNumber[cachedConversation.phoneNumber]?.firstOrNull()
                if (isTemporaryThread && newConversation != null) {
                    // delete the original temporary thread and move any scheduled messages
                    // to the new thread
                    conversationsDB.deleteThreadId(threadId)
                    messagesDB.getScheduledThreadMessages(threadId)
                        .forEach { message ->
                            messagesDB.insertOrUpdate(
                                message.copy(threadId = newConversation.threadId)
                            )
                        }
                    insertOrUpdateConversation(newConversation, cachedConversation)
                }
            }

            cachedConversations.forEach { cachedConv ->
                val conv = phoneIds[cachedConv.threadId]?.takeIf {
                    !Conversation.areContentsTheSame(old = cachedConv, new = it)
                }
                if (conv != null) {
                    // FIXME: Scheduled message date is being reset here. Conversations with
                    //  scheduled messages will have their original date.
                    insertOrUpdateConversation(conv)
                }
            }

            val allConversations = conversationsDB.getNonArchived() as ArrayList<Conversation>
            runOnUiThread {
                setupConversations(allConversations)
            }
            conversations
        }
    }

    private fun getOrCreateConversationsAdapter(): ConversationsAdapter {
        var currAdapter = binding.conversationsList.adapter
        if (currAdapter == null) {
            hideKeyboard()
            currAdapter = ConversationsAdapter(
                activity = this,
                recyclerView = binding.conversationsList,
                onRefresh = { notifyDatasetChanged() },
                itemClick = { handleConversationClick(it) }
            )

            binding.conversationsList.adapter = currAdapter
            (currAdapter as ConversationsAdapter).onOneChatPicked = { showCustomizePill(it) }
            if (areSystemAnimationsEnabled) {
                binding.conversationsList.scheduleLayoutAnimation()
            }
            attachChatSwipes()
        }
        return currAdapter as ConversationsAdapter
    }

    // ------------------------------------------------------------------ 🎨 Customize, for one chat picked by a long press

    private var customizePill: TextView? = null
    private var filteredAtLooks = RowLooks.version

    /** Shows the 🎨 Customize pill at the bottom while exactly one chat is picked, and hides it otherwise. */
    private fun showCustomizePill(chat: Conversation?) {
        val pill = customizePill ?: PillUi(this).bigPill(getString(R.string.row_look_pill), filled = true).also { made ->
            made.id = R.id.main_customize_pill
            made.elevation = CUSTOMIZE_PILL_ELEVATION_DP * resources.displayMetrics.density
            binding.mainCoordinator.addView(
                made,
                CoordinatorLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                },
            )
            customizePill = made
        }
        if (chat == null) {
            pill.beGone()
            return
        }
        pill.setOnClickListener { getOrCreateConversationsAdapter().customize(chat) }
        pill.beVisible()
        pill.post {
            val fab = binding.conversationsFab
            if (fab.isShown && fab.height > 0) {
                // level with the new-text button, which the favourites may have lifted
                pill.y = fab.y + (fab.height - pill.height) / 2f
            } else {
                val navigation = ViewCompat.getRootWindowInsets(pill)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
                val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
                pill.translationY = -(navigation + margin).toFloat()
            }
        }
    }

    // ------------------------------------------------------------------ swipes on the chat list

    private fun chatAt(position: Int) =
        (binding.conversationsList.adapter as? ConversationsAdapter)?.currentList?.getOrNull(position)

    private fun attachChatSwipes() {
        if (chatSwipesAttached) return
        chatSwipesAttached = true
        val callback = ChatSwipeCallback(
            context = this,
            swipes = ChatSwipes(applicationContext),
            canSwipe = { (binding.conversationsList.adapter as? ConversationsAdapter)?.isSelecting == false },
            labelFor = { position, action -> chatAt(position)?.let { swipeLabel(it, action) } },
            onSwipe = { position, action ->
                val conversation = chatAt(position)
                // the row slides back into place: a swipe never removes a chat
                binding.conversationsList.adapter?.notifyItemChanged(position)
                if (conversation != null) runChatSwipe(conversation, action)
            },
        )
        ItemTouchHelper(callback).attachToRecyclerView(binding.conversationsList)
    }

    private fun canCall(conversation: Conversation) = !conversation.isGroupConversation &&
        conversation.phoneNumber.any { it.isDigit() } && !isShortCodeWithLetters(conversation.phoneNumber)

    /** The word shown behind a chat while it is swiped, or null when this chat cannot do the action. */
    private fun swipeLabel(conversation: Conversation, action: Int): String? = when (action) {
        ChatSwipes.READ -> getString(R.string.swipe_action_read)
        ChatSwipes.CALL -> if (canCall(conversation)) getString(R.string.call_now) else null
        ChatSwipes.PIN -> {
            val pinned = config.pinnedConversations.contains(conversation.threadId.toString())
            getString(if (pinned) R.string.unpin_conversation else R.string.swipe_pin)
        }

        ChatSwipes.QUIET -> getString(if (chatFlags.isMuted(conversation.threadId)) R.string.swipe_unquiet else R.string.swipe_quiet)
        else -> null
    }

    private fun runChatSwipe(conversation: Conversation, action: Int) {
        when (action) {
            // always asks: Mark as read or Mark as unread (a stray swipe changes nothing)
            ChatSwipes.READ -> ReadPromptDialog(this, conversation.title, conversation.read) { read ->
                ensureBackgroundThread {
                    if (read) {
                        markThreadMessagesRead(conversation.threadId)
                        notificationManager.cancel(conversation.threadId.hashCode())
                    } else {
                        markThreadMessagesUnread(conversation.threadId)
                    }
                    runOnUiThread { refreshConversations() }
                }
            }

            ChatSwipes.CALL -> if (canCall(conversation)) {
                // always asks first, so a stray swipe never dials anyone
                CallPromptDialog(this, conversation.title, conversation.phoneNumber) {
                    dialNumber(conversation.phoneNumber)
                }
            }

            ChatSwipes.PIN -> {
                if (config.pinnedConversations.contains(conversation.threadId.toString())) {
                    config.removePinnedConversations(listOf(conversation))
                } else {
                    config.addPinnedConversations(listOf(conversation))
                }
                refreshConversations()
            }

            ChatSwipes.QUIET -> {
                val threads = listOf(conversation.threadId)
                if (chatFlags.isMuted(conversation.threadId)) {
                    QuietChats.unquiet(this, threads)
                    getOrCreateConversationsAdapter().updateDrafts()
                } else {
                    QuietChats.pick(this, threads) { getOrCreateConversationsAdapter().updateDrafts() }
                }
            }
        }
    }

    private fun setupConversations(
        allConversations: ArrayList<Conversation>,
        cached: Boolean = false,
    ) {
        allChats = allConversations
        // chats in the Spam folder and hidden chats are kept out of the main list
        val spamThreads = chatFlags.spamThreads + chatFlags.hiddenThreads
        val conversations = ArrayList(allConversations.filterNot { it.threadId in spamThreads })
        // read the pinned chats once, not once per comparison while sorting
        val pinned = config.pinnedConversations.toSet()
        val sortedConversations = conversations
            .sortedWith(
                compareByDescending<Conversation> {
                    it.threadId.toString() in pinned
                }.thenByDescending { it.date }
            ).toMutableList() as ArrayList<Conversation>

        if (cached && config.appRunCount == 1) {
            // there are no cached conversations on the first run so we show the
            // loading placeholder and progress until we are done loading from telephony
            showOrHideProgress(conversations.isEmpty())
        } else {
            showOrHideProgress(false)
            showOrHidePlaceholder(conversations.isEmpty())
        }

        shownChats = sortedConversations
        topCards.show(sortedConversations)
        // a text that just went to Spam shows in the menu's count straight away (once the menu is there)
        if (binding.mainMenu.requireToolbar().menu.findItem(R.id.spam_folder) != null) refreshMenuItems()
        // "Unread only" keeps just the chats with unread texts (the favourites still show everyone), and an
        // emoji pill just the chats with that emoji tag
        val emoji = topCards.emojiFilter
        val tags = if (emoji == null) null else RowLooks(this).all()
        val filtering = topCards.unreadOnly || tags != null
        val listed = if (filtering) {
            ArrayList(sortedConversations.filter { (!topCards.unreadOnly || !it.read) && (tags == null || tags[it.threadId]?.emoji == emoji) })
        } else {
            sortedConversations
        }
        if (filtering && !(cached && config.appRunCount == 1)) showOrHidePlaceholder(listed.isEmpty())

        try {
            getOrCreateConversationsAdapter().apply {
                updateConversations(listed) {
                    // rows moved or went away: the room under the last chat goes to the new last one
                    topCards.listChanged()
                    if (!cached) {
                        showOrHidePlaceholder(currentList.isEmpty())
                    }
                }
                updateLastWriters(listed)
            }
        } catch (_: Exception) {
        }
    }

    private fun showOrHideProgress(show: Boolean) {
        if (show) {
            binding.conversationsProgressBar.show()
            binding.noConversationsPlaceholder.beVisible()
            binding.noConversationsPlaceholder.text = getString(R.string.loading_messages)
        } else {
            binding.conversationsProgressBar.hide()
            binding.noConversationsPlaceholder.beGone()
        }
    }

    private fun showOrHidePlaceholder(show: Boolean) {
        binding.conversationsFastscroller.beGoneIf(show)
        binding.noConversationsPlaceholder.beVisibleIf(show)
        // with Unread only on and everything read, say so instead of "No chats yet"
        val allRead = topCards.unreadOnly && shownChats.isNotEmpty()
        binding.noConversationsPlaceholder.text = getString(if (allRead) R.string.no_unread_chats else R.string.no_conversations_found)
        binding.noConversationsPlaceholder2.beVisibleIf(show && !allRead)
    }

    private fun fadeOutSearch() {
        topCards.searching(false)
        binding.searchHolder.animate()
            .alpha(0f)
            .setDuration(SHORT_ANIMATION_DURATION)
            .withEndAction {
                binding.searchHolder.beGone()
                searchTextChanged("", true)
            }.start()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun notifyDatasetChanged() {
        getOrCreateConversationsAdapter().notifyDataSetChanged()
    }

    private fun handleConversationClick(any: Any) {
        Intent(this, ThreadActivity::class.java).apply {
            val conversation = any as Conversation
            putExtra(THREAD_ID, conversation.threadId)
            putExtra(THREAD_TITLE, conversation.title)
            startActivity(this)
        }
    }

    private fun launchNewConversation() {
        hideKeyboard()
        Intent(this, NewConversationActivity::class.java).apply {
            startActivity(this)
        }
    }

    @SuppressLint("NewApi")
    private fun checkShortcut() {
        val appIconColor = config.appIconColor
        if (config.lastHandledShortcutColor != appIconColor) {
            val newConversation = getCreateNewContactShortcut(appIconColor)

            val manager = getSystemService(ShortcutManager::class.java)
            try {
                manager.dynamicShortcuts = listOf(newConversation)
                config.lastHandledShortcutColor = appIconColor
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getCreateNewContactShortcut(appIconColor: Int): ShortcutInfo {
        val newEvent = getString(R.string.new_conversation)
        val drawable =
            AppCompatResources.getDrawable(this, org.fossify.commons.R.drawable.shortcut_plus)

        (drawable as LayerDrawable).findDrawableByLayerId(
            org.fossify.commons.R.id.shortcut_plus_background
        ).applyColorFilter(appIconColor)

        val bmp = drawable.convertToBitmap()

        val intent = Intent(this, NewConversationActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        return ShortcutInfo.Builder(this, "new_conversation")
            .setShortLabel(newEvent)
            .setLongLabel(newEvent)
            .setIcon(Icon.createWithBitmap(bmp))
            .setIntent(intent)
            .setRank(0)
            .build()
    }

    /** Which search pill is chosen: everything, only texts, only names, only starred texts, or only photos. */
    private var searchFilter = SEARCH_EVERYTHING

    private fun showSearchFilters() {
        val ui = PillUi(this)
        val row = binding.searchFilters
        row.removeAllViews()
        val labels = listOf(R.string.search_everything, R.string.search_texts, R.string.search_names, R.string.search_starred, R.string.search_photos)
        labels.forEachIndexed { index, label ->
            val chip = ui.pill(getString(label), selected = index == searchFilter)
            chip.setOnClickListener {
                searchFilter = index
                showSearchFilters()
                searchTextChanged(lastSearchedText, true)
            }
            val params = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.medium_margin) }
            row.addView(chip, params)
        }
    }

    /** True when [message] was sent by, or sent to, someone whose name or number contains [text]. */
    private fun isFromOrTo(message: Message, text: String): Boolean =
        message.senderName.contains(text, ignoreCase = true) ||
            message.participants.any { person ->
                person.name.contains(text, ignoreCase = true) || person.phoneNumbers.any { it.normalizedNumber.contains(text) || it.value.contains(text) }
            }

    private fun searchTextChanged(text: String, forceUpdate: Boolean = false) {
        if (!binding.mainMenu.isSearchOpen && !forceUpdate) {
            return
        }

        lastSearchedText = text
        binding.searchPlaceholder2.beGoneIf(text.length >= 2)
        if (text.length >= 2) {
            ensureBackgroundThread {
                val searchQuery = "%$text%"
                val filter = searchFilter
                val found = when (filter) {
                    SEARCH_NAMES -> emptyList()
                    // photos: by who sent or got them, or by the words sent with them
                    SEARCH_PHOTOS -> messagesDB.getMessagesWithAttachments().filter { message ->
                        message.attachment?.attachments?.any { it.mimetype.isImageMimeType() } == true &&
                            (message.body.contains(text, ignoreCase = true) || isFromOrTo(message, text))
                    }
                    SEARCH_STARRED -> {
                        val starred = Stars(this).keys()
                        messagesDB.getMessagesWithText(searchQuery).filter { Stars.keyOf(it) in starred }
                    }
                    else -> messagesDB.getMessagesWithText(searchQuery)
                }
                // texts in the recycle bin stay out of search, as out of their chats (with the bin switched off since too)
                val inBin = recycleBinCheck()
                val messages = found.filterNot { inBin(it) }
                val conversations = if (filter == SEARCH_EVERYTHING || filter == SEARCH_NAMES) {
                    conversationsDB.getConversationsWithText(searchQuery)
                } else {
                    emptyList()
                }
                if (text == lastSearchedText) {
                    showSearchResults(messages, conversations, text)
                }
            }
        } else {
            binding.searchPlaceholder.beVisible()
            binding.searchResultsList.beGone()
        }
    }

    private fun showSearchResults(
        messages: List<Message>,
        conversations: List<Conversation>,
        searchedText: String,
    ) {
        val searchResults = ArrayList<SearchResult>()
        // texts in locked chats and in the Spam folder never show up in search
        val hidden = chatFlags.lockedThreads + chatFlags.spamThreads
        val spam = chatFlags.spamThreads + chatFlags.hiddenThreads
        conversations.filterNot { it.threadId in spam }.forEach { conversation ->
            val date = (conversation.date * 1000L).formatDateOrTime(
                context = this,
                hideTimeOnOtherDays = true,
                showCurrentYear = true
            )

            val searchResult = SearchResult(
                messageId = -1,
                title = conversation.title,
                snippet = conversation.phoneNumber,
                date = date,
                threadId = conversation.threadId,
                photoUri = conversation.photoUri
            )
            searchResults.add(searchResult)
        }

        messages.filterNot { it.threadId in hidden }.sortedByDescending { it.id }.forEach { message ->
            var recipient = message.senderName
            if (recipient.isEmpty() && message.participants.isNotEmpty()) {
                val participantNames = message.participants.map { it.name }
                recipient = TextUtils.join(", ", participantNames)
            }

            val date = (message.date * 1000L).formatDateOrTime(
                context = this,
                hideTimeOnOtherDays = true,
                showCurrentYear = true
            )

            val searchResult = SearchResult(
                messageId = message.id,
                title = recipient,
                snippet = message.body,
                date = date,
                threadId = message.threadId,
                photoUri = message.senderPhotoUri
            )
            searchResults.add(searchResult)
        }

        runOnUiThread {
            binding.searchResultsList.beVisibleIf(searchResults.isNotEmpty())
            binding.searchPlaceholder.beVisibleIf(searchResults.isEmpty())

            val currAdapter = binding.searchResultsList.adapter
            if (currAdapter == null) {
                SearchResultsAdapter(this, searchResults, binding.searchResultsList, searchedText) {
                    hideKeyboard()
                    Intent(this, ThreadActivity::class.java).apply {
                        putExtra(THREAD_ID, (it as SearchResult).threadId)
                        putExtra(THREAD_TITLE, it.title)
                        putExtra(SEARCHED_MESSAGE_ID, it.messageId)
                        startActivity(this)
                    }
                }.apply {
                    binding.searchResultsList.adapter = this
                }
            } else {
                (currAdapter as SearchResultsAdapter).updateItems(searchResults, searchedText)
            }
        }
    }

    private fun launchRecycleBin() {
        hideKeyboard()
        startActivity(Intent(applicationContext, RecycleBinConversationsActivity::class.java))
    }

    private fun launchArchivedConversations() {
        hideKeyboard()
        startActivity(Intent(applicationContext, ArchivedConversationsActivity::class.java))
    }

    private fun launchSettings() {
        hideKeyboard()
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    private fun launchAbout() {
        hideKeyboard()
        startActivity(Intent(applicationContext, AboutScooterActivity::class.java))
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshConversations(@Suppress("unused") event: Events.RefreshConversations) {
        initMessenger()
    }

    // The shared Scooter What's new card (assets/whats-new), instead of Fossify's dialog
    private var wasWhatsNewChecked = false
    private fun checkWhatsNewDialog() = showScooterWhatsNew()
}

private const val SEARCH_EVERYTHING = 0
private const val SEARCH_TEXTS = 1
private const val SEARCH_NAMES = 2
private const val SEARCH_STARRED = 3
private const val SEARCH_PHOTOS = 4

private const val CUSTOMIZE_PILL_ELEVATION_DP = 8f
