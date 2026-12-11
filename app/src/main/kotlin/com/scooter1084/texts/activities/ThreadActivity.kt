package com.scooter1084.texts.activities

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
import android.content.res.ColorStateList
import android.graphics.Color
import com.bumptech.glide.Glide
import java.util.Calendar
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.bottomsheet.BottomSheetDialog
import android.graphics.drawable.GradientDrawable
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.ChatLock
import com.scooter1084.texts.helpers.ChatFlags
import com.scooter1084.texts.helpers.NoReplyReminders
import com.scooter1084.texts.helpers.UnreadWidget
import com.scooter1084.texts.helpers.ReadAloud
import com.scooter1084.texts.helpers.Transcripts
import com.scooter1084.texts.helpers.VoiceRecorder
import com.scooter1084.texts.helpers.VoiceTranscriber
import com.scooter1084.texts.helpers.Reactions
import com.scooter1084.texts.helpers.Reminders
import com.scooter1084.texts.helpers.Stars
import com.scooter1084.texts.helpers.VerificationCodes
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.media.RingtoneManager
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Telephony
import android.provider.Telephony.Sms.MESSAGE_TYPE_QUEUED
import android.provider.Telephony.Sms.STATUS_NONE
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.telephony.SubscriptionInfo
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.DateUtils.FORMAT_NO_YEAR
import android.text.format.DateUtils.FORMAT_SHOW_DATE
import android.text.format.DateUtils.FORMAT_SHOW_TIME
import android.util.TypedValue
import android.view.Gravity
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.helpers.PERMISSION_RECORD_AUDIO
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.darkenColor
import org.fossify.commons.extensions.formatDate
import org.fossify.commons.extensions.getBottomNavigationBackgroundColor
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFilenameFromUri
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getMyFileUri
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.insetsController
import org.fossify.commons.extensions.isDynamicTheme
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.maybeShowNumberPickerDialog
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.commons.extensions.openRequestExactAlarmSettings
import org.fossify.commons.extensions.realScreenSize
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.ExportResult
import org.fossify.commons.helpers.KEY_PHONE
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_READ_PHONE_STATE
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.VcfExporter
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isSPlus
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.SimpleContact
import com.scooter1084.texts.BuildConfig
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.AttachmentsAdapter
import com.scooter1084.texts.adapters.AutoCompleteTextViewAdapter
import com.scooter1084.texts.adapters.ThreadAdapter
import com.scooter1084.texts.databinding.ActivityThreadBinding
import com.scooter1084.texts.databinding.ItemSelectedContactBinding
import com.scooter1084.texts.dialogs.GroupMessageSendDialog
import com.scooter1084.texts.dialogs.InvalidNumberDialog
import com.scooter1084.texts.dialogs.RenameConversationDialog
import com.scooter1084.texts.dialogs.ScheduleMessageDialog
import com.scooter1084.texts.extensions.clearExpiredScheduledMessages
import org.fossify.commons.extensions.beInvisible
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.extensions.chatLooks
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.copyToUri
import com.scooter1084.texts.extensions.createTemporaryThread
import com.scooter1084.texts.extensions.deleteConversation
import com.scooter1084.texts.extensions.deleteMessage
import com.scooter1084.texts.extensions.deleteScheduledMessage
import com.scooter1084.texts.extensions.deleteSmsDraft
import com.scooter1084.texts.extensions.dialNumber
import com.scooter1084.texts.extensions.emptyMessagesRecycleBinForConversation
import com.scooter1084.texts.extensions.filterNotInByKey
import com.scooter1084.texts.extensions.getAddresses
import com.scooter1084.texts.extensions.getDefaultKeyboardHeight
import com.scooter1084.texts.extensions.getFileSizeFromUri
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.getSmsDraft
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.getThreadParticipants
import com.scooter1084.texts.extensions.getThreadTitle
import com.scooter1084.texts.extensions.indexOfFirstOrNull
import com.scooter1084.texts.extensions.isGifMimeType
import com.scooter1084.texts.extensions.isImageMimeType
import com.scooter1084.texts.extensions.launchChatGallery
import com.scooter1084.texts.extensions.launchChatLook
import com.scooter1084.texts.extensions.launchConversationDetails
import com.scooter1084.texts.extensions.markMessageRead
import com.scooter1084.texts.extensions.markThreadMessagesRead
import com.scooter1084.texts.extensions.markThreadMessagesUnread
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.moveMessageToRecycleBin
import com.scooter1084.texts.extensions.onScroll
import com.scooter1084.texts.extensions.removeDiacriticsIfNeeded
import com.scooter1084.texts.extensions.renameConversation
import com.scooter1084.texts.extensions.restoreAllMessagesFromRecycleBinForConversation
import com.scooter1084.texts.extensions.restoreMessageFromRecycleBin
import com.scooter1084.texts.extensions.saveSmsDraft
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.showWithAnimation
import com.scooter1084.texts.extensions.subscriptionManagerCompat
import com.scooter1084.texts.extensions.toArrayList
import com.scooter1084.texts.extensions.toSortedMessages
import com.scooter1084.texts.extensions.updateConversationArchivedStatus
import com.scooter1084.texts.extensions.updateLastConversationMessage
import com.scooter1084.texts.extensions.updateScheduledMessagesThreadId
import com.scooter1084.texts.helpers.AudioPlayerManager
import com.scooter1084.texts.helpers.CAPTURE_AUDIO_INTENT
import com.scooter1084.texts.helpers.CAPTURE_PHOTO_INTENT
import com.scooter1084.texts.helpers.CAPTURE_VIDEO_INTENT
import com.scooter1084.texts.helpers.FILE_SIZE_NONE
import com.scooter1084.texts.helpers.IS_LAUNCHED_FROM_SHORTCUT
import com.scooter1084.texts.helpers.IS_RECYCLE_BIN
import com.scooter1084.texts.helpers.MESSAGES_LIMIT
import com.scooter1084.texts.helpers.PICK_CONTACT_INTENT
import com.scooter1084.texts.helpers.PICK_DOCUMENT_INTENT
import com.scooter1084.texts.helpers.PICK_PHOTO_INTENT
import com.scooter1084.texts.helpers.PICK_SAVE_DIR_INTENT
import com.scooter1084.texts.helpers.PICK_SAVE_FILE_INTENT
import com.scooter1084.texts.helpers.PICK_VIDEO_INTENT
import com.scooter1084.texts.helpers.SEARCHED_MESSAGE_ID
import com.scooter1084.texts.helpers.THREAD_ATTACHMENT_URI
import com.scooter1084.texts.helpers.THREAD_ATTACHMENT_URIS
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_NUMBER
import com.scooter1084.texts.helpers.THREAD_TEXT
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.helpers.generateRandomId
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.cancelScheduleSendPendingIntent
import com.scooter1084.texts.messaging.isLongMmsMessage
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.messaging.scheduleMessage
import com.scooter1084.texts.messaging.sendMessageCompat
import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.AttachmentSelection
import com.scooter1084.texts.models.Conversation
import com.scooter1084.texts.models.Events
import com.scooter1084.texts.helpers.PillSheet
import com.scooter1084.texts.watch.WatchLink
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.models.MessageAttachment
import com.scooter1084.texts.models.SIMCard
import com.scooter1084.texts.models.ThreadItem
import com.scooter1084.texts.models.ThreadItem.ThreadDateTime
import com.scooter1084.texts.models.ThreadItem.ThreadError
import com.scooter1084.texts.models.ThreadItem.ThreadSending
import com.scooter1084.texts.models.ThreadItem.ThreadSent
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.joda.time.DateTime
import java.io.File

open class ThreadActivity : SimpleActivity() {
    /** True when this chat is shown in a pop-up window (see [PopupChatActivity]). */
    protected open val isPopup = false

    private fun cancelChatNotification() {
        notificationManager.cancel(threadId.hashCode())
    }

    private var popupKeyboardOpened = false

    /** The pop-up is for a quick reply, so it opens with the keyboard up, ready to type. Once only. */
    private fun openKeyboardInPopup() {
        if (!isPopup || popupKeyboardOpened) return
        popupKeyboardOpened = true
        val box = binding.messageHolder.threadTypeMessage
        box.postDelayed({
            if (isDestroyed || isFinishing) return@postDelayed
            box.requestFocus()
            androidx.core.view.WindowCompat.getInsetsController(window, box).show(WindowInsetsCompat.Type.ime())
        }, POPUP_KEYBOARD_DELAY_MILLIS)
    }

    /** After a text has gone out from the pop-up, the pop-up closes by itself a moment later. */
    private fun closePopupAfterSending() {
        if (!isPopup) return
        binding.root.postDelayed({
            if (isDestroyed || isFinishing || pendingSend != null) return@postDelayed
            finish()
        }, POPUP_CLOSE_DELAY_MILLIS)
    }

    /**
     * Makes the pop-up a rounded card over what was on screen, which stays visible (dimmed) behind
     * it. The card always sits above the keyboard, so the text box and Send stay in sight while
     * typing. A quick swipe on its title bar, in any direction, closes it.
     */
    private fun setupPopupWindow() {
        val metrics = resources.displayMetrics
        val density = metrics.density
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(POPUP_DIM)

        binding.root.background = GradientDrawable().apply {
            cornerRadius = POPUP_RADIUS_DP * density
            setColor(getProperBackgroundColor())
        }
        binding.root.clipToOutline = true

        // the card's place on screen follows the status bar, the navigation bar and the keyboard;
        // the views inside get no extra padding of their own, because the card already keeps clear
        val content = findViewById<android.view.ViewGroup>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            val side = (metrics.widthPixels * POPUP_SIDE).toInt()
            val gap = (POPUP_GAP_DP * density).toInt()
            binding.root.updateLayoutParams<android.view.ViewGroup.MarginLayoutParams> {
                leftMargin = bars.left + side
                rightMargin = bars.right + side
                topMargin = bars.top + (metrics.heightPixels * POPUP_TOP).toInt()
                bottomMargin = maxOf(bars.bottom, keyboard.bottom) + gap
            }
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(content)

        val minFling = POPUP_FLING_DP * metrics.density
        val swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (kotlin.math.abs(velocityX) < minFling && kotlin.math.abs(velocityY) < minFling) return false
                finish()
                return true
            }
        })
        binding.threadToolbar.setOnTouchListener { _, event ->
            swipe.onTouchEvent(event)
            false
        }
    }

    private var threadId = 0L
    private var undoSendBar: Snackbar? = null
    private var pendingSend: (() -> Unit)? = null
    private var pendingSendDeadline = 0L
    private val sendTimer = android.os.Handler(android.os.Looper.getMainLooper())
    private val sendWhenTimeIsUp = Runnable { sendPendingMessageNow() }
    private var unlockedBoxFilters: Array<android.text.InputFilter>? = null
    private var readItBar: Snackbar? = null
    private var readAloud: ReadAloud? = null
    private var voiceTranscriber: VoiceTranscriber? = null
    private var isUnlocking = false
    private val voiceRecorder by lazy { VoiceRecorder(applicationContext) }
    private var isChatShown = true
    private val starStore by lazy { Stars(applicationContext) }
    private var textPills: BottomSheetDialog? = null

    @Volatile
    private var reactionBadges: Map<Long, String> = emptyMap()

    @Volatile
    private var badgeVersion = 0
    private var currentSIMCardIndex = 0
    private var isActivityVisible = false
    private var refreshedSinceSent = false
    private var threadItems: List<ThreadItem> = emptyList()
    private var bus: EventBus? = null
    private var conversation: Conversation? = null
    private var participants = ArrayList<SimpleContact>()
    private var privateContacts = ArrayList<SimpleContact>()
    private var messages: List<Message> = emptyList()
    private val availableSIMCards = ArrayList<SIMCard>()
    private var pendingAttachmentsToSave: List<Attachment>? = null
    private var capturedImageUri: Uri? = null
    private var loadingOlderMessages = false
    private var allMessagesFetched = false
    private var isJumpingToMessage = false
    private var isRecycleBin = false
    private var isLaunchedFromShortcut = false

    private var isScheduledMessage: Boolean = false
    private var isGroupMessageConfirmationVisible = false
    private var messageToResend: Long? = null
    private var scheduledMessage: Message? = null
    private lateinit var scheduledDateTime: DateTime

    private var isAttachmentPickerVisible = false

    private val binding by viewBinding(ActivityThreadBinding::inflate)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        finish()
        startActivity(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupOptionsMenu()
        refreshMenuItems()
        // in the pop-up the whole card moves above the keyboard instead, so nothing inside is padded
        setupEdgeToEdge(
            padBottomImeAndSystem = if (isPopup) emptyList() else listOf(
                binding.messageHolder.root,
                binding.shortCodeHolder.root
            )
        )
        setupMessagingEdgeToEdge()
        setupMaterialScrollListener(null, binding.threadAppbar)
        if (isPopup) setupPopupWindow()

        val extras = intent.extras
        if (extras == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            finish()
            return
        }

        threadId = intent.getLongExtra(THREAD_ID, 0L)
        if (chatFlags.isLocked(threadId)) {
            // a locked chat stays out of screenshots and the recent-apps preview
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        intent.getStringExtra(THREAD_TITLE)?.let {
            binding.threadToolbar.title = it
        }
        isRecycleBin = intent.getBooleanExtra(IS_RECYCLE_BIN, false)
        isLaunchedFromShortcut = intent.getBooleanExtra(IS_LAUNCHED_FROM_SHORTCUT, false)

        bus = EventBus.getDefault()
        bus!!.register(this)

        loadConversation()
        setupAttachmentPickerView()
        hideAttachmentPicker()
        maybeSetupRecycleBinView()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets the app read the clipboard while it has focus: the moment to clear an old sign-in code
        if (hasFocus) com.scooter1084.texts.helpers.CodeClipboard.clearIfDue(this)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(
            topAppBar = binding.threadAppbar,
            navigationIcon = NavigationIcon.Arrow,
            topBarColor = getProperBackgroundColor()
        )

        isActivityVisible = true
        // the app paints the whole window in its background colour on resume; around the pop-up card it stays see-through
        if (isPopup) window.decorView.setBackgroundColor(Color.TRANSPARENT)
        applyChatLook()
        ensureUnlocked()
        applyPrivateTyping()

        // a locked chat only counts as read once it has really been unlocked and shown
        if (isChatShown) cancelChatNotification()
        if (isChatShown) openKeyboardInPopup()

        ensureBackgroundThread {
            val newConv = conversationsDB.getConversationWithThreadId(threadId)
            if (newConv != null) {
                conversation = newConv
                runOnUiThread {
                    setupThreadTitle()
                }
            }

            val smsDraft = getSmsDraft(threadId)
            if (smsDraft.isNotEmpty()) {
                runOnUiThread {
                    binding.messageHolder.threadTypeMessage.setText(smsDraft)
                    binding.messageHolder.threadTypeMessage.setSelection(smsDraft.length)
                }
            }

            if (isChatShown) markThreadMessagesRead(threadId)
        }

        val bottomBarColor = getBottomBarColor()
        binding.messageHolder.root.setBackgroundColor(bottomBarColor)
        binding.shortCodeHolder.root.setBackgroundColor(bottomBarColor)
    }

    override fun onPause() {
        super.onPause()
        sendPendingMessageNow()
        stopVoiceNote(keep = false)
        readAloud?.stop()
        if (isChatShown && chatFlags.isLocked(threadId)) ChatLock.markUnlocked(threadId)
        saveDraftMessage()
        bus?.post(Events.RefreshConversations())
        isActivityVisible = false
    }

    override fun onStop() {
        super.onStop()
        AudioPlayerManager.release()
        saveDraftMessage()
    }

    override fun onBackPressedCompat(): Boolean {
        isAttachmentPickerVisible = false
        return if (binding.messageHolder.attachmentPickerHolder.isVisible()) {
            hideAttachmentPicker()
            true
        } else {
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        readAloud?.shutdown()
        readAloud = null
        voiceTranscriber?.cancel()
        bus?.unregister(this)
    }

    private fun saveDraftMessage() {
        val draftMessage = binding.messageHolder.threadTypeMessage.value
        ensureBackgroundThread {
            if (draftMessage.isNotEmpty() && getAttachmentSelections().isEmpty()) {
                saveSmsDraft(draftMessage, threadId)
            } else {
                deleteSmsDraft(threadId)
            }
        }
    }

    private fun refreshMenuItems() {
        val firstPhoneNumber = participants.firstOrNull()?.phoneNumbers?.firstOrNull()?.value
        val archiveAvailable = config.isArchiveAvailable
        binding.threadToolbar.menu.apply {
            findItem(R.id.delete).isVisible = threadItems.isNotEmpty()
            findItem(R.id.restore).isVisible = threadItems.isNotEmpty() && isRecycleBin
            findItem(R.id.archive).isVisible =
                threadItems.isNotEmpty() && conversation?.isArchived == false && !isRecycleBin && archiveAvailable
            findItem(R.id.unarchive).isVisible =
                threadItems.isNotEmpty() && conversation?.isArchived == true && !isRecycleBin && archiveAvailable
            findItem(R.id.rename_conversation).isVisible =
                participants.size > 1 && conversation != null && !isRecycleBin
            findItem(R.id.conversation_details).isVisible = conversation != null && !isRecycleBin
            findItem(R.id.block_number).title =
                getString(org.fossify.commons.R.string.block_number)
            findItem(R.id.block_number).isVisible = !isRecycleBin

            val flags = chatFlags
            val canFlag = threadItems.isNotEmpty() && !isRecycleBin
            val hidden = flags.isHidden(threadId)
            findItem(R.id.lock_chat).isVisible = canFlag && !flags.isLocked(threadId)
            findItem(R.id.unlock_chat).isVisible = canFlag && flags.isLocked(threadId) && !hidden
            findItem(R.id.hide_chat).isVisible = canFlag && !hidden
            findItem(R.id.unhide_chat).isVisible = canFlag && hidden
            val oneNumber = participants.size == 1 && !isRecycleBin && threadItems.isNotEmpty()
            findItem(R.id.give_nickname).isVisible = oneNumber
            findItem(R.id.chat_sound).isVisible = oneNumber
            val muted = flags.isMuted(threadId)
            findItem(R.id.mute_chat).isVisible = canFlag && !muted
            findItem(R.id.unmute_chat).isVisible = canFlag && muted
            findItem(R.id.remind_no_reply).isVisible = canFlag && !isSpecialNumber() && !noReplyReminders.has(threadId)
            findItem(R.id.cancel_remind_no_reply).isVisible = canFlag && noReplyReminders.has(threadId)
            findItem(R.id.move_to_spam).isVisible = canFlag && !flags.isSpam(threadId)
            findItem(R.id.not_spam).isVisible = canFlag && flags.isSpam(threadId)
            findItem(R.id.dial_number).isVisible =
                participants.size == 1 && !isSpecialNumber() && !isRecycleBin
            findItem(R.id.manage_people).isVisible = !isSpecialNumber() && !isRecycleBin
            findItem(R.id.mark_as_unread).isVisible = threadItems.isNotEmpty() && !isRecycleBin

            // allow saving number in cases when we don't have it stored yet
            findItem(R.id.add_number_to_contact).isVisible =
                participants.size == 1 && participants.first().name == firstPhoneNumber && !isRecycleBin
            findItem(R.id.copy_number).isVisible =
                participants.size == 1 && !firstPhoneNumber.isNullOrEmpty() && !isRecycleBin
        }
    }

    private fun setupOptionsMenu() {
        binding.threadToolbar.setOnMenuItemClickListener { menuItem ->
            if (participants.isEmpty()) return@setOnMenuItemClickListener true
            return@setOnMenuItemClickListener handleMenuItemAction(menuItem)
        }
    }

    private fun handleMenuItemAction(menuItem: MenuItem): Boolean {
        when (menuItem.itemId) {
            R.id.block_number -> blockNumber()
            R.id.delete -> askConfirmDelete()
            R.id.restore -> askConfirmRestoreAll()
            R.id.archive -> archiveConversation()
            R.id.unarchive -> unarchiveConversation()
            R.id.rename_conversation -> renameConversation()
            R.id.chat_look -> launchChatLook(threadId)
            R.id.lock_chat -> lockChat()
            R.id.unlock_chat -> removeChatLock()
            R.id.hide_chat -> hideChat()
            R.id.unhide_chat -> unhideChat()
            R.id.mute_chat -> pickMuteTime()
            R.id.give_nickname -> askNickname()
            R.id.chat_sound -> pickChatSound()
            R.id.unmute_chat -> {
                chatFlags.setMuted(threadId, null)
                toast(R.string.chat_unmuted)
                refreshMenuItems()
            }
            R.id.remind_no_reply -> pickNoReplyTime(null)
            R.id.cancel_remind_no_reply -> {
                noReplyReminders.cancel(threadId)
                toast(R.string.no_reply_cancelled)
                refreshMenuItems()
            }
            R.id.move_to_spam -> setSpam(true)
            R.id.not_spam -> setSpam(false)
            R.id.photos_and_links -> launchChatGallery(threadId)
            R.id.conversation_details -> launchConversationDetails(threadId)
            R.id.add_number_to_contact -> addNumberToContact()
            R.id.copy_number -> copyNumberToClipboard()
            R.id.dial_number -> dialNumber()
            R.id.manage_people -> managePeople()
            R.id.mark_as_unread -> markAsUnread()
            else -> return false
        }

        return true
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (resultCode != Activity.RESULT_OK) return
        if (requestCode == PICK_SOUND_REQUEST) {
            // no sound picked means the user chose "Silent"
            val picked = resultData?.let {
                androidx.core.content.IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            personSounds.setSound(threadId, picked ?: Uri.EMPTY, chatTitle())
            toast(getString(R.string.sound_set, personSounds.soundName(threadId)))
            return
        }
        val data = resultData?.data
        messageToResend = null

        if (requestCode == EDIT_PHOTO_REQUEST) {
            val editedId = photoBeingEdited
            photoBeingEdited = null
            val edited = data
            if (editedId != null && edited != null) {
                getAttachmentsAdapter()?.replaceAttachment(
                    editedId,
                    AttachmentSelection(
                        id = edited.toString(),
                        uri = edited,
                        mimetype = "image/jpeg",
                        filename = edited.lastPathSegment.orEmpty(),
                        isPending = true
                    )
                )
                checkSendMessageAvailability()
            }
            return
        }

        if (requestCode == CAPTURE_PHOTO_INTENT && capturedImageUri != null) {
            addAttachment(capturedImageUri!!)
        } else if (data != null) {
            when (requestCode) {
                CAPTURE_VIDEO_INTENT,
                PICK_DOCUMENT_INTENT,
                CAPTURE_AUDIO_INTENT,
                PICK_PHOTO_INTENT,
                PICK_VIDEO_INTENT -> addAttachment(data)

                PICK_CONTACT_INTENT -> addContactAttachment(data)
                PICK_SAVE_FILE_INTENT -> saveAttachments(resultData)
                PICK_SAVE_DIR_INTENT -> saveAttachments(resultData)
            }
        }
    }

    private fun setupCachedMessages(callback: () -> Unit) {
        ensureBackgroundThread {
            messages = try {
                if (isRecycleBin) {
                    messagesDB.getThreadMessagesFromRecycleBin(threadId)
                } else {
                    if (config.useRecycleBin) {
                        messagesDB.getNonRecycledThreadMessages(threadId)
                    } else {
                        messagesDB.getThreadMessages(threadId)
                    }
                }
            } catch (e: Exception) {
                emptyList()
            }
            clearExpiredScheduledMessages(threadId, messages)
            // a scheduled text that is overdue stays visible, so it can be sent, changed or deleted
            messages = messages.toSortedMessages()
            if (messages.size > MESSAGES_LIMIT) {
                messages = messages.takeLast(MESSAGES_LIMIT)
            }

            setupParticipants()
            setupAdapter()

            runOnUiThread {
                if (messages.isEmpty() && !isSpecialNumber()) {
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
                    binding.messageHolder.threadTypeMessage.requestFocus()
                }

                setupThreadTitle()
                setupSIMSelector()
                updateMessageType()
                callback()
            }
        }
    }

    private fun setupThread(callback: () -> Unit) {
        if (conversation == null && isLaunchedFromShortcut) {
            if (isTaskRoot) {
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    startActivity(this)
                }
            }
            finish()
            return
        }
        val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        ensureBackgroundThread {
            privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)

            val cachedMessagesCode = messages.hashCode()
            if (!isRecycleBin) {
                messages = getMessages(threadId)
                if (config.useRecycleBin) {
                    val recycledMessages = messagesDB.getThreadMessagesFromRecycleBin(threadId)
                    messages = messages.filterNotInByKey(recycledMessages) { it.getStableId() }
                }
                messages = messages.toSortedMessages()
            }

            val providerParticipantsChanged = reconcileProviderParticipants()
            val hasParticipantWithoutName = participants.any { contact ->
                contact.phoneNumbers.map { it.normalizedNumber }.contains(contact.name)
            }

            try {
                if (canReuseLoadedThread(providerParticipantsChanged, cachedMessagesCode, hasParticipantWithoutName)) {
                    setupAdapter()
                    runOnUiThread { callback() }
                    return@ensureBackgroundThread
                }
            } catch (ignored: Exception) {
            }

            setupParticipants()

            // check if no participant came from a privately stored contact in Simple Contacts
            if (privateContacts.isNotEmpty()) {
                val senderNumbersToReplace = HashMap<String, String>()
                participants.filter { it.doesHavePhoneNumber(it.name) }.forEach { participant ->
                    privateContacts.firstOrNull { it.doesHavePhoneNumber(participant.phoneNumbers.first().normalizedNumber) }
                        ?.apply {
                            senderNumbersToReplace[participant.phoneNumbers.first().normalizedNumber] =
                                name
                            participant.name = name
                            participant.photoUri = photoUri
                        }
                }

                messages.forEach { message ->
                    if (senderNumbersToReplace.keys.contains(message.senderName)) {
                        message.senderName = senderNumbersToReplace[message.senderName]!!
                    }
                }
            }

            if (participants.isEmpty()) {
                val name = intent.getStringExtra(THREAD_TITLE) ?: ""
                val numbers = getPhoneNumbersFromIntent()
                if (numbers.isEmpty()) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    finish()
                    return@ensureBackgroundThread
                }

                numbers.forEach { number ->
                    val phoneNumber = PhoneNumber(number, 0, "", number)
                    val contact = SimpleContact(
                        rawId = number.hashCode(),
                        contactId = number.hashCode(),
                        name = if (numbers.size == 1) name.ifBlank { number } else number,
                        photoUri = "",
                        phoneNumbers = arrayListOf(phoneNumber),
                        birthdays = ArrayList(),
                        anniversaries = ArrayList()
                    )
                    participants.add(contact)
                }
            }

            if (!isRecycleBin) {
                messages.chunked(30).forEach { currentMessages ->
                    messagesDB.insertMessages(*currentMessages.toTypedArray())
                }
            }

            setupAdapter()
            runOnUiThread {
                setupThreadTitle()
                setupSIMSelector()
                callback()
            }
        }
    }

    private fun canReuseLoadedThread(
        providerParticipantsChanged: Boolean,
        cachedMessagesCode: Int,
        hasParticipantWithoutName: Boolean,
    ): Boolean {
        if (providerParticipantsChanged || participants.isEmpty() || hasParticipantWithoutName) {
            return false
        }

        return messages.hashCode() == cachedMessagesCode
    }

    private fun getOrCreateThreadAdapter(): ThreadAdapter {
        var currAdapter = binding.threadMessagesList.adapter
        if (currAdapter == null) {
            currAdapter = ThreadAdapter(
                activity = this,
                recyclerView = binding.threadMessagesList,
                itemClick = { handleItemClick(it) },
                isRecycleBin = isRecycleBin,
                deleteMessages = { messages, toRecycleBin, fromRecycleBin ->
                    deleteMessages(
                        messages,
                        toRecycleBin,
                        fromRecycleBin
                    )
                }
            )

            binding.threadMessagesList.adapter = currAdapter
            currAdapter.updateLook(chatLooks.resolve(threadId), useChatPhoto = participants.size == 1)
            currAdapter.onMessageTool = { menuId, selected -> handleMessageTool(menuId, selected) }
            currAdapter.onShowWords = { audio, show -> showWordsFor(audio, show) }
            currAdapter.badgeVersion = { badgeVersion }
            currAdapter.badgeFor = { message ->
                listOfNotNull(
                    reactionBadges[message.getStableId()],
                    if (starStore.isStarred(message)) STAR else null,
                ).joinToString(" ")
            }
        }
        return currAdapter as ThreadAdapter
    }

    /** Draws this chat's own look: background colour or photo here, bubbles and text in the adapter. */
    private fun applyChatLook() {
        val look = chatLooks.resolve(threadId)
        binding.threadBackgroundImage.apply {
            val photo = look.backgroundPhoto
            val color = look.backgroundColor
            if (photo != null) {
                beVisible()
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(Color.argb(look.photoDim * MAX_ALPHA / PERCENT, 0, 0, 0))
                if (!isDestroyed && !isFinishing) {
                    Glide.with(this@ThreadActivity).load(photo).centerCrop().into(this)
                }
            } else if (color != null) {
                beVisible()
                clearColorFilter()
                setImageDrawable(null)
                setBackgroundColor(color)
            } else {
                setImageDrawable(null)
                beGone()
            }
        }
        (binding.threadMessagesList.adapter as? ThreadAdapter)
            ?.updateLook(look, useChatPhoto = participants.size == 1)
    }

    private fun setupAdapter() {
        val latestThreadItems = getThreadItems()

        runOnUiThread {
            threadItems = latestThreadItems
            refreshMenuItems()
            getOrCreateThreadAdapter().apply {
                val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
                val lastPosition = itemCount - 1
                val lastVisiblePosition = layoutManager.findLastVisibleItemPosition()
                val shouldScrollToBottom =
                    currentList.lastOrNull() != latestThreadItems.lastOrNull() &&
                            lastPosition - lastVisiblePosition == 1
                updateMessages(latestThreadItems, if (shouldScrollToBottom) lastPosition else -1)
            }
        }

        SimpleContactsHelper(this).getAvailableContacts(false) { contacts ->
            contacts.addAll(privateContacts)
            runOnUiThread {
                val adapter = AutoCompleteTextViewAdapter(this, contacts)
                binding.addContactOrNumber.setAdapter(adapter)
                binding.addContactOrNumber.imeOptions = EditorInfo.IME_ACTION_NEXT
                binding.addContactOrNumber.setOnItemClickListener { _, _, position, _ ->
                    val currContacts =
                        (binding.addContactOrNumber.adapter as AutoCompleteTextViewAdapter).resultList
                    val selectedContact = currContacts[position]
                    maybeShowNumberPickerDialog(selectedContact.phoneNumbers) { phoneNumber ->
                        val contactWithSelectedNumber = selectedContact.copy(
                            phoneNumbers = arrayListOf(phoneNumber)
                        )
                        addSelectedContact(contactWithSelectedNumber)
                    }
                }

                binding.addContactOrNumber.onTextChangeListener {
                    binding.confirmInsertedNumber.beVisibleIf(it.length > 2)
                }
            }
        }

        runOnUiThread {
            binding.confirmInsertedNumber.setOnClickListener {
                val number = binding.addContactOrNumber.value
                val phoneNumber = PhoneNumber(number, 0, "", number)
                val contact = SimpleContact(
                    rawId = number.hashCode(),
                    contactId = number.hashCode(),
                    name = number,
                    photoUri = "",
                    phoneNumbers = arrayListOf(phoneNumber),
                    birthdays = ArrayList(),
                    anniversaries = ArrayList()
                )
                addSelectedContact(contact)
            }
        }
    }

    private fun scrollToBottom() {
        val position = getOrCreateThreadAdapter().currentList.lastIndex
        if (position >= 0) {
            binding.threadMessagesList.smoothScrollToPosition(position)
        }
    }

    private fun setupScrollListener() {
        binding.threadMessagesList.onScroll(
            onScrolled = { dx, dy ->
                tryLoadMoreMessages()
                val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
                val lastVisibleItemPosition = layoutManager.findLastCompletelyVisibleItemPosition()
                val isCloseToBottom =
                    lastVisibleItemPosition >= getOrCreateThreadAdapter().itemCount - SCROLL_TO_BOTTOM_FAB_LIMIT
                val fab = binding.scrollToBottomFab
                if (isCloseToBottom) fab.hide() else fab.show()
            },
            onScrollStateChanged = { newState ->
                if (newState == RecyclerView.SCROLL_STATE_IDLE) tryLoadMoreMessages()
            }
        )
    }

    private fun handleItemClick(any: Any) {
        when {
            any is Message && any.isScheduled -> showScheduledMessageInfo(any)
            any is Message && any.body.isNotBlank() -> offerReadIt(any)
            any is ThreadError -> {
                binding.messageHolder.threadTypeMessage.setText(any.messageText)
                messageToResend = any.messageId
            }
        }
    }

    private fun deleteMessages(
        messagesToRemove: List<Message>,
        toRecycleBin: Boolean,
        fromRecycleBin: Boolean,
    ) {
        val messagesToRemoveSet = messagesToRemove.toSet()
        val deletePosition = threadItems.indexOf(messagesToRemove.first())
        messages = messages.toSortedMessages()
            .filterNot { it in messagesToRemoveSet }
        val latestThreadItems = getThreadItems()
        val hasMessages = messages.isNotEmpty()

        runOnUiThread {
            messagesToRemove.forEach { message ->
                message.attachment?.attachments?.forEach { AudioPlayerManager.release(it.getUri()) }
            }
            threadItems = latestThreadItems
            if (!hasMessages) {
                finish()
            } else {
                getOrCreateThreadAdapter().apply {
                    updateMessages(latestThreadItems, scrollPosition = deletePosition)
                    finishActMode()
                }
            }
        }

        messagesToRemove.forEach { message ->
            val messageId = message.id
            if (message.isScheduled) {
                deleteScheduledMessage(messageId)
                cancelScheduleSendPendingIntent(messageId)
            } else {
                if (toRecycleBin) {
                    moveMessageToRecycleBin(messageId)
                } else if (fromRecycleBin) {
                    restoreMessageFromRecycleBin(messageId)
                } else {
                    deleteMessage(messageId, message.isMMS)
                }
            }
        }
        updateLastConversationMessage(threadId)

        // move all scheduled messages to a temporary thread when there are no real messages left
        if (messages.isNotEmpty() && messages.all { it.isScheduled }) {
            val scheduledMessage = messages.last()
            val fakeThreadId = generateRandomId()
            createTemporaryThread(scheduledMessage, fakeThreadId, conversation)
            updateScheduledMessagesThreadId(messages, fakeThreadId)
            threadId = fakeThreadId
        }
    }

    private fun jumpToMessage(messageId: Long) {
        if (messages.any { it.id == messageId }) {
            val index = threadItems.indexOfFirst { (it as? Message)?.id == messageId }
            if (index != -1) binding.threadMessagesList.smoothScrollToPosition(index)
            return
        }

        ensureBackgroundThread {
            if (loadingOlderMessages) return@ensureBackgroundThread
            loadingOlderMessages = true
            isJumpingToMessage = true

            var cutoff = messages.toSortedMessages().firstOrNull()?.date ?: Int.MAX_VALUE
            var found = false
            var loops = 0

            // not the best solution, but this will do for now.
            while (!found && !allMessagesFetched) {
                if (fetchOlderMessages(cutoff).isEmpty() || loops >= 1000) break
                val messageSnapshot = messages.toSortedMessages()
                cutoff = messageSnapshot.first().date
                found = messageSnapshot.any { it.id == messageId }
                loops++
            }

            val latestThreadItems = getThreadItems()
            runOnUiThread {
                threadItems = latestThreadItems
                loadingOlderMessages = false
                val index = latestThreadItems.indexOfFirst { (it as? Message)?.id == messageId }
                getOrCreateThreadAdapter().updateMessages(
                    newMessages = latestThreadItems, scrollPosition = index, smoothScroll = true
                )
                isJumpingToMessage = false
            }
        }
    }

    private fun tryLoadMoreMessages() {
        if (isJumpingToMessage) return
        val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
        if (layoutManager.findFirstVisibleItemPosition() <= PREFETCH_THRESHOLD) {
            loadMoreMessages()
        }
    }

    private fun loadMoreMessages() {
        val messageSnapshot = messages.toSortedMessages()
        if (messageSnapshot.isEmpty() || allMessagesFetched || loadingOlderMessages) return
        loadingOlderMessages = true
        val cutoff = messageSnapshot.first().date
        ensureBackgroundThread {
            fetchOlderMessages(cutoff)
            val latestThreadItems = getThreadItems()
            runOnUiThread {
                threadItems = latestThreadItems
                loadingOlderMessages = false
                getOrCreateThreadAdapter().updateMessages(latestThreadItems)
            }
        }
    }

    private fun fetchOlderMessages(cutoff: Int): List<Message> {
        val olderFromProvider = getMessages(threadId, cutoff)
        val messageSnapshot = messages.toSortedMessages()
        val older = olderFromProvider.filterNotInByKey(messageSnapshot) { it.getStableId() }

        if (older.isEmpty()) {
            allMessagesFetched = true
            return older
        }

        messages = (older + messageSnapshot).toSortedMessages()
        return older
    }

    private fun loadConversation() {
        handlePermission(PERMISSION_READ_PHONE_STATE) { granted ->
            if (granted) {
                setupButtons()
                setupConversation()
                setupCachedMessages {
                    setupThread {
                        val searchedMessageId = intent.getLongExtra(SEARCHED_MESSAGE_ID, -1L)
                        intent.removeExtra(SEARCHED_MESSAGE_ID)
                        if (searchedMessageId != -1L) {
                            jumpToMessage(searchedMessageId)
                        }
                    }
                    setupScrollListener()
                }
            } else {
                finish()
            }
        }
    }

    private fun setupConversation() {
        ensureBackgroundThread {
            conversation = conversationsDB.getConversationWithThreadId(threadId)
        }
    }

    private fun setupButtons() = binding.apply {
        updateTextColors(threadHolder)
        val textColor = getProperTextColor()

        binding.messageHolder.apply {
            threadSendMessage.setTextColor(textColor)
            threadSendMessage.compoundDrawables.forEach {
                it?.applyColorFilter(textColor)
            }

            confirmManageContacts.applyColorFilter(textColor)
            threadAddAttachment.applyColorFilter(textColor)
            threadRecordVoice.applyColorFilter(textColor)

            val properPrimaryColor = getProperPrimaryColor()
            threadMessagesFastscroller.updateColors(properPrimaryColor)

            threadCharacterCounter.beVisibleIf(config.showCharacterCounter)
            threadCharacterCounter.setTextSize(TypedValue.COMPLEX_UNIT_PX, getTextSize())

            threadTypeMessage.setTextSize(TypedValue.COMPLEX_UNIT_PX, getTextSize())
            threadSendMessage.setOnClickListener {
                sendWithUndo()
            }

            threadSendMessage.setOnLongClickListener {
                if (!isScheduledMessage) {
                    launchScheduleSendDialog()
                }
                true
            }

            threadSendMessage.isClickable = false
            threadTypeMessage.onTextChangeListener {
                messageToResend = null
                checkSendMessageAvailability()
                val messageString = if (config.useSimpleCharacters) {
                    it.normalizeString()
                } else {
                    it
                }
                val messageLength = SmsMessage.calculateLength(messageString, false)
                @SuppressLint("SetTextI18n")
                threadCharacterCounter.text = "${messageLength[2]}/${messageLength[0]}"
            }

            if (config.sendOnEnter) {
                threadTypeMessage.inputType = EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES
                threadTypeMessage.imeOptions = EditorInfo.IME_ACTION_SEND
                threadTypeMessage.setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_SEND) {
                        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                        return@setOnEditorActionListener true
                    }
                    false
                }

                threadTypeMessage.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP) {
                        sendWithUndo()
                        return@setOnKeyListener true
                    }
                    false
                }
            }

            confirmManageContacts.setOnClickListener {
                hideKeyboard()
                threadAddContacts.beGone()

                val numbers = HashSet<String>()
                participants.forEach { contact ->
                    contact.phoneNumbers.forEach {
                        numbers.add(it.normalizedNumber)
                    }
                }

                val newThreadId = getThreadId(numbers)
                if (threadId != newThreadId) {
                    hideKeyboard()
                    Intent(this@ThreadActivity, ThreadActivity::class.java).apply {
                        putExtra(THREAD_ID, newThreadId)
                        putExtra(THREAD_NUMBER, Gson().toJson(numbers))
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        startActivity(this)
                    }
                }
            }

            threadTypeMessage.setText(intent.getStringExtra(THREAD_TEXT))
            setupVoiceNoteButton()
            threadAddAttachment.setOnClickListener {
                if (attachmentPickerHolder.isVisible()) {
                    isAttachmentPickerVisible = false
                    hideAttachmentPicker()
                    window.insetsController(binding.messageHolder.threadTypeMessage)
                        .show(WindowInsetsCompat.Type.ime())
                } else {
                    isAttachmentPickerVisible = true
                    showAttachmentPicker()
                    window.insetsController(binding.messageHolder.threadTypeMessage)
                        .hide(WindowInsetsCompat.Type.ime())
                }
                binding.messageHolder.threadTypeMessage.requestApplyInsets()
            }

            if (intent.extras?.containsKey(THREAD_ATTACHMENT_URI) == true) {
                val uri = intent.getStringExtra(THREAD_ATTACHMENT_URI)!!.toUri()
                addAttachment(uri)
            } else if (intent.extras?.containsKey(THREAD_ATTACHMENT_URIS) == true) {
                (intent.getSerializableExtra(THREAD_ATTACHMENT_URIS) as? ArrayList<Uri>)?.forEach {
                    addAttachment(it)
                }
            }
            scrollToBottomFab.setOnClickListener {
                scrollToBottom()
            }
            scrollToBottomFab.backgroundTintList = ColorStateList.valueOf(getBottomBarColor())
            scrollToBottomFab.applyColorFilter(textColor)
        }

        setupScheduleSendUi()
    }

    private fun askForExactAlarmPermissionIfNeeded(callback: () -> Unit = {}) {
        if (isSPlus()) {
            val alarmManager: AlarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
            if (alarmManager.canScheduleExactAlarms()) {
                callback()
            } else {
                PermissionRequiredDialog(
                    activity = this,
                    textId = org.fossify.commons.R.string.allow_alarm_scheduled_messages,
                    positiveActionCallback = {
                        openRequestExactAlarmSettings(BuildConfig.APPLICATION_ID)
                    },
                )
            }
        } else {
            callback()
        }
    }

    private fun hasOnlyScheduledMessages(): Boolean {
        return messages.isNotEmpty() && messages.all { it.isScheduled }
    }

    private fun getProviderThreadParticipants(): ArrayList<SimpleContact>? {
        if (isRecycleBin || threadId <= 0L || hasOnlyScheduledMessages()) {
            return null
        }

        return getThreadParticipants(threadId, null).takeIf { it.isNotEmpty() }
    }

    private fun reconcileProviderParticipants(): Boolean {
        val providerParticipants = getProviderThreadParticipants() ?: return false
        val participantsChanged = participants.getAddresses() != providerParticipants.getAddresses()
        participants = providerParticipants

        if (participantsChanged) {
            runOnUiThread {
                maybeDisableShortCodeReply()
            }
        }

        return participantsChanged
    }

    private fun setupParticipants() {
        if (participants.isEmpty()) {
            participants = if (messages.isEmpty()) {
                val intentNumbers = getPhoneNumbersFromIntent()
                val participants = getThreadParticipants(threadId, null)
                fixParticipantNumbers(participants, intentNumbers)
            } else {
                getProviderThreadParticipants() ?: messages.first().participants
            }
            runOnUiThread {
                maybeDisableShortCodeReply()
            }
        }
    }

    private fun isSpecialNumber(): Boolean {
        val addresses = participants.getAddresses()
        return addresses.any { isShortCodeWithLetters(it) }
    }

    private fun maybeDisableShortCodeReply() {
        if (isSpecialNumber() && !isRecycleBin) {
            currentFocus?.clearFocus()
            hideKeyboard()
            binding.messageHolder.threadTypeMessage.text?.clear()
            binding.messageHolder.root.beGone()
            binding.shortCodeHolder.root.beVisible()
            val textColor = getProperTextColor()
            binding.shortCodeHolder.replyDisabledText.setTextColor(textColor)
            binding.shortCodeHolder.replyDisabledInfo.apply {
                applyColorFilter(textColor)
                setOnClickListener {
                    InvalidNumberDialog(
                        activity = this@ThreadActivity,
                        text = getString(R.string.invalid_short_code_desc)
                    )
                }
                tooltipText = getString(org.fossify.commons.R.string.more_info)
            }
        }
    }

    private fun setupThreadTitle() {
        val title = conversation?.title
        binding.threadToolbar.title = if (!title.isNullOrEmpty()) {
            title
        } else {
            participants.getThreadTitle()
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupSIMSelector() {
        val availableSIMs = subscriptionManagerCompat().activeSubscriptionInfoList ?: return
        if (availableSIMs.size > 1) {
            availableSIMs.forEachIndexed { index, subscriptionInfo ->
                var label = subscriptionInfo.displayName?.toString() ?: ""
                if (subscriptionInfo.number?.isNotEmpty() == true) {
                    label += " (${subscriptionInfo.number})"
                }
                val simCard = SIMCard(index + 1, subscriptionInfo.subscriptionId, label)
                availableSIMCards.add(simCard)
            }

            val numbers = ArrayList<String>()
            participants.forEach { contact ->
                contact.phoneNumbers.forEach {
                    numbers.add(it.normalizedNumber)
                }
            }

            if (numbers.isEmpty()) {
                return
            }

            currentSIMCardIndex = getProperSimIndex(availableSIMs, numbers)
            binding.messageHolder.threadSelectSimIcon.applyColorFilter(getProperTextColor())
            binding.messageHolder.threadSelectSimIcon.beVisible()
            binding.messageHolder.threadSelectSimNumber.beVisible()

            if (availableSIMCards.isNotEmpty()) {
                binding.messageHolder.threadSelectSimIcon.setOnClickListener {
                    currentSIMCardIndex = (currentSIMCardIndex + 1) % availableSIMCards.size
                    val currentSIMCard = availableSIMCards[currentSIMCardIndex]
                    @SuppressLint("SetTextI18n")
                    binding.messageHolder.threadSelectSimNumber.text = currentSIMCard.id.toString()
                    val currentSubscriptionId = currentSIMCard.subscriptionId
                    numbers.forEach {
                        config.saveUseSIMIdAtNumber(it, currentSubscriptionId)
                    }
                    toast(currentSIMCard.label)
                }
            }

            binding.messageHolder.threadSelectSimNumber.setTextColor(
                getProperTextColor().getContrastColor()
            )
            try {
                @SuppressLint("SetTextI18n")
                binding.messageHolder.threadSelectSimNumber.text =
                    (availableSIMCards[currentSIMCardIndex].id).toString()
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getProperSimIndex(
        availableSIMs: MutableList<SubscriptionInfo>,
        numbers: List<String>,
    ): Int {
        val userPreferredSimId = config.getUseSIMIdAtNumber(numbers.first())
        val userPreferredSimIdx =
            availableSIMs.indexOfFirstOrNull { it.subscriptionId == userPreferredSimId }

        val lastMessage = messages.lastOrNull()
        val senderPreferredSimIdx = if (lastMessage?.isReceivedMessage() == true) {
            availableSIMs.indexOfFirstOrNull { it.subscriptionId == lastMessage.subscriptionId }
        } else {
            null
        }

        val defaultSmsSubscriptionId = SmsManager.getDefaultSmsSubscriptionId()
        val systemPreferredSimIdx = if (defaultSmsSubscriptionId >= 0) {
            availableSIMs.indexOfFirstOrNull { it.subscriptionId == defaultSmsSubscriptionId }
        } else {
            null
        }

        return userPreferredSimIdx ?: senderPreferredSimIdx ?: systemPreferredSimIdx ?: 0
    }

    private fun blockNumber() {
        val numbers = participants.getAddresses()
        val numbersString = TextUtils.join(", ", numbers)
        val question = String.format(
            resources.getString(org.fossify.commons.R.string.block_confirmation),
            numbersString
        )

        ConfirmationDialog(this, question) {
            ensureBackgroundThread {
                numbers.forEach {
                    addBlockedNumber(it)
                }
                refreshConversations()
                finish()
            }
        }
    }

    private fun askConfirmDelete() {
        val confirmationMessage = R.string.delete_whole_conversation_confirmation
        ConfirmationDialog(this, getString(confirmationMessage)) {
            ensureBackgroundThread {
                if (isRecycleBin) {
                    emptyMessagesRecycleBinForConversation(threadId)
                } else {
                    deleteConversation(threadId)
                }
                runOnUiThread {
                    refreshConversations()
                    finish()
                }
            }
        }
    }

    private fun askConfirmRestoreAll() {
        ConfirmationDialog(this, getString(R.string.restore_whole_conversation_confirmation)) {
            ensureBackgroundThread {
                restoreAllMessagesFromRecycleBinForConversation(threadId)
                runOnUiThread {
                    refreshConversations()
                    finish()
                }
            }
        }
    }

    private fun archiveConversation() {
        ensureBackgroundThread {
            updateConversationArchivedStatus(threadId, true)
            runOnUiThread {
                refreshConversations()
                finish()
            }
        }
    }

    private fun unarchiveConversation() {
        ensureBackgroundThread {
            updateConversationArchivedStatus(threadId, false)
            runOnUiThread {
                refreshConversations()
                finish()
            }
        }
    }

    private fun dialNumber() {
        val phoneNumber = participants.first().phoneNumbers.first().normalizedNumber
        dialNumber(phoneNumber)
    }

    private fun copyNumberToClipboard() {
        val phoneNumber = conversation?.phoneNumber
            ?.ifEmpty { participants.firstOrNull()?.phoneNumbers?.firstOrNull()?.value }
            ?: return
        copyToClipboard(phoneNumber)
    }

    private fun managePeople() {
        if (binding.threadAddContacts.isVisible()) {
            hideKeyboard()
            binding.threadAddContacts.beGone()
        } else {
            showSelectedContacts()
            binding.threadAddContacts.beVisible()
            binding.addContactOrNumber.requestFocus()
            showKeyboard(binding.addContactOrNumber)
        }
    }

    private fun showSelectedContacts() {
        val properPrimaryColor = getProperPrimaryColor()

        val views = ArrayList<View>()
        participants.forEach { contact ->
            ItemSelectedContactBinding.inflate(layoutInflater).apply {
                val selectedContactBg =
                    AppCompatResources.getDrawable(
                        this@ThreadActivity,
                        R.drawable.item_selected_contact_background
                    )
                (selectedContactBg as LayerDrawable).findDrawableByLayerId(R.id.selected_contact_bg)
                    .applyColorFilter(properPrimaryColor)
                selectedContactHolder.background = selectedContactBg

                selectedContactName.text = contact.name
                selectedContactName.setTextColor(properPrimaryColor.getContrastColor())
                selectedContactRemove.applyColorFilter(properPrimaryColor.getContrastColor())

                selectedContactRemove.setOnClickListener {
                    if (contact.rawId != participants.first().rawId) {
                        removeSelectedContact(contact.rawId)
                    }
                }
                views.add(root)
            }
        }
        showSelectedContact(views)
    }

    private fun addSelectedContact(contact: SimpleContact) {
        binding.addContactOrNumber.setText("")
        if (participants.map { it.rawId }.contains(contact.rawId)) {
            return
        }

        participants.add(contact)
        showSelectedContacts()
        updateMessageType()
    }

    private fun markAsUnread() {
        ensureBackgroundThread {
            conversationsDB.markUnread(threadId)
            markThreadMessagesUnread(threadId)
            runOnUiThread {
                finish()
                bus?.post(Events.RefreshConversations())
            }
        }
    }

    private fun addNumberToContact() {
        val phoneNumber =
            participants.firstOrNull()?.phoneNumbers?.firstOrNull()?.normalizedNumber ?: return
        Intent().apply {
            action = Intent.ACTION_INSERT_OR_EDIT
            type = "vnd.android.cursor.item/contact"
            putExtra(KEY_PHONE, phoneNumber)
            launchActivityIntent(this)
        }
    }

    private fun renameConversation() {
        RenameConversationDialog(this, conversation!!) { title ->
            ensureBackgroundThread {
                conversation = renameConversation(conversation!!, newTitle = title)
                runOnUiThread {
                    setupThreadTitle()
                }
            }
        }
    }

    private fun shouldShowThreadDateTime(
        message: Message,
        prevDateTime: Int,
        prevSIMId: Int,
    ): Boolean {
        val isSentFromDifferentKnownSIM =
            prevSIMId != -1 && message.subscriptionId != -1 && prevSIMId != message.subscriptionId
        return message.date - prevDateTime > MIN_DATE_TIME_DIFF_SECS || isSentFromDifferentKnownSIM
    }

    @SuppressLint("MissingPermission")
    private fun getThreadItems(): List<ThreadItem> {
        if (isFinishing) {
            return emptyList()
        }

        val messageSnapshot = messages.toSortedMessages()
        val items = ArrayList<ThreadItem>()

        // texts such as: Loved “see you at 6” are shown as an emoji under the text they are about
        val reactions = Reactions.collect(messageSnapshot)
        if (reactions.badges != reactionBadges) {
            reactionBadges = reactions.badges
            badgeVersion++
        }

        val subscriptionIdToSimId = HashMap<Int, String>()
        subscriptionIdToSimId[-1] = "?"
        subscriptionManagerCompat().activeSubscriptionInfoList?.forEachIndexed { index, subscriptionInfo ->
            subscriptionIdToSimId[subscriptionInfo.subscriptionId] = "${index + 1}"
        }

        var prevDateTime = 0
        var prevSIMId = -2
        var hadUnreadItems = false
        // texts only count as read while the chat is really on screen (not behind Home, not still locked)
        val canMarkRead = isActivityVisible && isChatShown
        val cnt = messageSnapshot.size
        for (i in 0 until cnt) {
            val message = messageSnapshot.getOrNull(i) ?: continue
            if (message.getStableId() in reactions.hidden) {
                if (!message.read && canMarkRead) {
                    hadUnreadItems = true
                    markMessageRead(message.id, message.isMMS)
                    conversationsDB.markRead(threadId)
                }
                continue
            }
            // do not show the date/time above every message, only if the difference between the 2 messages is at least MIN_DATE_TIME_DIFF_SECS,
            // or if the message is sent from a different SIM
            if (shouldShowThreadDateTime(message, prevDateTime, prevSIMId)) {
                val simCardID = subscriptionIdToSimId[message.subscriptionId] ?: "?"
                items.add(ThreadDateTime(message.date, simCardID))
                prevDateTime = message.date
            }
            items.add(message)

            if (message.type == Telephony.Sms.MESSAGE_TYPE_FAILED) {
                items.add(ThreadError(message.id, message.body))
            }

            if (message.type == Telephony.Sms.MESSAGE_TYPE_OUTBOX) {
                items.add(ThreadSending(message.id))
            }

            if (!message.read && canMarkRead) {
                hadUnreadItems = true
                markMessageRead(message.id, message.isMMS)
                conversationsDB.markRead(threadId)
            }

            if (i == cnt - 1 && (message.type == Telephony.Sms.MESSAGE_TYPE_SENT)) {
                items.add(
                    ThreadSent(
                        messageId = message.id,
                        delivered = message.status == Telephony.Sms.STATUS_COMPLETE
                    )
                )
            }
            prevSIMId = message.subscriptionId
        }

        if (hadUnreadItems) {
            bus?.post(Events.RefreshConversations())
        }

        return items
    }

    private fun launchActivityForResult(
        intent: Intent,
        requestCode: Int,
        @StringRes error: Int = org.fossify.commons.R.string.no_app_found,
    ) {
        hideKeyboard()
        try {
            startActivityForResult(intent, requestCode)
        } catch (e: ActivityNotFoundException) {
            showErrorToast(getString(error))
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    private fun getAttachmentsDir(): File {
        return File(cacheDir, "attachments").apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    private fun launchCapturePhotoIntent() {
        val imageFile = File.createTempFile("attachment_", ".jpg", getAttachmentsDir())
        capturedImageUri = getMyFileUri(imageFile)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, capturedImageUri)
        }
        launchActivityForResult(intent, CAPTURE_PHOTO_INTENT)
    }

    private fun launchCaptureVideoIntent() {
        val intent = Intent(MediaStore.ACTION_VIDEO_CAPTURE)
        launchActivityForResult(intent, CAPTURE_VIDEO_INTENT)
    }

    private fun launchCaptureAudioIntent() {
        val intent = Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION)
        launchActivityForResult(intent, CAPTURE_AUDIO_INTENT)
    }

    private fun launchGetContentIntent(mimeTypes: Array<String>, requestCode: Int) {
        Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            launchActivityForResult(this, requestCode)
        }
    }

    private fun launchPickContactIntent() {
        Intent(Intent.ACTION_PICK).apply {
            type = ContactsContract.Contacts.CONTENT_TYPE
            launchActivityForResult(this, PICK_CONTACT_INTENT)
        }
    }

    private fun addContactAttachment(contactUri: Uri) {
        ensureBackgroundThread {
            val contact = ContactsHelper(this).getContactFromUri(contactUri)
            if (contact != null) {
                val outputFile = File(getAttachmentsDir(), "${contact.contactId}.vcf")
                val outputStream = outputFile.outputStream()

                VcfExporter().exportContacts(
                    activity = this,
                    outputStream = outputStream,
                    contacts = arrayListOf(contact),
                    showExportingToast = false,
                ) {
                    if (it == ExportResult.EXPORT_OK) {
                        val vCardUri = getMyFileUri(outputFile)
                        runOnUiThread {
                            addAttachment(vCardUri)
                        }
                    } else {
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                    }
                }
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun getAttachmentsAdapter(): AttachmentsAdapter? {
        val adapter = binding.messageHolder.threadAttachmentsRecyclerview.adapter
        return adapter as? AttachmentsAdapter
    }

    private fun getAttachmentSelections() = getAttachmentsAdapter()?.attachments ?: emptyList()

    private fun addAttachment(uri: Uri) {
        val id = uri.toString()
        if (getAttachmentSelections().any { it.id == id }) {
            toast(R.string.duplicate_item_warning)
            return
        }

        val mimeType = contentResolver.getType(uri)
        if (mimeType == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        val isImage = mimeType.isImageMimeType()
        val isGif = mimeType.isGifMimeType()
        if (isGif || !isImage) {
            // is it assumed that images will always be compressed below the max MMS size limit
            val fileSize = getFileSizeFromUri(uri)
            val mmsFileSizeLimit = config.mmsFileSizeLimit
            if (mmsFileSizeLimit != FILE_SIZE_NONE && fileSize > mmsFileSizeLimit) {
                toast(R.string.attachment_sized_exceeds_max_limit, length = Toast.LENGTH_LONG)
                return
            }
        }

        var adapter = getAttachmentsAdapter()
        if (adapter == null) {
            adapter = AttachmentsAdapter(
                activity = this,
                recyclerView = binding.messageHolder.threadAttachmentsRecyclerview,
                onAttachmentsRemoved = {
                    binding.messageHolder.threadAttachmentsRecyclerview.beGone()
                    checkSendMessageAvailability()
                },
                onReady = { checkSendMessageAvailability() },
                onEditPhoto = { photo -> editPhoto(photo) },
            )
            binding.messageHolder.threadAttachmentsRecyclerview.adapter = adapter
        }
        if (isImage && !isGif && !config.photoEditHintShown) {
            config.photoEditHintShown = true
            toast(R.string.photo_edit_hint, Toast.LENGTH_LONG)
        }

        binding.messageHolder.threadAttachmentsRecyclerview.beVisible()
        val attachment = AttachmentSelection(
            id = id,
            uri = uri,
            mimetype = mimeType,
            filename = getFilenameFromUri(uri),
            isPending = isImage && !isGif
        )
        adapter.addAttachment(attachment)
        checkSendMessageAvailability()
    }

    private var photoBeingEdited: String? = null

    /** Opens a photo from the message box for cropping or turning. The original photo is left as it is. */
    private fun editPhoto(photo: AttachmentSelection) {
        photoBeingEdited = photo.id
        val intent = Intent(this, PhotoEditActivity::class.java)
            .setData(photo.uri)
            .addFlags(FLAG_GRANT_READ_URI_PERMISSION)
        startActivityForResult(intent, EDIT_PHOTO_REQUEST)
    }

    private fun saveAttachments(resultData: Intent) {
        applicationContext.contentResolver.takePersistableUriPermission(
            resultData.data!!, FLAG_GRANT_READ_URI_PERMISSION or FLAG_GRANT_WRITE_URI_PERMISSION
        )
        val destinationUri = resultData.data ?: return
        ensureBackgroundThread {
            try {
                if (DocumentsContract.isTreeUri(destinationUri)) {
                    val outputDir = DocumentFile.fromTreeUri(this, destinationUri)
                        ?: return@ensureBackgroundThread
                    pendingAttachmentsToSave?.forEach { attachment ->
                        val documentFile = outputDir.createFile(
                            attachment.mimetype,
                            attachment.filename.takeIf { it.isNotBlank() }
                                ?: attachment.uriString.getFilenameFromPath()
                        ) ?: return@forEach
                        copyToUri(src = attachment.getUri(), dst = documentFile.uri)
                    }
                } else {
                    copyToUri(pendingAttachmentsToSave!!.first().getUri(), resultData.data!!)
                }

                toast(org.fossify.commons.R.string.file_saved)
            } catch (e: Exception) {
                showErrorToast(e)
            } finally {
                pendingAttachmentsToSave = null
            }
        }
    }

    private fun checkSendMessageAvailability() {
        binding.messageHolder.apply {
            if (threadTypeMessage.text!!.isNotEmpty() || (getAttachmentSelections().isNotEmpty() && !getAttachmentSelections().any { it.isPending })) {
                threadSendMessage.isEnabled = true
                threadSendMessage.isClickable = true
                threadSendMessage.alpha = 0.9f
            } else {
                threadSendMessage.isEnabled = false
                threadSendMessage.isClickable = false
                threadSendMessage.alpha = 0.4f
            }
        }

        updateMessageType()
    }

    /**
     * Undo send: the text waits a few seconds with an Undo button before it really goes.
     * Leaving the chat sends it straight away. Undo leaves it in the box. A second tap on send
     * while a text waits does nothing, so a double tap can never skip the Undo time.
     */
    private fun sendWithUndo() {
        if (pendingSend != null) return

        val hasSomethingToSend = binding.messageHolder.threadTypeMessage.value.isNotEmpty() ||
            getAttachmentSelections().isNotEmpty()
        if (isScheduledMessage || !hasSomethingToSend) {
            sendMessage()
            return
        }
        startSendCountdown(lockMessageBox = true) { sendMessage() }
    }

    /**
     * Waits the Undo time before [send] really runs. While a text waits, the message box, the
     * attach button and the microphone are locked, so exactly what was on screen when send was
     * tapped is what goes out: nothing typed or attached afterwards can slip in with it.
     */
    private fun startSendCountdown(lockMessageBox: Boolean, send: () -> Unit) {
        // one thing waits at a time; whatever is tapped while it waits is ignored, never sent early
        if (pendingSend != null) return
        val seconds = config.undoSendSeconds
        if (seconds <= 0) {
            send()
            return
        }

        // The wait is timed here, not by the bar on screen: the bar only shows it. So swiping the
        // bar away, or another bar covering it, can neither send the text early nor lose it.
        pendingSend = send
        pendingSendDeadline = android.os.SystemClock.elapsedRealtime() + seconds * MILLIS_IN_SECOND
        if (lockMessageBox) setMessageBoxLocked(true)
        sendTimer.postDelayed(sendWhenTimeIsUp, seconds * MILLIS_IN_SECOND.toLong())
        showUndoBar(seconds)
    }

    private fun showUndoBar(seconds: Int) {
        val text = resources.getQuantityString(R.plurals.sending_in_seconds, seconds, seconds)
        val bar = Snackbar.make(binding.threadCoordinator, text, Snackbar.LENGTH_INDEFINITE)
        bar.anchorView = binding.messageHolder.root
        bar.setAction(R.string.undo) { cancelPendingSend() }
        bar.addCallback(object : Snackbar.Callback() {
            override fun onDismissed(transientBottomBar: Snackbar, event: Int) {
                if (undoSendBar !== bar) return
                undoSendBar = null
                // something else pushed the bar off screen while the text still waits: put Undo back
                val left = ((pendingSendDeadline - android.os.SystemClock.elapsedRealtime() + MILLIS_IN_SECOND - 1) / MILLIS_IN_SECOND).toInt()
                val pushedAway = event == Snackbar.Callback.DISMISS_EVENT_CONSECUTIVE || event == Snackbar.Callback.DISMISS_EVENT_MANUAL
                if (pendingSend != null && pushedAway && left > 0 && isActivityVisible && !isDestroyed) showUndoBar(left)
            }
        })
        undoSendBar = bar
        bar.show()
    }

    /** Undo: stops the waiting text at once. Nothing can send it after this. */
    private fun cancelPendingSend() {
        sendTimer.removeCallbacks(sendWhenTimeIsUp)
        pendingSend = null
        val bar = undoSendBar
        undoSendBar = null
        bar?.dismiss()
        setMessageBoxLocked(false)
    }

    /** Sends the waiting text now: when its time is up, or when the chat is left. */
    private fun sendPendingMessageNow() {
        val action = pendingSend ?: return
        sendTimer.removeCallbacks(sendWhenTimeIsUp)
        pendingSend = null
        val bar = undoSendBar
        undoSendBar = null
        bar?.dismiss()
        setMessageBoxLocked(false)
        if (!isDestroyed) action.invoke()
    }

    private fun setMessageBoxLocked(locked: Boolean) = binding.messageHolder.apply {
        if (locked && isAttachmentPickerVisible) {
            isAttachmentPickerVisible = false
            hideAttachmentPicker()
        }
        val alpha = if (locked) LOCKED_BUTTON_ALPHA else 1f
        // The box stays focused (so the keyboard stays open) but ignores typing and pasting.
        if (locked && unlockedBoxFilters == null) {
            unlockedBoxFilters = threadTypeMessage.filters
            threadTypeMessage.filters = arrayOf(
                android.text.InputFilter { _, _, _, dest, dstart, dend -> dest.subSequence(dstart, dend) }
            )
        } else if (!locked) {
            unlockedBoxFilters?.let { threadTypeMessage.filters = it }
            unlockedBoxFilters = null
        }
        threadAddAttachment.isEnabled = !locked
        threadAddAttachment.alpha = alpha
        threadRecordVoice.isEnabled = !locked
        threadRecordVoice.alpha = alpha
    }

    // ------------------------------------------------------------------ Read it

    /**
     * Tapping a text shows big pills for what can be done with it: Read it, React, Star, Remind me
     * and, for sign-in codes, Copy code. Nothing happens until a pill is tapped; nothing is ever read
     * out or sent without that tap.
     */
    private fun offerReadIt(message: Message) {
        if (pendingSend != null) return
        readItBar?.dismiss()
        textPills?.dismiss()
        val ui = PillUi(this)
        val sheet = BottomSheetDialog(this)
        val density = resources.displayMetrics.density
        val radius = SHEET_RADIUS_DP * density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (SHEET_PADDING_DP * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(getProperBackgroundColor())
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
        }
        ui.note(box, getString(R.string.text_pills_title))

        val actions = mutableListOf<Pair<String, () -> Unit>>()
        fun add(label: Int, action: () -> Unit) {
            actions += getString(label) to action
        }
        add(R.string.read_it) { readOut(message) }
        if (!message.isScheduled) {
            add(R.string.react) { pickReaction(message) }
            val starred = starStore.isStarred(message)
            add(if (starred) R.string.unstar_text else R.string.star_text) {
                handleMessageTool(if (starred) R.id.cab_unstar else R.id.cab_star, listOf(message))
            }
            if (message.isReceivedMessage()) {
                add(R.string.remind_me_later) { pickReminderTime(message) }
            } else {
                add(R.string.remind_no_reply) { pickNoReplyTime(message) }
            }
            VerificationCodes.find(message.body)?.let { code ->
                add(R.string.copy_code) { copyCode(code) }
            }
        }
        ui.choices(box, actions.map { it.first }, -1) { index ->
            sheet.dismiss()
            if (pendingSend == null || index == 0) actions[index].second()
        }
        sheet.setContentView(box)
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        }
        textPills = sheet
        sheet.show()
    }

    private fun readOut(message: Message) {
        val voice = readAloud ?: ReadAloud(applicationContext).also { readAloud = it }
        val bar = Snackbar.make(binding.threadCoordinator, R.string.reading_text, Snackbar.LENGTH_INDEFINITE)
        bar.anchorView = binding.messageHolder.root
        bar.setAction(R.string.stop_reading) { voice.stop() }
        readItBar = bar
        bar.show()
        voice.speak(message.body) { wasRead ->
            if (isDestroyed) return@speak
            if (readItBar === bar) bar.dismiss()
            if (!wasRead && pendingSend == null) {
                val problem = Snackbar.make(binding.threadCoordinator, R.string.no_reading_voice, Snackbar.LENGTH_LONG)
                problem.anchorView = binding.messageHolder.root
                readItBar = problem
                problem.show()
            }
        }
    }

    // ------------------------------------------------------------------ words from voice notes

    private fun showWordsFor(audio: Uri, show: (String) -> Unit) {
        val transcriber = voiceTranscriber ?: VoiceTranscriber(applicationContext).also { voiceTranscriber = it }
        transcriber.transcribe(audio) { result ->
            when (result) {
                is VoiceTranscriber.Result.Words -> {
                    Transcripts(this).put(audio, result.text)
                    show(result.text)
                }

                VoiceTranscriber.Result.NoSpeech -> show(getString(R.string.no_words))
                VoiceTranscriber.Result.NotAvailable -> show(getString(R.string.words_not_available))
                VoiceTranscriber.Result.Failed -> show(getString(R.string.words_failed))
                VoiceTranscriber.Result.NeedsPermission -> handlePermission(PERMISSION_RECORD_AUDIO) { granted ->
                    if (granted) showWordsFor(audio, show) else show(getString(R.string.words_failed))
                }
            }
        }
    }

    // ------------------------------------------------------------------ voice notes

    /** Hold the microphone to record, let go to attach the voice note, slide away to throw it away. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupVoiceNoteButton() {
        val button = binding.messageHolder.threadRecordVoice
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (hasPermission(PERMISSION_RECORD_AUDIO)) {
                        startVoiceNote()
                    } else {
                        // the first time, Android asks to allow the microphone; hold again after that
                        handlePermission(PERMISSION_RECORD_AUDIO) { granted ->
                            toast(if (granted) R.string.voice_note_too_short else R.string.voice_note_failed)
                        }
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    val slack = view.height * VOICE_CANCEL_DISTANCE
                    val isOutside = event.x < -slack || event.x > view.width + slack || event.y < -slack || event.y > view.height + slack
                    if (isOutside && voiceRecorder.isRecording) {
                        stopVoiceNote(keep = false)
                        toast(R.string.voice_note_cancelled)
                    }
                }

                MotionEvent.ACTION_UP -> if (voiceRecorder.isRecording) stopVoiceNote(keep = true)
                MotionEvent.ACTION_CANCEL -> stopVoiceNote(keep = false)
            }
            true
        }
    }

    private fun startVoiceNote() {
        val file = File.createTempFile("voice_note_", ".amr", getAttachmentsDir())
        if (!voiceRecorder.start(file)) {
            toast(R.string.voice_note_failed)
            return
        }
        binding.messageHolder.threadRecordVoice.applyColorFilter(getProperPrimaryColor())
        showVoiceNoteTime()
    }

    private fun showVoiceNoteTime() {
        if (!voiceRecorder.isRecording) return
        val elapsed = voiceRecorder.elapsedMillis
        if (elapsed >= VoiceRecorder.MAX_MILLIS) {
            // long enough for a picture text: stop here and keep what was recorded
            stopVoiceNote(keep = true)
            return
        }
        val seconds = (elapsed / MILLIS_IN_SECOND).toInt()
        val time = "%d:%02d".format(seconds / SECONDS_IN_MINUTE, seconds % SECONDS_IN_MINUTE)
        binding.messageHolder.threadTypeMessage.hint = getString(R.string.recording_voice_note, time)
        binding.messageHolder.threadTypeMessage.postDelayed(::showVoiceNoteTime, VOICE_TICK_MILLIS)
    }

    private fun stopVoiceNote(keep: Boolean) {
        if (!voiceRecorder.isRecording) return
        val file = if (keep) voiceRecorder.finish() else null.also { voiceRecorder.cancel() }
        binding.messageHolder.threadTypeMessage.setHint(R.string.type_a_message)
        binding.messageHolder.threadRecordVoice.applyColorFilter(getProperTextColor())
        if (!keep) return
        if (file == null) {
            toast(R.string.voice_note_too_short)
            return
        }
        addAttachment(getMyFileUri(file))
    }

    // ------------------------------------------------------------------ locked chats and spam

    /** A locked chat stays hidden until the phone's fingerprint or screen-lock check passes. */
    private fun ensureUnlocked() {
        if (isUnlocking) return
        if (!chatFlags.isLocked(threadId) || ChatLock.wasJustUnlocked(threadId)) {
            isChatShown = true
            binding.threadCoordinator.beVisible()
            return
        }

        isUnlocking = true
        isChatShown = false
        binding.threadCoordinator.beInvisible()
        ChatLock.ask(this, getString(R.string.unlock_chat_title)) { unlocked ->
            isUnlocking = false
            if (unlocked) {
                ChatLock.markUnlocked(threadId)
                isChatShown = true
                binding.threadCoordinator.beVisible()
                openKeyboardInPopup()
                cancelChatNotification()
                ensureBackgroundThread { markThreadMessagesRead(threadId) }
            } else {
                finish()
            }
        }
    }

    private fun lockChat() {
        if (!ChatLock.canLock(this)) {
            toast(R.string.set_screen_lock_first, Toast.LENGTH_LONG)
            return
        }
        chatFlags.setLocked(threadId, true)
        ChatLock.markUnlocked(threadId)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        cancelChatNotification()
        toast(R.string.chat_locked)
        refreshMenuItems()
    }

    private fun removeChatLock() {
        ChatLock.ask(this, getString(R.string.unlock_chat_title)) { unlocked ->
            if (unlocked) {
                chatFlags.setLocked(threadId, false)
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                refreshMenuItems()
            }
        }
    }

    private val noReplyReminders by lazy { NoReplyReminders(applicationContext) }

    /** A pill sheet that slides up from the bottom: a short title and big pills to pick from. */
    private val personSounds by lazy { com.scooter1084.texts.helpers.PersonSounds(applicationContext) }

    private fun chatTitle(): String = participants.firstOrNull()?.name ?: conversation?.title.orEmpty()

    private fun chatNumber(): String? = participants.singleOrNull()?.phoneNumbers?.firstOrNull()?.normalizedNumber

    /** A nickname for this number, shown only in Scooter Texts and never sent to anyone. */
    private fun askNickname() {
        val number = chatNumber() ?: return
        val nicknames = com.scooter1084.texts.helpers.Nicknames(applicationContext)
        val current = nicknames.get(number)
        val density = resources.displayMetrics.density
        val field = android.widget.EditText(this).apply {
            setText(current.orEmpty())
            setSelection(text.length)
            hint = getString(R.string.nickname_hint)
            // typed letters in the normal text colour, the hint lighter, so it's clear what was typed
            val textColor = this@ThreadActivity.getProperTextColor()
            setTextColor(textColor)
            setHintTextColor(android.graphics.Color.argb(HINT_ALPHA, android.graphics.Color.red(textColor), android.graphics.Color.green(textColor), android.graphics.Color.blue(textColor)))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            isSingleLine = true
        }
        val holder = android.widget.FrameLayout(this).apply {
            val pad = (NICKNAME_PADDING_DP * density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(field)
        }
        val builder = getAlertDialogBuilder()
            .setPositiveButton(R.string.nickname_save) { _, _ -> saveNickname(number, field.text.toString()) }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
        if (current != null) builder.setNeutralButton(R.string.nickname_remove) { _, _ -> saveNickname(number, null) }
        setupDialogStuff(holder, builder, R.string.give_nickname) {
            field.requestFocus()
            showKeyboard(field)
        }
    }

    private fun saveNickname(number: String, name: String?) {
        com.scooter1084.texts.helpers.Nicknames(applicationContext).set(number, name)
        ensureBackgroundThread {
            getConversations(threadId).firstOrNull()?.let { insertOrUpdateConversation(it) }
            val newConversation = conversationsDB.getConversationWithThreadId(threadId)
            val newParticipants = getThreadParticipants(threadId, null)
            runOnUiThread {
                if (newConversation != null) conversation = newConversation
                participants = newParticipants
                setupThreadTitle()
            }
            bus?.post(Events.RefreshConversations())
            WatchLink.unreadChanged(applicationContext)
        }
        toast(if (name.isNullOrBlank()) R.string.nickname_removed else R.string.nickname_saved)
    }

    /** This chat's own notification sound and buzz. */
    private fun pickChatSound() {
        val hasOwn = personSounds.hasOwn(threadId)
        PillSheet.show(this) { box, ui, close ->
            ui.note(box, getString(R.string.chat_sound_title, chatTitle()))
            ui.row(box, getString(R.string.chat_sound_sound), value = personSounds.soundName(threadId)) {
                close()
                val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.chat_sound_sound))
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, personSounds.soundFor(threadId)?.takeIf { it != Uri.EMPTY })
                }
                try {
                    startActivityForResult(picker, PICK_SOUND_REQUEST)
                } catch (_: Exception) {
                    toast(org.fossify.commons.R.string.no_app_found)
                }
            }
            ui.row(box, getString(R.string.chat_sound_buzz))
            val buzzes = com.scooter1084.texts.helpers.PersonSounds.BUZZES
            val names = com.scooter1084.texts.helpers.PersonSounds.BUZZ_NAMES.map { getString(it) }
            val current = if (hasOwn) buzzes.indexOf(personSounds.buzzFor(threadId)) else 0
            ui.choices(box, names, current) { index ->
                close()
                personSounds.setBuzz(threadId, buzzes[index], chatTitle())
                toast(getString(R.string.buzz_set, names[index]))
            }
            if (hasOwn) {
                ui.row(box, getString(R.string.chat_sound_back_to_normal)) {
                    close()
                    personSounds.clear(threadId)
                    toast(R.string.chat_sound_normal_again)
                }
            }
        }
    }

    /** Copies a sign-in code, marked private and cleared again a minute later. */
    private fun copyCode(code: String) {
        try {
            com.scooter1084.texts.helpers.CodeClipboard.copy(this, code)
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) toast(R.string.code_copied)
        } catch (_: Exception) {
            copyToClipboard(code)
        }
    }

    /** In locked and hidden chats (or every chat, if chosen) the keyboard is asked not to learn or remember what is typed. */
    private fun applyPrivateTyping() {
        val box = binding.messageHolder.threadTypeMessage
        val private = config.privateTypingEverywhere || chatFlags.isLocked(threadId)
        val wanted = if (private) {
            box.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        } else {
            box.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING.inv()
        }
        if (wanted != box.imeOptions) {
            box.imeOptions = wanted
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).restartInput(box)
        }
    }

    private fun pillSheet(title: String, labels: List<String>, onPick: (Int) -> Unit) {
        val ui = PillUi(this)
        val sheet = BottomSheetDialog(this)
        val density = resources.displayMetrics.density
        val radius = SHEET_RADIUS_DP * density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (SHEET_PADDING_DP * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(getProperBackgroundColor())
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
        }
        ui.note(box, title)
        ui.choices(box, labels, -1) { index ->
            sheet.dismiss()
            onPick(index)
        }
        sheet.setContentView(box)
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        }
        sheet.show()
    }

    private fun tomorrowMorning() = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, REMINDER_MORNING_HOUR)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
    }.timeInMillis

    /** Mute: this chat's texts still arrive, but without a notification, for as long as picked. */
    private fun pickMuteTime() {
        val now = System.currentTimeMillis()
        val times = listOf(
            R.string.mute_1_hour to now + 60 * MILLIS_IN_MINUTE,
            R.string.mute_8_hours to now + 8 * 60 * MILLIS_IN_MINUTE,
            R.string.mute_until_tomorrow to tomorrowMorning(),
            R.string.mute_for_good to ChatFlags.MUTED_FOR_GOOD,
        )
        pillSheet(getString(R.string.mute_title), times.map { getString(it.first) }) { index ->
            chatFlags.setMuted(threadId, times[index].second)
            cancelChatNotification()
            toast(R.string.chat_muted)
            refreshMenuItems()
        }
    }

    /** "Remind me if no reply": [sent] is the text it is about, or null for "from now". */
    private fun pickNoReplyTime(sent: Message?) {
        val now = System.currentTimeMillis()
        val times = listOf(
            R.string.remind_in_1_hour to now + 60 * MILLIS_IN_MINUTE,
            R.string.remind_in_3_hours to now + 180 * MILLIS_IN_MINUTE,
            R.string.remind_tomorrow_morning to tomorrowMorning(),
        )
        pillSheet(getString(R.string.no_reply_question), times.map { getString(it.first) }) { index ->
            val who = conversation?.title ?: participants.firstOrNull()?.name.orEmpty()
            val sentAt = if (sent != null) sent.millis() else now
            val text = sent?.body.orEmpty()
            noReplyReminders.set(threadId, who, text, sentAt, times[index].second)
            toast(R.string.no_reply_set)
            refreshMenuItems()
        }
    }

    /** Hidden chats leave the chat list, search and widget, and only show under Hidden chats after the fingerprint or screen lock. */
    private fun hideChat() {
        if (!ChatLock.canLock(this)) {
            toast(R.string.set_screen_lock_first, Toast.LENGTH_LONG)
            return
        }
        ConfirmationDialog(this, getString(R.string.hide_chat_confirm), positive = R.string.hide_chat, negative = org.fossify.commons.R.string.cancel) {
            chatFlags.setHidden(threadId, true)
            ChatLock.markUnlocked(threadId)
            ensureBackgroundThread { shortcutHelper.removeShortcutForThread(threadId) }
            cancelChatNotification()
            bus?.post(Events.RefreshConversations())
            UnreadWidget.update(applicationContext)
            toast(R.string.chat_hidden)
            finish()
        }
    }

    private fun unhideChat() {
        chatFlags.setHidden(threadId, false)
        bus?.post(Events.RefreshConversations())
        UnreadWidget.update(applicationContext)
        toast(R.string.chat_unhidden)
        refreshMenuItems()
    }

    private fun setSpam(spam: Boolean) {
        chatFlags.setSpam(threadId, spam)
        bus?.post(Events.RefreshConversations())
        if (spam) {
            cancelChatNotification()
            toast(R.string.moved_to_spam)
            finish()
        } else {
            refreshMenuItems()
        }
    }

    // ------------------------------------------------------------------ tools on a held text

    private fun handleMessageTool(menuId: Int, selected: List<Message>) {
        val first = selected.firstOrNull() ?: return
        when (menuId) {
            R.id.cab_react -> pickReaction(first)
            R.id.cab_star -> {
                val who = conversation?.title ?: participants.firstOrNull()?.name.orEmpty()
                selected.forEach { starStore.star(it, if (it.isReceivedMessage()) who else getString(R.string.me)) }
                starsChanged()
            }

            R.id.cab_unstar -> {
                selected.forEach { starStore.unstar(it) }
                starsChanged()
            }

            R.id.cab_copy_code -> VerificationCodes.find(first.body)?.let { copyCode(it) }
            R.id.cab_remind -> pickReminderTime(first)
        }
    }

    private fun starsChanged() {
        badgeVersion++
        (binding.threadMessagesList.adapter as? ThreadAdapter)?.refreshBadges()
    }

    private fun pickReaction(message: Message) {
        val emoji = Reactions.quickSet(config.quickReactions)
        val items = ArrayList(emoji.mapIndexed { index, value -> RadioItem(index, value) })
        RadioGroupDialog(this, items, titleId = R.string.react) { choice ->
            val picked = emoji[choice as Int]
            if (pendingSend != null) {
                toast(R.string.wait_for_sending)
                return@RadioGroupDialog
            }
            startSendCountdown(lockMessageBox = false) { sendReaction(message, picked) }
        }
    }

    /** A reaction goes out as a short text every phone can read, and shows here as an emoji under the bubble. */
    private fun sendReaction(message: Message, emoji: String) {
        val text = Reactions.textFor(emoji, message.body)
        val subscriptionId = availableSIMCards.getOrNull(currentSIMCardIndex)?.subscriptionId
            ?: SmsManager.getDefaultSmsSubscriptionId()
        try {
            refreshedSinceSent = false
            sendMessageCompat(text, participants.getAddresses(), subscriptionId, emptyList())
            ensureBackgroundThread {
                val existingMessages = messages.toSortedMessages()
                getMessages(threadId, limit = 1)
                    .filterNotInByKey(existingMessages) { it.getStableId() }
                    .forEach { insertOrUpdateMessage(it) }
            }
        } catch (e: Exception) {
            showErrorToast(e)
        } catch (e: Error) {
            showErrorToast(e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred))
        }
    }

    private fun pickReminderTime(message: Message) {
        val tomorrowMorning = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, REMINDER_MORNING_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()
        val times = listOf(
            R.string.remind_in_30_minutes to now + 30 * MILLIS_IN_MINUTE,
            R.string.remind_in_1_hour to now + 60 * MILLIS_IN_MINUTE,
            R.string.remind_in_3_hours to now + 180 * MILLIS_IN_MINUTE,
            R.string.remind_tomorrow_morning to tomorrowMorning,
        )
        val items = ArrayList(times.mapIndexed { index, time -> RadioItem(index, getString(time.first)) })
        RadioGroupDialog(this, items, titleId = R.string.remind_me_later) {
            val who = conversation?.title ?: participants.firstOrNull()?.name.orEmpty()
            val body = message.body.ifEmpty { message.attachment?.text.orEmpty() }
            Reminders(applicationContext).add(threadId, who, body, times[it as Int].second)
            toast(R.string.reminder_set)
        }
    }

    private fun sendMessage() {
        var text = binding.messageHolder.threadTypeMessage.value
        if (text.isEmpty() && getAttachmentSelections().isEmpty()) {
            showErrorToast(getString(org.fossify.commons.R.string.unknown_error_occurred))
            return
        }
        scrollToBottom()

        text = removeDiacriticsIfNeeded(text)

        val subscriptionId = availableSIMCards.getOrNull(currentSIMCardIndex)?.subscriptionId
            ?: SmsManager.getDefaultSmsSubscriptionId()

        if (isScheduledMessage) {
            sendScheduledMessage(text, subscriptionId)
        } else if (!confirmGroupMessageSendIfNeeded()) {
            sendNormalMessage(text, subscriptionId)
        }
    }

    private fun confirmGroupMessageSendIfNeeded(): Boolean {
        if (config.isGroupMessageMmsPreferenceResolved ||
            participants.getAddresses().distinct().size < 2
        ) {
            return false
        }
        if (isGroupMessageConfirmationVisible) {
            return true
        }

        isGroupMessageConfirmationVisible = true
        GroupMessageSendDialog(
            activity = this,
            callback = { sendAsGroupMms ->
                config.sendGroupMessageMMS = sendAsGroupMms
                sendMessage()
            },
            onDismiss = { isGroupMessageConfirmationVisible = false }
        )
        return true
    }

    private fun sendScheduledMessage(text: String, subscriptionId: Int) {
        if (scheduledDateTime.millis < System.currentTimeMillis() + 1000L) {
            toast(R.string.must_pick_time_in_the_future)
            launchScheduleSendDialog(scheduledDateTime)
            return
        }

        if (confirmGroupMessageSendIfNeeded()) {
            return
        }

        refreshedSinceSent = false
        try {
            ensureBackgroundThread {
                val messageId = scheduledMessage?.id ?: generateRandomId()
                val message = buildScheduledMessage(text, subscriptionId, messageId)
                if (messages.isEmpty()) {
                    // create a temporary thread until a real message is sent
                    threadId = message.threadId
                    createTemporaryThread(message, message.threadId, conversation)
                }
                val conversation = conversationsDB.getConversationWithThreadId(threadId)
                if (conversation != null) {
                    val nowSeconds = (System.currentTimeMillis() / 1000).toInt()
                    conversationsDB.insertOrUpdate(
                        conversation.copy(
                            date = nowSeconds,
                            snippet = message.body
                        )
                    )
                }
                scheduleMessage(message)
                insertOrUpdateMessage(message)

                runOnUiThread {
                    clearCurrentMessage()
                    hideScheduleSendUi()
                    scheduledMessage = null
                }
            }
        } catch (e: Exception) {
            showErrorToast(
                e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred)
            )
        }
    }

    private fun sendNormalMessage(text: String, subscriptionId: Int) {
        val addresses = participants.getAddresses()
        val attachments = buildMessageAttachments()

        try {
            refreshedSinceSent = false
            sendMessageCompat(text, addresses, subscriptionId, attachments, messageToResend)
            ensureBackgroundThread {
                val existingMessages = messages.toSortedMessages()
                val messages = getMessages(threadId, limit = maxOf(1, attachments.size))
                    .filterNotInByKey(existingMessages) { it.getStableId() }
                for (message in messages) {
                    insertOrUpdateMessage(message)
                }
            }
            clearCurrentMessage()
            closePopupAfterSending()

        } catch (e: Exception) {
            showErrorToast(e)
        } catch (e: Error) {
            showErrorToast(
                e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred)
            )
        }
    }

    private fun clearCurrentMessage() {
        binding.messageHolder.threadTypeMessage.setText("")
        getAttachmentsAdapter()?.clear()
        checkSendMessageAvailability()
    }

    private fun insertOrUpdateMessage(message: Message) {
        val updatedMessages = messages.toSortedMessages().toMutableList()
        val messageIndex = updatedMessages.indexOfFirst { it.id == message.id }
        if (messageIndex != -1) {
            updatedMessages[messageIndex] = message
        } else {
            updatedMessages.add(message)
        }
        messages = updatedMessages.toSortedMessages()

        val newItems = getThreadItems()
        runOnUiThread {
            threadItems = newItems
            getOrCreateThreadAdapter().updateMessages(newItems, newItems.lastIndex)
            if (!refreshedSinceSent) {
                refreshMessages()
            }
        }
        messagesDB.insertOrUpdate(message)
        if (shouldUnarchive()) {
            updateConversationArchivedStatus(message.threadId, false)
            refreshConversations()
        }
    }

    // show selected contacts, properly split to new lines when appropriate
    // based on https://stackoverflow.com/a/13505029/1967672
    private fun showSelectedContact(views: ArrayList<View>) {
        binding.selectedContacts.removeAllViews()
        var newLinearLayout = LinearLayout(this)
        newLinearLayout.layoutParams =
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        newLinearLayout.orientation = LinearLayout.HORIZONTAL

        val sideMargin =
            (binding.selectedContacts.layoutParams as RelativeLayout.LayoutParams).leftMargin
        val mediumMargin = resources.getDimension(org.fossify.commons.R.dimen.medium_margin).toInt()
        val parentWidth = realScreenSize.x - sideMargin * 2
        val firstRowWidth =
            parentWidth - resources.getDimension(org.fossify.commons.R.dimen.normal_icon_size)
                .toInt() + sideMargin / 2
        var widthSoFar = 0
        var isFirstRow = true

        for (i in views.indices) {
            val layout = LinearLayout(this)
            layout.orientation = LinearLayout.HORIZONTAL
            layout.gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            layout.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            views[i].measure(0, 0)

            var params = LayoutParams(views[i].measuredWidth, LayoutParams.WRAP_CONTENT)
            params.setMargins(0, 0, mediumMargin, 0)
            layout.addView(views[i], params)
            layout.measure(0, 0)
            widthSoFar += views[i].measuredWidth + mediumMargin

            val checkWidth = if (isFirstRow) firstRowWidth else parentWidth
            if (widthSoFar >= checkWidth) {
                isFirstRow = false
                binding.selectedContacts.addView(newLinearLayout)
                newLinearLayout = LinearLayout(this)
                newLinearLayout.layoutParams =
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                newLinearLayout.orientation = LinearLayout.HORIZONTAL
                params = LayoutParams(layout.measuredWidth, layout.measuredHeight)
                params.topMargin = mediumMargin
                newLinearLayout.addView(layout, params)
                widthSoFar = layout.measuredWidth
            } else {
                if (!isFirstRow) {
                    (layout.layoutParams as LayoutParams).topMargin = mediumMargin
                }
                newLinearLayout.addView(layout)
            }
        }
        binding.selectedContacts.addView(newLinearLayout)
    }

    private fun removeSelectedContact(id: Int) {
        participants =
            participants.filter { it.rawId != id }.toMutableList() as ArrayList<SimpleContact>
        showSelectedContacts()
        updateMessageType()
    }

    private fun getPhoneNumbersFromIntent(): ArrayList<String> {
        val numberFromIntent = intent.getStringExtra(THREAD_NUMBER)
        val numbers = ArrayList<String>()

        if (numberFromIntent != null) {
            if (numberFromIntent.startsWith('[') && numberFromIntent.endsWith(']')) {
                val type = object : TypeToken<List<String>>() {}.type
                numbers.addAll(Gson().fromJson(numberFromIntent, type))
            } else {
                numbers.add(numberFromIntent)
            }
        }
        return numbers
    }

    private fun fixParticipantNumbers(
        participants: ArrayList<SimpleContact>,
        properNumbers: ArrayList<String>,
    ): ArrayList<SimpleContact> {
        for (number in properNumbers) {
            for (participant in participants) {
                participant.phoneNumbers = participant.phoneNumbers.map {
                    val numberWithoutPlus = number.replace("+", "")
                    if (numberWithoutPlus == it.normalizedNumber.trim()) {
                        if (participant.name == it.normalizedNumber) {
                            participant.name = number
                        }
                        PhoneNumber(number, 0, "", number)
                    } else {
                        PhoneNumber(it.normalizedNumber, 0, "", it.normalizedNumber)
                    }
                } as ArrayList<PhoneNumber>
            }
        }

        return participants
    }

    fun saveMMS(attachments: List<Attachment>) {
        pendingAttachmentsToSave = attachments
        if (attachments.size == 1) {
            val attachment = attachments.first()
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = attachment.mimetype
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE, attachment.uriString.split("/").last())
                launchActivityForResult(
                    intent = this,
                    requestCode = PICK_SAVE_FILE_INTENT,
                    error = org.fossify.commons.R.string.system_service_disabled
                )
            }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                launchActivityForResult(
                    intent = this,
                    requestCode = PICK_SAVE_DIR_INTENT,
                    error = org.fossify.commons.R.string.system_service_disabled
                )
            }
        }
    }

    @Subscribe(threadMode = ThreadMode.ASYNC)
    fun refreshMessages(@Suppress("unused") event: Events.RefreshMessages) {
        if (isRecycleBin) {
            return
        }

        refreshedSinceSent = true
        allMessagesFetched = false

        if (isActivityVisible) {
            cancelChatNotification()
        }

        val messageSnapshot = messages.toSortedMessages()
        val lastMaxId = messageSnapshot.filterNot { it.isScheduled }.maxByOrNull { it.id }?.id ?: 0L
        val providerParticipantsChanged = reconcileProviderParticipants()
        val newThreadId = getThreadId(participants.getAddresses().toSet())
        val newMessages = getMessages(newThreadId, includeScheduledMessages = false)
        if (messageSnapshot.isNotEmpty() && messageSnapshot.all { it.isScheduled } && newMessages.isNotEmpty()) {
            // update scheduled messages with real thread id
            threadId = newThreadId
            updateScheduledMessagesThreadId(
                messages = messageSnapshot.filter { it.threadId != threadId },
                newThreadId = threadId
            )
        }

        messages = newMessages.apply {
            val scheduledMessages = messagesDB.getScheduledThreadMessages(threadId)
                .filterNot { it.isScheduled && it.millis() < System.currentTimeMillis() }
            addAll(scheduledMessages)
            if (config.useRecycleBin) {
                val recycledMessages = messagesDB.getThreadMessagesFromRecycleBin(threadId).toSet()
                removeAll(recycledMessages)
            }
        }.toSortedMessages()

        messages.filter { !it.isScheduled && !it.isReceivedMessage() && it.id > lastMaxId }
            .forEach { latestMessage ->
                messagesDB.insertOrIgnore(latestMessage)
            }

        setupAdapter()
        runOnUiThread {
            if (providerParticipantsChanged) {
                setupThreadTitle()
            }
            setupSIMSelector()
        }
    }

    private fun isMmsMessage(text: String): Boolean {
        val isGroupMms = participants.size > 1 && config.sendGroupMessageMMS
        val isLongMmsMessage = isLongMmsMessage(text)
        return getAttachmentSelections().isNotEmpty() || isGroupMms || isLongMmsMessage
    }

    private fun updateMessageType() {
        val text = binding.messageHolder.threadTypeMessage.text.toString()
        val stringId = if (isMmsMessage(text)) {
            R.string.mms
        } else {
            R.string.sms
        }
        binding.messageHolder.threadSendMessage.setText(stringId)
    }

    private fun showScheduledMessageInfo(message: Message) {
        val items = arrayListOf(
            RadioItem(TYPE_EDIT, getString(R.string.update_message)),
            RadioItem(TYPE_SEND, getString(R.string.send_now)),
            RadioItem(TYPE_DELETE, getString(org.fossify.commons.R.string.delete))
        )
        RadioGroupDialog(
            activity = this,
            items = items,
            titleId = R.string.scheduled_message
        ) { any ->
            when (any as Int) {
                TYPE_DELETE -> cancelScheduledMessageAndRefresh(message.id)
                TYPE_EDIT -> editScheduledMessage(message)
                TYPE_SEND -> sendScheduledMessageNow(message)
            }
        }
    }

    /** "Send now" on a scheduled text: sends just that text and its own attachments, never the message box. */
    private fun sendScheduledMessageNow(message: Message) {
        messages = messages.toSortedMessages().filterNot { message.id == it.id }
        val attachments = message.attachment?.attachments ?: emptyList()
        try {
            refreshedSinceSent = false
            sendMessageCompat(message.body, message.participants.getAddresses(), message.subscriptionId, attachments)
            ensureBackgroundThread {
                val existingMessages = messages.toSortedMessages()
                getMessages(threadId, limit = maxOf(1, attachments.size))
                    .filterNotInByKey(existingMessages) { it.getStableId() }
                    .forEach { insertOrUpdateMessage(it) }
            }
            // only once it has really been handed over for sending is the scheduled copy removed
            cancelScheduledMessageAndRefresh(message.id)
        } catch (e: Exception) {
            showErrorToast(e)
            refreshMessages()
        } catch (e: Error) {
            showErrorToast(e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred))
            refreshMessages()
        }
    }

    private fun extractAttachments(message: Message) {
        val messageAttachment = message.attachment
        if (messageAttachment != null) {
            for (attachment in messageAttachment.attachments) {
                addAttachment(attachment.getUri())
            }
        }
    }

    private fun editScheduledMessage(message: Message) {
        scheduledMessage = message
        clearCurrentMessage()
        binding.messageHolder.threadTypeMessage.setText(message.body)
        extractAttachments(message)
        scheduledDateTime = DateTime(message.millis())
        showScheduleMessageDialog()
    }

    private fun cancelScheduledMessageAndRefresh(messageId: Long) {
        messages.firstOrNull { it.id == messageId && it.isScheduled }?.attachment?.attachments?.forEach {
            AudioPlayerManager.release(it.getUri())
        }
        ensureBackgroundThread {
            deleteScheduledMessage(messageId)
            cancelScheduleSendPendingIntent(messageId)
            refreshMessages()
        }
    }

    private fun launchScheduleSendDialog(originalDateTime: DateTime? = null) {
        askForExactAlarmPermissionIfNeeded {
            ScheduleMessageDialog(this, originalDateTime) { newDateTime ->
                if (newDateTime != null) {
                    scheduledDateTime = newDateTime
                    showScheduleMessageDialog()
                }
            }
        }
    }

    private fun setupScheduleSendUi() = binding.messageHolder.apply {
        val textColor = getProperTextColor()
        scheduledMessageHolder.background.applyColorFilter(getProperPrimaryColor().darkenColor())
        scheduledMessageIcon.applyColorFilter(textColor)
        scheduledMessageButton.apply {
            setTextColor(textColor)
            setOnClickListener {
                launchScheduleSendDialog(scheduledDateTime)
            }
        }

        discardScheduledMessage.apply {
            applyColorFilter(textColor)
            setOnClickListener {
                hideScheduleSendUi()
                if (scheduledMessage != null) {
                    cancelScheduledMessageAndRefresh(scheduledMessage!!.id)
                    scheduledMessage = null
                }
            }
        }
    }

    private fun showScheduleMessageDialog() {
        isScheduledMessage = true
        updateSendButtonDrawable()
        binding.messageHolder.scheduledMessageHolder.beVisible()

        val dateTime = scheduledDateTime
        val millis = dateTime.millis
        binding.messageHolder.scheduledMessageButton.text =
            if (dateTime.yearOfCentury().get() > DateTime.now().yearOfCentury().get()) {
                millis.formatDate(this)
            } else {
                val flags = FORMAT_SHOW_TIME or FORMAT_SHOW_DATE or FORMAT_NO_YEAR
                DateUtils.formatDateTime(this, millis, flags)
            }
    }

    private fun hideScheduleSendUi() {
        isScheduledMessage = false
        binding.messageHolder.scheduledMessageHolder.beGone()
        updateSendButtonDrawable()
    }

    private fun updateSendButtonDrawable() {
        val drawableResId = if (isScheduledMessage) {
            R.drawable.ic_schedule_send_vector
        } else {
            R.drawable.ic_send_vector
        }
        ResourcesCompat.getDrawable(resources, drawableResId, theme)?.apply {
            applyColorFilter(getProperTextColor())
            binding.messageHolder.threadSendMessage.setCompoundDrawablesWithIntrinsicBounds(
                null, this, null, null
            )
        }
    }

    private fun buildScheduledMessage(text: String, subscriptionId: Int, messageId: Long): Message {
        val threadId = if (messages.isEmpty()) messageId else threadId
        return Message(
            id = messageId,
            body = text,
            type = MESSAGE_TYPE_QUEUED,
            status = STATUS_NONE,
            participants = participants,
            date = (scheduledDateTime.millis / 1000).toInt(),
            read = false,
            threadId = threadId,
            isMMS = isMmsMessage(text),
            attachment = MessageAttachment(messageId, text, buildMessageAttachments(messageId)),
            senderPhoneNumber = "",
            senderName = "",
            senderPhotoUri = "",
            subscriptionId = subscriptionId,
            isScheduled = true
        )
    }

    private fun buildMessageAttachments(messageId: Long = -1L) = getAttachmentSelections()
        .map { Attachment(null, messageId, it.uri.toString(), it.mimetype, 0, 0, it.filename) }
        .toArrayList()

    private fun setupAttachmentPickerView() = binding.messageHolder.attachmentPicker.apply {
        val buttonColors = arrayOf(
            org.fossify.commons.R.color.md_red_500,
            org.fossify.commons.R.color.md_brown_500,
            org.fossify.commons.R.color.md_pink_500,
            org.fossify.commons.R.color.md_purple_500,
            org.fossify.commons.R.color.md_teal_500,
            org.fossify.commons.R.color.md_green_500,
            org.fossify.commons.R.color.md_indigo_500,
            org.fossify.commons.R.color.md_blue_500
        ).map { ResourcesCompat.getColor(resources, it, theme) }
        arrayOf(
            choosePhotoIcon,
            chooseVideoIcon,
            takePhotoIcon,
            recordVideoIcon,
            recordAudioIcon,
            pickFileIcon,
            pickContactIcon,
            scheduleMessageIcon
        ).forEachIndexed { index, icon ->
            val iconColor = buttonColors[index]
            icon.background.applyColorFilter(iconColor)
            icon.applyColorFilter(iconColor.getContrastColor())
        }

        val textColor = getProperTextColor()
        arrayOf(
            choosePhotoText,
            chooseVideoText,
            takePhotoText,
            recordVideoText,
            recordAudioText,
            pickFileText,
            pickContactText,
            scheduleMessageText
        ).forEach { it.setTextColor(textColor) }

        choosePhoto.setOnClickListener {
            launchGetContentIntent(arrayOf("image/*"), PICK_PHOTO_INTENT)
        }
        chooseVideo.setOnClickListener {
            launchGetContentIntent(arrayOf("video/*"), PICK_VIDEO_INTENT)
        }
        takePhoto.setOnClickListener {
            launchCapturePhotoIntent()
        }
        recordVideo.setOnClickListener {
            launchCaptureVideoIntent()
        }
        recordAudio.setOnClickListener {
            launchCaptureAudioIntent()
        }
        pickFile.setOnClickListener {
            launchGetContentIntent(arrayOf("*/*"), PICK_DOCUMENT_INTENT)
        }
        pickContact.setOnClickListener {
            launchPickContactIntent()
        }
        scheduleMessage.setOnClickListener {
            if (isScheduledMessage) {
                launchScheduleSendDialog(scheduledDateTime)
            } else {
                launchScheduleSendDialog()
            }
        }
    }

    private fun showAttachmentPicker() {
        binding.messageHolder.attachmentPickerDivider.showWithAnimation()
        binding.messageHolder.attachmentPickerHolder.showWithAnimation()
        animateAttachmentButton(rotation = -135f)
    }

    private fun maybeSetupRecycleBinView() {
        if (isRecycleBin) {
            binding.messageHolder.root.beGone()
        }
    }

    private fun hideAttachmentPicker() {
        binding.messageHolder.attachmentPickerDivider.beGone()
        binding.messageHolder.attachmentPickerHolder.apply {
            beGone()
            updateLayoutParams<ConstraintLayout.LayoutParams> {
                height = config.keyboardHeight
            }
        }
        animateAttachmentButton(rotation = 0f)
    }

    private fun animateAttachmentButton(rotation: Float) {
        binding.messageHolder.threadAddAttachment.animate()
            .rotation(rotation)
            .setDuration(500L)
            .setInterpolator(OvershootInterpolator())
            .start()
    }

    private fun getBottomBarColor() = if (isDynamicTheme()) {
        resources.getColor(org.fossify.commons.R.color.you_bottom_bar_color)
    } else {
        getBottomNavigationBackgroundColor()
    }

    fun setupMessagingEdgeToEdge() {
        ViewCompat.setOnApplyWindowInsetsListener(
            binding.messageHolder.threadTypeMessage
        ) { view, insets ->
            val type = WindowInsetsCompat.Type.ime()
            val isKeyboardVisible = insets.isVisible(type)
            if (isKeyboardVisible) {
                val keyboardHeight = insets.getInsets(type).bottom
                val bottomBarHeight = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom

                // check keyboard height just to be sure, 150 seems like a good middle ground between ime and navigation bar
                config.keyboardHeight = if (keyboardHeight > 150) {
                    keyboardHeight - bottomBarHeight
                } else {
                    getDefaultKeyboardHeight()
                }
                hideAttachmentPicker()
            } else if (isAttachmentPickerVisible) {
                showAttachmentPicker()
            }

            insets
        }
    }

    companion object {
        private const val SHEET_RADIUS_DP = 28
        private const val POPUP_CLOSE_DELAY_MILLIS = 900L
        private const val EDIT_PHOTO_REQUEST = 8401
        private const val PICK_SOUND_REQUEST = 8402
        private const val NICKNAME_PADDING_DP = 24
        private const val HINT_ALPHA = 128
        private const val POPUP_KEYBOARD_DELAY_MILLIS = 250L
        private const val POPUP_RADIUS_DP = 28
        private const val POPUP_SIDE = 0.03f
        private const val POPUP_TOP = 0.06f
        private const val POPUP_GAP_DP = 12
        private const val POPUP_DIM = 0.45f
        private const val POPUP_FLING_DP = 600
        private const val SHEET_PADDING_DP = 16
        private const val VOICE_CANCEL_DISTANCE = 1.5f
        private const val LOCKED_BUTTON_ALPHA = 0.4f
        private const val VOICE_TICK_MILLIS = 500L
        private const val SECONDS_IN_MINUTE = 60
        private const val MAX_ALPHA = 255
        private const val MILLIS_IN_SECOND = 1000
        private const val MILLIS_IN_MINUTE = 60_000L
        private const val REMINDER_MORNING_HOUR = 8
        private const val STAR = "★"
        private const val PERCENT = 100
        private const val TYPE_EDIT = 14
        private const val TYPE_SEND = 15
        private const val TYPE_DELETE = 16
        private const val MIN_DATE_TIME_DIFF_SECS = 300
        private const val SCROLL_TO_BOTTOM_FAB_LIMIT = 20
        private const val PREFETCH_THRESHOLD = 45
    }
}
