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
import com.scooter1084.texts.watch.WatchDrafts
import com.scooter1084.texts.helpers.CodeClipboard
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.ChatLook
import com.scooter1084.texts.helpers.GroupNames
import kotlin.math.roundToInt
import com.scooter1084.texts.helpers.DraftFiles
import com.scooter1084.texts.helpers.KeptFiles
import com.scooter1084.texts.helpers.Nicknames
import com.scooter1084.texts.helpers.ChatLock
import com.scooter1084.texts.helpers.OpenChat
import com.scooter1084.texts.helpers.PickTime
import com.scooter1084.texts.helpers.ChatFlags
import com.scooter1084.texts.helpers.NoReplyReminders
import com.scooter1084.texts.helpers.UnreadWidget
import com.scooter1084.texts.helpers.ReadAloud
import com.scooter1084.texts.helpers.Transcripts
import com.scooter1084.texts.helpers.VoiceRecorder
import com.scooter1084.texts.helpers.VoiceTranscriber
import com.scooter1084.texts.helpers.Reactions
import com.scooter1084.texts.helpers.THREAD_RECEIVED_MESSAGE
import com.scooter1084.texts.helpers.generateStableId
import com.scooter1084.texts.helpers.ReactionTargets
import com.scooter1084.texts.helpers.LateScheduledText
import com.scooter1084.texts.helpers.Stickers
import com.scooter1084.texts.helpers.Reminders
import com.scooter1084.texts.helpers.Stars
import com.scooter1084.texts.helpers.VerificationCodes
import android.graphics.drawable.LayerDrawable
import android.net.Uri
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
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ImageSpan
import android.text.format.DateUtils
import android.text.format.DateUtils.FORMAT_NO_YEAR
import android.text.format.DateUtils.FORMAT_SHOW_DATE
import android.text.format.DateUtils.FORMAT_SHOW_TIME
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.RelativeLayout
import android.widget.TextView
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
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.appLockManager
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
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFilenameFromUri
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
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_READ_PHONE_STATE
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.VcfExporter
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isSPlus
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.SimpleContact
import com.scooter1084.texts.BuildConfig
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.AttachmentsAdapter
import com.scooter1084.texts.adapters.AutoCompleteTextViewAdapter
import com.scooter1084.texts.adapters.ThreadAdapter
import com.scooter1084.texts.databinding.ActivityThreadBinding
import com.scooter1084.texts.databinding.ItemSelectedContactBinding
import com.scooter1084.texts.dialogs.ChoicesDialog
import com.scooter1084.texts.dialogs.GroupMessageSendDialog
import com.scooter1084.texts.helpers.ChatPdf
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
import com.scooter1084.texts.extensions.markMessagesRead
import com.scooter1084.texts.extensions.getPrivateContacts
import com.scooter1084.texts.extensions.knownActiveSims
import com.scooter1084.texts.extensions.readActiveSims
import com.scooter1084.texts.helpers.MessagingCache
import com.scooter1084.texts.helpers.deepCopyContacts
import com.scooter1084.texts.extensions.markThreadMessagesRead
import com.scooter1084.texts.extensions.markThreadMessagesUnread
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.extensions.moveMessageToRecycleBin
import com.scooter1084.texts.extensions.getRecycledThreadMessages
import com.scooter1084.texts.extensions.recycleBinCheck
import com.scooter1084.texts.extensions.withoutRecycled
import com.scooter1084.texts.extensions.onScroll
import com.scooter1084.texts.extensions.removeDiacriticsIfNeeded
import com.scooter1084.texts.extensions.renameConversation
import com.scooter1084.texts.extensions.restoreAllMessagesFromRecycleBinForConversation
import com.scooter1084.texts.extensions.restoreMessageFromRecycleBin
import com.scooter1084.texts.extensions.saveSmsDraft
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.showWithAnimation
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
import com.scooter1084.texts.helpers.Comments
import com.scooter1084.texts.helpers.THREAD_ATTACHMENT_URI
import com.scooter1084.texts.helpers.THREAD_ATTACHMENT_URIS
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_NUMBER
import com.scooter1084.texts.helpers.KEEP_ADDING_PEOPLE
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.extensions.getSuggestedContacts
import com.scooter1084.texts.helpers.THREAD_TEXT
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.helpers.generateRandomId
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.link.TextLinkRules
import com.scooter1084.texts.messaging.cancelScheduleSendPendingIntent
import com.scooter1084.texts.messaging.isLongMmsMessage
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.messaging.ScheduledSends
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.scheduleMessage
import com.scooter1084.texts.messaging.sendMessageForOutcome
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
import com.scooter1084.texts.models.ThreadItem.ThreadNewLine
import com.scooter1084.texts.models.ThreadItem.ThreadSending
import com.scooter1084.texts.models.ThreadItem.ThreadSent
import com.scooter1084.texts.models.ThreadItem.ThreadWaiting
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
        notificationHelper.forgetChat(threadId)
        // opening the chat also ends a "Remind in 1 hr" from its notification, and any reminder showing for it
        Reminders(applicationContext).chatOpened(threadId)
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
            if (isDestroyed || isFinishing || waitingId != null) return@postDelayed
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

        popupDragOn = true
    }

    // Dragging the pop-up away: the card follows the finger from its top bar (or the dimmed space above it).
    // Let go far enough or with a quick flick and it slides off; otherwise it springs back.
    private var popupDragOn = false
    private var dragFromTop = false
    private var dragging = false
    private var dragAcross = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragSpeed: android.view.VelocityTracker? = null

    // The drag is seen here, before the chat's own views, which would otherwise take a downward drag for themselves.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!popupDragOn || isFinishing) return super.dispatchTouchEvent(event)
        val card = binding.root
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val place = IntArray(2)
                binding.threadToolbar.getLocationOnScreen(place)
                dragFromTop = event.rawY <= place[1] + binding.threadToolbar.height
                dragging = false
                dragStartX = event.rawX
                dragStartY = event.rawY
                dragSpeed?.recycle()
                dragSpeed = if (dragFromTop) android.view.VelocityTracker.obtain() else null
            }
        }
        if (!dragFromTop) return super.dispatchTouchEvent(event)
        dragSpeed?.addMovement(event)
        val dx = event.rawX - dragStartX
        val dy = event.rawY - dragStartY
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && kotlin.math.hypot(dx, dy) > android.view.ViewConfiguration.get(this).scaledTouchSlop) {
                    dragging = true
                    dragAcross = kotlin.math.abs(dx) > kotlin.math.abs(dy)
                    // the chat's views stop seeing this touch
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                if (dragging) {
                    if (dragAcross) card.translationX = dx else card.translationY = dy
                    val moved = kotlin.math.abs(if (dragAcross) dx else dy)
                    card.alpha = 1f - POPUP_DRAG_FADE * minOf(1f, moved / maxOf(1, card.height))
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val tracker = dragSpeed
                dragSpeed = null
                if (dragging) {
                    dragging = false
                    tracker?.computeCurrentVelocity(MILLIS_IN_SECOND)
                    val speed = (if (dragAcross) tracker?.xVelocity else tracker?.yVelocity) ?: 0f
                    tracker?.recycle()
                    val moved = if (dragAcross) dx else dy
                    val size = if (dragAcross) card.width else card.height
                    val flick = kotlin.math.abs(speed) > POPUP_FLING_DP * resources.displayMetrics.density &&
                        kotlin.math.sign(speed) == kotlin.math.sign(moved)
                    if (event.actionMasked == MotionEvent.ACTION_UP && (kotlin.math.abs(moved) > size * POPUP_DRAG_AWAY || flick)) {
                        val away = kotlin.math.sign(if (moved != 0f) moved else speed) * resources.displayMetrics.heightPixels
                        card.animate().apply { if (dragAcross) translationX(away) else translationY(away) }
                            .alpha(0f).setDuration(POPUP_SLIDE_MILLIS).withEndAction { swipePopupAway() }.start()
                    } else {
                        card.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(POPUP_SLIDE_MILLIS).start()
                    }
                    return true
                }
                tracker?.recycle()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    /** Swiping the pop-up away means "seen it, no reply": the chat is marked read and its notification goes. */
    private fun swipePopupAway() {
        if (isFinishing) return
        // a locked chat that was never unlocked only closes; it stays unread
        if (!isChatShown) {
            finish()
            return
        }
        val thread = threadId
        val app = applicationContext
        app.notificationManager.cancel(thread.hashCode())
        ensureBackgroundThread {
            app.markThreadMessagesRead(thread)
            app.conversationsDB.markRead(thread)
            refreshConversations()
        }
        finish()
    }

    private var threadId = 0L

    /** The text waiting its Undo time in this chat (kept by [ChatSends], so it outlasts this screen); null when none. */
    private var waitingId: Int? = null

    /** What a text waiting its Undo time looks like at the bottom of the chat; null when none waits. */
    @Volatile
    private var waitingPreview: String? = null
    private val sendTimer = android.os.Handler(android.os.Looper.getMainLooper())
    private val sendWhenTimeIsUp = Runnable { sendPendingMessageNow() }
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
    private var myReactions: Map<Long, String> = emptyMap()
    private val reactionTargets by lazy { ReactionTargets(this) }

    @Volatile
    private var badgeVersion = 0
    private var currentSIMCardIndex = 0

    /** Resumed (really showing). Read from the sending thread too. */
    @Volatile
    private var isActivityVisible = false

    // "3 new texts": the texts that came in while you were away (by their stable id), read from the phone each time
    // the chat comes on the screen, before anything marks them read. The first of them gets a line above it, and
    // the chat opens there so you read from the start.
    @Volatile
    private var newLineIds: Set<Long> = emptySet()

    @Volatile
    private var lookForNewTexts = true

    @Volatile
    private var jumpToNewLine = false

    // while the chat is deciding where the line goes, nothing is marked read yet
    @Volatile
    private var holdMarkingRead = false

    /** Opened at the new-texts line: the chat stays there (instead of going to the newest text) until you scroll. */
    private var heldAtNewLine = false

    /** The draft's photos and files are put back in the box once per opening of the chat, not on every return. */
    private var draftFilesRestored = false

    /**
     * The draft words this screen last saved or put in the box, and when the chat's draft (shared with the watch) had
     * last changed then. A change made since on the watch wins over words left untouched here.
     */
    @Volatile
    private var draftSynced: Pair<String, Long>? = null

    /**
     * Told by [ChatSends] when a text of this chat went, or couldn't go and was kept as its draft, somewhere else
     * (its alarm, the app starting, a reply from a notification or the watch). Off the screen's thread.
     */
    private val chatSendWatcher: (ChatSends.Result) -> Unit = { result ->
        runOnUiThread { onChatSendResult(result) }
    }
    private var refreshedSinceSent = false
    private var threadItems: List<ThreadItem> = emptyList()
    private var bus: EventBus? = null
    private var conversation: Conversation? = null
    private var participants = ArrayList<SimpleContact>()
    private var privateContacts = ArrayList<SimpleContact>()
    private var messages: List<Message> = emptyList()
    // replaced whole (never changed in place) each time the SIMs are set up, so it is never seen half-made
    @Volatile
    private var availableSIMCards: List<SIMCard> = emptyList()
    private var pendingAttachmentsToSave: List<Attachment>? = null
    private var capturedImageUri: Uri? = null
    private var loadingOlderMessages = false
    private var allMessagesFetched = false
    private var isJumpingToMessage = false
    private var isRecycleBin = false
    private var isLaunchedFromShortcut = false

    private var isScheduledMessage: Boolean = false

    /** A scheduled text is being saved (its photos copied): another tap meanwhile doesn't schedule it twice. */
    private var schedulingNow = false

    /** Send does nothing until then (SystemClock.uptimeMillis), just after "sent while you were changing it". */
    private var sendPausedUntil = 0L
    private var isGroupMessageConfirmationVisible = false
    private var messageToResend: Long? = null
    private var scheduledMessage: Message? = null
    private lateinit var scheduledDateTime: DateTime

    private var isAttachmentPickerVisible = false

    private val binding by viewBinding(ActivityThreadBinding::inflate)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isSameChatAgain(intent)) {
            // this chat, already open, asked for again (its notification tapped, say): it stays as it is and only
            // reads its newest texts, instead of closing and loading again from nothing
            setIntent(intent)
            if (isChatShown) cancelChatNotification()
            refreshMessages()
            return
        }
        finish()
        startActivity(intent)
    }

    /**
     * Asked for this very chat again, with nothing else (no words or files to share, no text to jump to), once it
     * has loaded. Anything else opens the chat afresh, as before.
     */
    private fun isSameChatAgain(intent: Intent): Boolean {
        if (isFinishing || isDestroyed || isRecycleBin || threadId == 0L || intent.data != null) return false
        if (messages.isEmpty() || participants.isEmpty()) return false
        val extras = intent.extras ?: return false
        return extras.keySet() == setOf(THREAD_ID) && intent.getLongExtra(THREAD_ID, 0L) == threadId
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
        openAddPeopleWhenReady = savedInstanceState == null && intent.getBooleanExtra(KEEP_ADDING_PEOPLE, false)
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
        // for as long as this chat is open (showing or not), a text of it that couldn't go comes back to its box
        ChatSends.watch(chatSendWatcher)

        loadConversation()
        setupAttachmentPickerView()
        hideAttachmentPicker()
        maybeSetupRecycleBinView()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets the app read the clipboard while it has focus: the moment to clear an old sign-in code
        if (hasFocus) CodeClipboard.clearIfDue(this)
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
        // back from Chat look: a text size picked there shows or hides "Normal text size" in the menu
        refreshMenuItems()
        ensureUnlocked()
        applyPrivateTyping()

        // a locked chat only counts as read once it has really been unlocked and shown; with the whole app locked,
        // only once the app is unlocked (its lock screen is opening over this one now); a chat seen from the recycle
        // bin never counts
        val seen = isChatShown && !isRecycleBin && !appLockShowing()
        if (seen) OpenChat.shown(threadId)
        if (seen) cancelChatNotification()
        if (seen) openKeyboardInPopup()
        // a text still waiting its Undo time (sent before Back, turning the phone or closing the app) shows again
        restoreWaiting()

        if (seen && lookForNewTexts) holdMarkingRead = true
        ensureBackgroundThread {
            val newConv = conversationsDB.getConversationWithThreadId(threadId)
            if (newConv != null) {
                conversation = newConv
                runOnUiThread {
                    setupThreadTitle()
                }
            }

            // which texts are new is read before they're marked read, for the "new texts" line
            if (seen) {
                try {
                    noteNewTexts()
                } catch (_: Exception) {
                }
            }
            holdMarkingRead = false
            if (seen) markThreadMessagesRead(threadId)
        }
        restoreDraft()

        val bottomBarColor = getBottomBarColor()
        binding.messageHolder.root.setBackgroundColor(bottomBarColor)
        binding.shortCodeHolder.root.setBackgroundColor(bottomBarColor)
    }

    /**
     * The chat's draft comes back into the box. It is read in turn with every draft save (so a save from just
     * before, still being written, is what's read). Its photos and files come back only the first time this
     * chat is shown: after that the box itself is what counts (a photo edited or taken out since must not come
     * back), and a text that couldn't go meanwhile is put in the box through [chatSendWatcher].
     */
    private fun restoreDraft() {
        val thread = threadId
        val app = applicationContext
        val withFiles = !draftFilesRestored
        draftFilesRestored = true
        DraftFiles.later {
            val smsDraft = app.getSmsDraft(thread)
            val changedAt = WatchDrafts.current(app, thread).second
            val synced = draftSynced
            // cleared (or sent) on the watch since this screen last had the draft: its words leave the box too
            val clearedElsewhere = smsDraft.isEmpty() && synced != null && synced.first.isNotEmpty() && changedAt > synced.second
            val draftFiles = if (withFiles) DraftFiles.load(app, thread) else emptyList<KeptFiles.Kept>()
            if (smsDraft.isEmpty() && draftFiles.isEmpty() && !clearedElsewhere) {
                if (synced == null || synced.first.isEmpty()) draftSynced = "" to changedAt
                return@later
            }
            runOnUiThread {
                if (isDestroyed || threadId != thread) return@runOnUiThread
                if (clearedElsewhere && synced != null && binding.messageHolder.threadTypeMessage.value == synced.first) {
                    binding.messageHolder.threadTypeMessage.setText("")
                }
                if (smsDraft.isNotEmpty()) {
                    // Opened with the same words already in the box (e.g. Household's note, smsto: with sms_body,
                    // for the draft Household saved): keep them once.
                    val boxText = binding.messageHolder.threadTypeMessage.value
                    // words typed before someone was added came along: this chat's own draft goes first, both kept
                    val carried = boxText.isNotEmpty() && intent.getBooleanExtra(KEEP_ADDING_PEOPLE, false) &&
                        intent.getStringExtra(THREAD_TEXT) == boxText
                    if (carried) {
                        if (!boxText.contains(smsDraft)) {
                            val both = "$smsDraft $boxText"
                            binding.messageHolder.threadTypeMessage.setText(both)
                            binding.messageHolder.threadTypeMessage.setSelection(both.length)
                        }
                    } else if (TextLinkRules.shouldPutDraftInBox(boxText, smsDraft)) {
                        binding.messageHolder.threadTypeMessage.setText(smsDraft)
                        binding.messageHolder.threadTypeMessage.setSelection(smsDraft.length)
                    }
                }
                // the draft's photos and files come back too
                if (draftFiles.isNotEmpty()) putFilesInBox(draftFiles)
                draftSynced = binding.messageHolder.threadTypeMessage.value to changedAt
            }
        }
    }

    /**
     * A text of this chat went, or couldn't go, while it was handled somewhere else. One that couldn't go is put
     * back in the box (it is the chat's draft as well), so leaving the chat keeps it rather than clearing it.
     */
    private fun onChatSendResult(result: ChatSends.Result) {
        if (isDestroyed || result.waiting.threadId != threadId) return
        val wasShowing = waitingId == result.waiting.id
        if (wasShowing) {
            // it no longer waits here
            sendTimer.removeCallbacks(sendWhenTimeIsUp)
            waitingId = null
            waitingPreview = null
            showWaitingChange()
        }
        if (result.waiting.kind != ChatSends.KIND_TEXT) return
        if (result.outcome == SendOutcome.HANDED_OFF) {
            // the pop-up showing it closes once it has gone, even when its alarm sent it
            if (wasShowing) closePopupAfterSending()
            return
        }
        val typed = result.waiting.typed
        val box = binding.messageHolder.threadTypeMessage.value
        // already back in the box (the draft was read into it meanwhile): the words aren't put there twice
        val words = Comments.parse(typed)?.words ?: typed
        val wordsInBox = words.isEmpty() || box == words || box.startsWith("$words ")
        putBackInBox(if (wordsInBox) "" else typed, result.waiting.files, result.waiting.resend)
        // not showing: the next pause won't come before it's closed, so the box is kept as the draft now
        if (!isActivityVisible) saveDraftMessage()
    }

    override fun onPause() {
        super.onPause()
        // no longer showing: a text that can't go from now on is also told in a notification
        isActivityVisible = false
        // texts that come while you're away get the "new texts" line when you're back
        lookForNewTexts = true
        // a text waiting to go keeps counting down while the user's away: coming back in time, Undo is still
        // there; otherwise it goes when the time is up (or at once if the chat is closed for good)
        stopVoiceNote(keep = false)
        readAloud?.stop()
        if (isChatShown && chatFlags.isLocked(threadId)) ChatLock.markUnlocked(threadId)
        saveDraftMessage()
        bus?.post(Events.RefreshConversations())
        OpenChat.left(threadId)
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
        // A text still waiting is not sent early: it keeps waiting in ChatSends, which sends it when its time
        // is up (even with the app closed). Opening the chat again in time shows it with Undo.
        sendTimer.removeCallbacks(sendWhenTimeIsUp)
        ChatSends.unwatch(chatSendWatcher)
        super.onDestroy()
        readAloud?.shutdown()
        readAloud = null
        voiceTranscriber?.cancel()
        bus?.unregister(this)
    }

    /**
     * The words and the photos left in the box are both kept as the chat's draft (the photos are copied). Saved in
     * turn with every other draft change, so a slow copy from an earlier save can never land after a newer one.
     */
    private fun saveDraftMessage() {
        val draftMessage = binding.messageHolder.threadTypeMessage.value
        val files = getAttachmentSelections().map { KeptFiles.Kept(it.uri.toString(), it.mimetype, it.filename) }
        val thread = threadId
        val app = applicationContext
        DraftFiles.later {
            val wordsBefore = app.getSmsDraft(thread)
            val filesBefore = thread in DraftFiles.threads(app)
            val synced = draftSynced
            // the draft was changed on the watch since this screen last had it, and these words weren't touched here
            // since: the watch's change stands (an old copy left in the box doesn't bring a cleared draft back)
            val changedElsewhere = synced != null && draftMessage == synced.first &&
                WatchDrafts.current(app, thread).second > synced.second
            if (!changedElsewhere) {
                if (draftMessage.isNotEmpty()) {
                    app.saveSmsDraft(draftMessage, thread)
                } else {
                    app.deleteSmsDraft(thread)
                }
                draftSynced = draftMessage to WatchDrafts.current(app, thread).second
            }
            DraftFiles.save(app, thread, files)
            // the chat list may already be showing (going back is quicker than this): it shows Draft once written
            if (wordsBefore != draftMessage || filesBefore != files.isNotEmpty()) refreshConversations()
        }
    }

    /** The draft's photos and files are forgotten (the box itself is saved again when the chat is left). */
    private fun clearDraftFiles() {
        val thread = threadId
        val app = applicationContext
        DraftFiles.later { DraftFiles.clear(app, thread) }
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
            // only when this chat's words were made bigger or smaller (a pinch or Chat look)
            findItem(R.id.normal_text_size).isVisible = !isRecycleBin && ownTextScale() != null
            // set every time: the lines below hide the More… sheet's items from the menu itself
            findItem(R.id.save_pdf).isVisible = threadItems.isNotEmpty()

            // allow saving number in cases when we don't have it stored yet
            findItem(R.id.add_number_to_contact).isVisible =
                participants.size == 1 && participants.first().name == firstPhoneNumber && !isRecycleBin
            findItem(R.id.copy_number).isVisible =
                participants.size == 1 && !firstPhoneNumber.isNullOrEmpty() && !isRecycleBin

            // the menu keeps only the everyday things; the rest go in the More… sheet, in groups
            moreChoices = MORE_GROUPS.map { (title, ids) ->
                title to ids.filter { findItem(it).isVisible }.map { it to findItem(it).title.toString() }
            }.filter { it.second.isNotEmpty() }
            MORE_GROUPS.forEach { (_, ids) -> ids.forEach { findItem(it).isVisible = false } }
            findItem(R.id.more_options).isVisible = moreChoices.isNotEmpty()
        }
    }

    /** What the More… sheet offers right now: group title, then (menu id, label) pairs. */
    private var moreChoices: List<Pair<Int, List<Pair<Int, String>>>> = emptyList()

    /** Save as PDF: which texts, then the phone's print screen, where "Save as PDF" is. */
    private fun askSavePdf() {
        val days = listOf(31L, 183L, 366L, 0L)
        val names = listOf(R.string.save_pdf_month, R.string.save_pdf_six_months, R.string.save_pdf_year, R.string.save_pdf_all)
        ChoicesDialog(this, getString(R.string.save_pdf), getString(R.string.save_pdf_detail), names.map { getString(it) }) { picked ->
            val since = if (days[picked] == 0L) 0L else System.currentTimeMillis() - days[picked] * DAY_MILLIS
            val title = binding.threadToolbar.title?.toString()?.takeIf { it.isNotBlank() } ?: participants.getThreadTitle()
            ChatPdf.save(this, threadId, title, since)
        }
    }

    private fun showMoreSheet() {
        PillSheet.show(this) { box, ui, close ->
            var picked = false
            moreChoices.forEach { (title, items) ->
                val card = ui.card(box, getString(title))
                items.forEach { (id, label) ->
                    ui.row(card, label, arrow = false) {
                        if (!picked) {
                            picked = true
                            close()
                            handleMenuId(id)
                        }
                    }
                }
            }
        }
    }

    private fun setupOptionsMenu() {
        binding.threadToolbar.setOnMenuItemClickListener { menuItem ->
            if (participants.isEmpty()) return@setOnMenuItemClickListener true
            return@setOnMenuItemClickListener handleMenuId(menuItem.itemId)
        }
    }

    private fun handleMenuId(id: Int): Boolean {
        when (id) {
            R.id.more_options -> showMoreSheet()
            R.id.block_number -> blockNumber()
            R.id.delete -> askConfirmDelete()
            R.id.restore -> askConfirmRestoreAll()
            R.id.archive -> archiveConversation()
            R.id.unarchive -> unarchiveConversation()
            R.id.rename_conversation -> renameConversation()
            R.id.chat_look -> launchChatLook(threadId)
            R.id.normal_text_size -> resetTextSize()
            R.id.lock_chat -> lockChat()
            R.id.unlock_chat -> removeChatLock()
            R.id.hide_chat -> hideChat()
            R.id.unhide_chat -> unhideChat()
            R.id.mute_chat -> pickMuteTime()
            R.id.give_nickname -> chatNumber()?.let { personSheets.askNickname(it) }
            R.id.chat_sound -> personSheets.pickSound()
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
            R.id.save_pdf -> askSavePdf()
            else -> return false
        }

        return true
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (resultCode != Activity.RESULT_OK) return
        if (requestCode == ChatPersonSheets.PICK_SOUND_REQUEST) {
            personSheets.onSoundPicked(resultData)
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
                // the draft saved on the way to the editor still has the unedited photo: it must not come back
                clearDraftFiles()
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
                    getRecycledThreadMessages(threadId)
                } else {
                    // only the newest texts are read (a long chat used to load every text it ever had). Texts in the
                    // recycle bin stay out of the chat whether the bin is on or off: the setting only decides where
                    // new deletions go
                    val newest = messagesDB.getNewestNonRecycledThreadMessages(threadId, MESSAGES_LIMIT * 2)
                    (newest + messagesDB.getScheduledThreadMessages(threadId)).distinctBy { it.id }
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

            // the phone's SIMs, read here off the screen's thread (the dates' SIM numbers and the SIM button use them)
            readActiveSims()
            setupFirstParticipants()
            setupAdapter()

            runOnUiThread {
                // (not while people are being added: the add-people box keeps the typing)
                val addingPeople = binding.threadAddContacts.isVisible() || intent.getBooleanExtra(KEEP_ADDING_PEOPLE, false)
                if (messages.isEmpty() && !isSpecialNumber() && !addingPeople) {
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
        ensureBackgroundThread {
            // the texts first (the privately stored contacts are read further down, and only if a name is missing)
            val cachedMessagesCode = messages.hashCode()
            if (!isRecycleBin) {
                // the chat's scheduled texts are added here, an overdue one too (getMessages leaves those out): it
                // stays in the chat, to be sent, changed or deleted
                messages = getMessages(threadId, includeScheduledMessages = false) + scheduledTexts()
                // texts in the recycle bin stay out of the chat, whether the bin is on or off; only the very texts
                // put in the bin (a newer text can get a deleted one's number)
                messages = withoutRecycled(messages)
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

            // check if no participant came from a privately stored contact in Simple Contacts (read only when
            // someone here has no name from the phone's contacts)
            if (participants.any { it.doesHavePhoneNumber(it.name) }) {
                privateContacts = try {
                    getPrivateContacts()
                } catch (_: Exception) {
                    ArrayList()
                }
            }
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

                // a list of its own (the empty one may be shared, e.g. with a text's people)
                participants = ArrayList()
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

            val loaded = messages
            setupAdapter()
            runOnUiThread {
                setupThreadTitle()
                setupSIMSelector()
                callback()
            }

            // the app's own copy, which the next opening shows first: kept after the chat is drawn, not before
            if (!isRecycleBin) {
                try {
                    loaded.chunked(30).forEach { currentMessages ->
                        messagesDB.insertMessages(*currentMessages.toTypedArray())
                    }
                } catch (_: Exception) {
                    // only the next opening's first look is older; the texts themselves are safe on the phone
                }
            }
        }
    }

    /**
     * This chat's scheduled texts, overdue ones too: one that couldn't go in time stays in the chat until it is sent
     * or deleted (its notification says to open the chat for it). Off the screen's thread.
     */
    private fun scheduledTexts(): List<Message> = try {
        messagesDB.getScheduledThreadMessages(threadId)
    } catch (_: Exception) {
        emptyList()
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
            currAdapter.onUndoSend = { cancelPendingSend() }
            currAdapter.onQuoteTap = { comment -> goToQuoted(comment) }
            currAdapter.badgeVersion = { badgeVersion }
            currAdapter.badgeFor = { message -> badgeFor(message) }
        }
        return currAdapter as ThreadAdapter
    }

    /** The line under a bubble: its reactions (your own sticker reactions as the sticker) and a star. */
    private fun badgeFor(message: Message): CharSequence {
        val id = message.getStableId()
        val text = listOfNotNull(reactionBadges[id], if (starStore.isStarred(message)) STAR else null).joinToString(" ")
        val emoji = myReactions[id] ?: return text
        val sticker = Stickers.forEmoji(emoji) ?: return text
        val start = text.indexOf(emoji).takeIf { it >= 0 } ?: return text
        val picture = Stickers.drawable(this, sticker, (getTextSize() * STICKER_BADGE_SCALE).toInt()) ?: return text
        return SpannableString(text).apply {
            setSpan(ImageSpan(picture, ImageSpan.ALIGN_BOTTOM), start, start + emoji.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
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

    private var contactsForAddLoaded = false
    /** Opened while putting a group text together: the "add people" box opens as soon as the chat is drawn. */
    private var openAddPeopleWhenReady = false
    /** Going to another chat after someone was added or taken off: more changes wait until it's there. */
    private var switchingChat = false
    /** People texted lately, offered as one-tap pills in the "add people" box (looked up once). */
    private var suggestedPeople: List<SimpleContact>? = null

    private fun setupAdapter() {
        val latestThreadItems = getThreadItems()

        runOnUiThread {
            threadItems = latestThreadItems
            refreshMenuItems()
            getOrCreateThreadAdapter().apply {
                val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
                val lastPosition = itemCount - 1
                val lastVisiblePosition = layoutManager.findLastVisibleItemPosition()
                // texts came while you were away: the chat opens at the first of them, under the "new texts" line
                val newLineAt = if (jumpToNewLine && !movedListByHand) latestThreadItems.indexOfFirst { it is ThreadNewLine } else -1
                if (newLineAt >= 0) {
                    // marked done only once the jump really happened (a newer redraw can replace this one first)
                    updateMessages(latestThreadItems, newLineAt, alignTop = true) {
                        jumpToNewLine = false
                        heldAtNewLine = true
                    }
                } else {
                    // until you scroll the chat yourself, it always shows the newest text
                    val stays = movedListByHand || heldAtNewLine
                    val shouldScrollToBottom = !stays ||
                        (currentList.lastOrNull() != latestThreadItems.lastOrNull() && lastPosition - lastVisiblePosition <= 1)
                    updateMessages(latestThreadItems, if (shouldScrollToBottom) latestThreadItems.lastIndex else -1)
                }
            }
            // drawn: the unread texts among them are marked read now (not before, so the chat isn't kept waiting)
            markShownTextsRead()
        }

        if (openAddPeopleWhenReady) {
            openAddPeopleWhenReady = false
            runOnUiThread {
                if (!isDestroyed && !isFinishing && !binding.threadAddContacts.isVisible()) managePeople()
            }
        }
        // the people list for "add someone" is loaded once per chat, not on every refresh
        if (contactsForAddLoaded) return
        contactsForAddLoaded = true
        SimpleContactsHelper(this).getAvailableContacts(false) { contacts ->
            // the privately stored contacts too (read here, off the screen's thread, if the chat didn't need them)
            val stored: ArrayList<SimpleContact> = privateContacts.ifEmpty {
                try {
                    getPrivateContacts()
                } catch (_: Exception) {
                    ArrayList<SimpleContact>()
                }
            }
            contacts.addAll(stored)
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

    private var pinchReady = false

    /** The size shown in the middle of the chat while it is pinched ("130%"). */
    private var pinchSizePill: TextView? = null

    /** "Back to normal size", shown for a few seconds at the top of the chat after a pinch. */
    private var normalSizePill: TextView? = null
    private val hideNormalSizePill = Runnable { normalSizePill?.beGone() }

    /** The words' size every chat starts with: Chat look's size for all chats. */
    private fun normalTextScale(): Int = chatLooks.defaultLook.textScale ?: ChatLook.DEFAULT_TEXT_SCALE

    /** This chat's own words size, when it has one that isn't the normal size. */
    private fun ownTextScale(): Int? =
        if (threadId <= 0L) null else chatLooks.lookFor(threadId).textScale?.takeIf { it != normalTextScale() }

    /**
     * Pinching the chat with two fingers makes its words bigger or smaller, as you go. The size is kept for this
     * chat: it is the same as Chat look › Text size. While pinching, only the words on screen change size (the
     * whole chat redrawn at every step made it jumpy) and the text between the fingers stays where it is; the rest
     * catches up once when the fingers come off. It stops for a moment at the normal size, so that is easy to hit.
     */
    private fun setupPinchToZoom() {
        if (pinchReady) return
        pinchReady = true
        val list = binding.threadMessagesList
        val listener = object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            private var startScale = ChatLook.DEFAULT_TEXT_SCALE
            private var startSpan = 1f
            private var shownScale = ChatLook.DEFAULT_TEXT_SCALE
            private var normal = ChatLook.DEFAULT_TEXT_SCALE

            private fun currentScale(): Int {
                val looks = chatLooks
                val look = if (threadId <= 0L) looks.defaultLook else looks.lookFor(threadId).over(looks.defaultLook)
                return look.textScale ?: ChatLook.DEFAULT_TEXT_SCALE
            }

            override fun onScaleBegin(detector: android.view.ScaleGestureDetector): Boolean {
                startScale = currentScale()
                shownScale = startScale
                normal = normalTextScale()
                startSpan = detector.currentSpan.coerceAtLeast(1f)
                binding.root.removeCallbacks(hideNormalSizePill)
                normalSizePill?.beGone()
                showPinchSize(startScale)
                return true
            }

            override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                val wanted = (startScale * detector.currentSpan / startSpan).roundToInt()
                    .coerceIn(ChatLook.MIN_TEXT_SCALE, ChatLook.MAX_TEXT_SCALE)
                // close to the normal size, it stays at the normal size
                val picked = if (kotlin.math.abs(wanted - normal) <= PINCH_SNAP) normal else wanted
                if (picked != shownScale) {
                    if (picked == normal) list.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    shownScale = picked
                    resizeWordsKeepingSpot(getTextSize() * picked / PERCENT, detector.focusY)
                    showPinchSize(picked)
                }
                return true
            }

            override fun onScaleEnd(detector: android.view.ScaleGestureDetector) {
                pinchSizePill?.beGone()
                val picked = shownScale
                // dates and the other small parts catch up with the words, once, now the fingers are off
                (list.adapter as? ThreadAdapter)?.updateLook(
                    chatLooks.resolve(threadId).copy(textSizePx = getTextSize() * picked / PERCENT),
                    useChatPhoto = participants.size == 1
                )
                if (threadId <= 0L) return
                if (picked != normal) showNormalSizePill()
                if (picked == startScale) return
                val thread = threadId
                // the normal size is kept as "no size of its own", so the chat follows Chat look's size for all chats
                saveTextScale(thread, picked.takeIf { it != normal })
            }
        }
        val detector = android.view.ScaleGestureDetector(this, listener)
        list.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                detector.onTouchEvent(e)
                // two fingers: the pinch takes over from scrolling and from tapping a bubble
                return e.pointerCount > 1 || detector.isInProgress
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                detector.onTouchEvent(e)
            }

            override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}
        })
    }

    /**
     * Changes the size of the words in the bubbles on screen straight away, keeping the text under the fingers
     * ([focusY]) where it was: the row there is found first, then put back under the fingers once the list has
     * been laid out again with the new size.
     */
    private fun resizeWordsKeepingSpot(sizePx: Float, focusY: Float) {
        val list = binding.threadMessagesList
        val adapter = list.adapter as? ThreadAdapter ?: return
        val manager = list.layoutManager as? LinearLayoutManager
        val under = list.findChildViewUnder(list.width / 2f, focusY)
        val position = under?.let { list.getChildAdapterPosition(it) } ?: RecyclerView.NO_POSITION
        // how far down that row the fingers are, as a part of its height
        val within = if (under != null && under.height > 0) ((focusY - under.top) / under.height).coerceIn(0f, 1f) else 0f
        adapter.previewTextSize(sizePx)
        if (manager == null || position == RecyclerView.NO_POSITION) return
        list.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (list.viewTreeObserver.isAlive) list.viewTreeObserver.removeOnPreDrawListener(this)
                val row = manager.findViewByPosition(position) ?: return true
                val moved = (row.top + within * row.height - focusY).roundToInt()
                if (moved != 0) list.scrollBy(0, moved)
                return true
            }
        })
    }

    /** Shows the size in the middle of the chat while it is pinched. */
    private fun showPinchSize(scale: Int) {
        val pill = pinchSizePill ?: makeChatPill(centered = true).also { pinchSizePill = it }
        pill.text = getString(R.string.pinch_size_now, scale)
        pill.beVisible()
    }

    /** "Back to normal size" at the top of the chat, for a few seconds. */
    private fun showNormalSizePill() {
        val pill = normalSizePill ?: makeChatPill(centered = false).also {
            it.text = getString(R.string.back_to_normal_size)
            it.setOnClickListener { resetTextSize() }
            normalSizePill = it
        }
        pill.beVisible()
        binding.root.removeCallbacks(hideNormalSizePill)
        binding.root.postDelayed(hideNormalSizePill, NORMAL_SIZE_PILL_MILLIS)
    }

    /** A filled pill over the chat: in its middle ([centered]), or near its top. */
    private fun makeChatPill(centered: Boolean): TextView {
        val density = resources.displayMetrics.density
        val pill = com.scooter1084.texts.helpers.PillUi(this).pill("", selected = true, readAsChosen = false).apply {
            elevation = PILL_ELEVATION_DP * density
            visibility = View.GONE
        }
        val params = ConstraintLayout.LayoutParams(ConstraintLayout.LayoutParams.WRAP_CONTENT, ConstraintLayout.LayoutParams.WRAP_CONTENT).apply {
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            topToTop = R.id.thread_messages_fastscroller
            if (centered) {
                bottomToBottom = R.id.thread_messages_fastscroller
            } else {
                topMargin = (PILL_TOP_MARGIN_DP * density).toInt()
            }
        }
        binding.threadHolder.addView(pill, params)
        return pill
    }

    /** Back to normal size: this chat's words go back to the size every chat starts with. */
    private fun resetTextSize() {
        binding.root.removeCallbacks(hideNormalSizePill)
        normalSizePill?.beGone()
        val thread = threadId
        if (thread <= 0L) return
        saveTextScale(thread, null)
    }

    /**
     * Keeps [scale] as this chat's own words size (null: none of its own), then draws the chat with it. One at a
     * time, in order, so a quick Back to normal size right after a pinch is never undone by the pinch's save.
     */
    private fun saveTextScale(thread: Long, scale: Int?) {
        LOOK_WRITES.execute {
            try {
                chatLooks.setLookFor(thread, chatLooks.lookFor(thread).copy(textScale = scale))
            } catch (_: Exception) {
            }
            runOnUiThread {
                if (isDestroyed || isFinishing || thread != threadId) return@runOnUiThread
                applyChatLook()
                refreshMenuItems()
            }
        }
    }

    private var timeRevealReady = false

    /**
     * Dragging the chat to the left shows every text's exact time at its right, as on other phones; letting go puts
     * the texts back. Up and down still scrolls, and two fingers still zoom (asked for in December 2026).
     */
    private fun setupTimeReveal() {
        if (timeRevealReady) return
        timeRevealReady = true
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        val most = resources.displayMetrics.density * TIME_REVEAL_DP
        var downX = 0f
        var downY = 0f
        var dragging = false
        binding.threadMessagesList.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x
                        downY = e.y
                        dragging = false
                    }

                    MotionEvent.ACTION_MOVE -> if (!dragging && e.pointerCount == 1 && rv.scrollState != RecyclerView.SCROLL_STATE_DRAGGING) {
                        val left = downX - e.x
                        // clearly sideways, to the left: the times come in from the right
                        if (left > slop && left > kotlin.math.abs(e.y - downY) * 2) {
                            dragging = true
                            downX = e.x
                            rv.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                }
                return dragging
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> showTimes(((downX - e.x) / most).coerceIn(0f, 1f))
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                        dragging = false
                        hideTimes()
                    }
                }
            }

            override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}
        })
    }

    /** [progress] 0 to 1: how far the times are in. A bubble moves left only as far as its time needs room. */
    private fun showTimes(progress: Float) {
        val list = binding.threadMessagesList
        val gap = resources.displayMetrics.density * TIME_GAP_DP
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            val wrapper = row.findViewById<View>(R.id.thread_message_wrapper) ?: continue
            val time = row.findViewById<View>(R.id.thread_message_exact_time) ?: continue
            val room = (row.width - row.paddingEnd - wrapper.right).toFloat()
            val need = time.width + gap
            wrapper.animate().cancel()
            time.animate().cancel()
            wrapper.translationX = -(progress * need - room).coerceAtLeast(0f)
            time.visibility = if (progress > 0f) View.VISIBLE else View.INVISIBLE
            time.alpha = progress
            time.translationX = (1f - progress) * need
        }
    }

    private fun hideTimes() {
        val list = binding.threadMessagesList
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            row.findViewById<View>(R.id.thread_message_wrapper)?.animate()?.translationX(0f)?.setDuration(TIME_HIDE_MILLIS)?.start()
            row.findViewById<View>(R.id.thread_message_exact_time)?.let { time ->
                time.animate().alpha(0f).translationX(time.width.toFloat()).setDuration(TIME_HIDE_MILLIS)
                    .withEndAction { time.visibility = View.INVISIBLE }.start()
            }
        }
    }

    /** True once you have dragged the chat yourself; until then it keeps the newest text in sight. */
    private var movedListByHand = false

    private fun setupScrollListener() {
        setupPinchToZoom()
        setupTimeReveal()
        // the list gets shorter when the keyboard opens (in the pop-up above all): keep the newest text in sight
        binding.threadMessagesList.addOnLayoutChangeListener { list, _, _, _, bottom, _, _, _, oldBottom ->
            if (!movedListByHand && !heldAtNewLine && bottom != oldBottom) {
                val last = getOrCreateThreadAdapter().currentList.lastIndex
                if (last >= 0) list.post { (list as RecyclerView).scrollToPosition(last) }
            }
        }
        binding.threadMessagesList.onScroll(
            onScrolled = { dx, dy ->
                tryLoadMoreMessages()
                val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
                val lastVisibleItemPosition = layoutManager.findLastCompletelyVisibleItemPosition()
                val isCloseToBottom =
                    lastVisibleItemPosition >= getOrCreateThreadAdapter().itemCount - SCROLL_TO_BOTTOM_FAB_LIMIT
                val fab = binding.scrollToBottomFab
                if (isCloseToBottom) fab.hide() else fab.show()
                // the newest text is in sight: from here the chat follows new texts again
                if (heldAtNewLine && !binding.threadMessagesList.canScrollVertically(1)) heldAtNewLine = false
            },
            onScrollStateChanged = { newState ->
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    movedListByHand = true
                    jumpToNewLine = false
                }
                if (newState == RecyclerView.SCROLL_STATE_IDLE) tryLoadMoreMessages()
            }
        )
    }

    private fun handleItemClick(any: Any) {
        when {
            any is Message && any.isScheduled -> showScheduledMessageInfo(any)
            any is Message && any.body.isNotBlank() -> offerReadIt(any)
            // a chat that can't take a reply: a text that didn't go can't be sent again either
            any is ThreadError && isSpecialNumber() -> toast(R.string.invalid_short_code)
            any is ThreadError -> {
                // what's being typed is never replaced: the text that didn't go is put after it
                val box = binding.messageHolder.threadTypeMessage
                val now = box.value
                val failed = any.messageText
                val combined = when {
                    now.isEmpty() -> failed
                    failed.isEmpty() || now == failed || now.endsWith(" $failed") -> now
                    else -> "$now $failed"
                }
                if (combined != now) {
                    box.setText(combined)
                    box.setSelection(box.text?.length ?: 0)
                }
                // a plain text goes again in its own place; a failed picture text's words go as a new text (its
                // number is a picture text's, and would change an unrelated plain text with the same number)
                messageToResend = if (any.isMms) null else any.messageId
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
                markShownTextsRead()
            }
        }

        messagesToRemove.forEach { message ->
            val messageId = message.id
            if (message.isScheduled) {
                deleteScheduledMessage(messageId)
                cancelScheduleSendPendingIntent(messageId)
            } else {
                if (toRecycleBin) {
                    moveMessageToRecycleBin(message)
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
                markShownTextsRead()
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
                markShownTextsRead()
            }
        }
    }

    /** Reads the texts before [cutoff] into the chat. The ones that were added; none when there are no more. */
    private fun fetchOlderMessages(cutoff: Int): List<Message> {
        // the recycle bin shows only its own texts, all read when it opened
        if (isRecycleBin) {
            allMessagesFetched = true
            return emptyList()
        }
        val inBin = recycleBinCheck()
        var from = cutoff
        var more = true
        while (more) {
            val olderFromProvider = getMessages(threadId, from, includeScheduledMessages = false)
            if (olderFromProvider.isEmpty()) break
            val messageSnapshot = messages.toSortedMessages()
            // texts in the recycle bin stay out of the chat here too, whether the bin is on or off
            val older = olderFromProvider.filterNotInByKey(messageSnapshot) { it.getStableId() }.filterNot { inBin(it) }
            if (older.isNotEmpty()) {
                messages = (older + messageSnapshot).toSortedMessages()
                return older
            }
            // every one of these is in the bin (or shown already): the ones before them are read next
            val next = olderFromProvider.minOf { it.date }
            more = next < from
            from = next
        }
        allMessagesFetched = true
        return emptyList()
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
            acceptKeyboardPictures()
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
                // The keyboard is told this is a one-line text box with a Send key (a box of several lines gets a
                // new-line key instead), with capitals at the start of sentences and corrections as usual. The box
                // itself still shows a long text over several lines, so it can be read back before it goes.
                // (Until December 2026 the keyboard was told no kind of text at all: one line, and some keyboards
                // turned their suggestions off.)
                threadTypeMessage.setRawInputType(
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                )
                threadTypeMessage.imeOptions = EditorInfo.IME_ACTION_SEND
                threadTypeMessage.setOnEditorActionListener { _, action, _ ->
                    when (action) {
                        EditorInfo.IME_ACTION_SEND -> {
                            sendOnEnter()
                            true
                        }
                        // a keyboard that also says "Done" after "Send" for the same press: nothing more is sent, and
                        // the keyboard stays up for the next text
                        EditorInfo.IME_ACTION_DONE -> true
                        else -> false
                    }
                }

                // Enter from a keyboard that sends keys (or a keyboard plugged in): sent once, when the key comes up.
                // Pressing it down only keeps it from starting a new line; Shift+Enter still starts one.
                threadTypeMessage.setOnKeyListener { _, keyCode, event ->
                    val isEnter = keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    if (!isEnter || event.isShiftPressed) return@setOnKeyListener false
                    if (event.action == KeyEvent.ACTION_UP) sendOnEnter()
                    true
                }
            }

            confirmManageContacts.setOnClickListener {
                hideKeyboard()
                threadAddContacts.beGone()
                // each change already brings up the chat with exactly those people (see goToPeopleChat): while it is
                // on its way there, it isn't opened a second time
                if (switchingChat) return@setOnClickListener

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
        setupCommentUi()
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

    /**
     * The chat's people for its first drawing, from the app's own copy of its texts, without asking the phone, when
     * that copy is clear: one person, the same in every text. Otherwise (a group, a new chat, or the phone was asked
     * a short while ago anyway) as [setupParticipants]. [setupThread] checks them with the phone straight after.
     */
    private fun setupFirstParticipants() {
        if (participants.isNotEmpty()) return
        val onPhone = messages.filterNot { it.isScheduled }
        val person = onPhone.firstOrNull()?.participants?.singleOrNull()
        val address = person?.phoneNumbers?.firstOrNull()?.normalizedNumber
        val samePersonEverywhere = person != null && !address.isNullOrEmpty() && onPhone.all { message ->
            message.participants.size == 1 &&
                message.participants[0].phoneNumbers.firstOrNull()?.normalizedNumber == address
        }
        val askedRecently = threadId > 0L && MessagingCache.participantsCache.getRecent(threadId) != null
        if (person == null || !samePersonEverywhere || isRecycleBin || askedRecently) {
            setupParticipants()
            return
        }
        participants = arrayListOf(person).deepCopyContacts()
        runOnUiThread {
            maybeDisableShortCodeReply()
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
        val isGroup = participants.size > 1
        // a group without its own name shows everyone's first names, without titles ("Jane, Bob, Aunt Sue")
        val groupNames = if (isGroup && conversation?.usesCustomTitle != true) {
            GroupNames.label(participants.map { it.name }).takeIf { it.isNotBlank() }
        } else {
            null
        }
        binding.threadToolbar.title = when {
            groupNames != null -> groupNames
            !title.isNullOrEmpty() -> title
            else -> participants.getThreadTitle()
        }
        showWholeTitle(twoLines = isGroup)
    }

    /** The toolbar's own title size, kept so a chat with one person gets it back. */
    private var titleSizePx = 0f

    /** A group's names may take two lines at the top, a little smaller, so more of them show. */
    private fun showWholeTitle(twoLines: Boolean) {
        val toolbar = binding.threadToolbar
        val shown = toolbar.title?.toString() ?: return
        for (i in 0 until toolbar.childCount) {
            val view = toolbar.getChildAt(i) as? android.widget.TextView ?: continue
            if (view.text?.toString() != shown) continue
            if (titleSizePx == 0f) titleSizePx = view.textSize
            if (twoLines) {
                view.setSingleLine(false)
                view.maxLines = 2
                view.ellipsize = TextUtils.TruncateAt.END
                val smaller = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, GROUP_TITLE_SP, resources.displayMetrics)
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(titleSizePx, smaller))
            } else {
                view.setSingleLine(true)
                view.ellipsize = TextUtils.TruncateAt.END
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSizePx)
            }
            break
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupSIMSelector() {
        // the SIMs as read off the screen's thread when the chat opened (asked of the phone here only if not yet)
        val availableSIMs = knownActiveSims() ?: readActiveSims()
        (binding.threadMessagesList.adapter as? ThreadAdapter)?.updateSimCount(availableSIMs.size)
        // down to one SIM (or none): no old SIM may be picked to send from
        if (availableSIMs.size <= 1) availableSIMCards = emptyList()
        if (availableSIMs.size > 1) {
            // the list made afresh each time (it used to grow by the same SIMs again on every refresh)
            val simCards = ArrayList<SIMCard>()
            availableSIMs.forEachIndexed { index, subscriptionInfo ->
                var label = subscriptionInfo.displayName?.toString() ?: ""
                if (subscriptionInfo.number?.isNotEmpty() == true) {
                    label += " (${subscriptionInfo.number})"
                }
                val simCard = SIMCard(index + 1, subscriptionInfo.subscriptionId, label)
                simCards.add(simCard)
            }
            availableSIMCards = simCards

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
        availableSIMs: List<SubscriptionInfo>,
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
            showSuggestedPeople()
        }
    }

    /** One-tap pills under the "add people" box: people texted lately who aren't in this chat yet. */
    private fun showSuggestedPeople() {
        val known = suggestedPeople
        if (known == null) {
            ensureBackgroundThread {
                val found = try {
                    getSuggestedContacts(privateContacts.ifEmpty { getPrivateContacts() })
                } catch (_: Exception) {
                    ArrayList<SimpleContact>()
                }
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    suggestedPeople = found
                    showSuggestedPeople()
                }
            }
            return
        }
        val inChat = participants.flatMap { contact -> contact.phoneNumbers.map { it.normalizedNumber } }.toSet()
        val offered = known.filter { person ->
            person.phoneNumbers.isNotEmpty() && person.phoneNumbers.none { it.normalizedNumber in inChat }
        }.take(MOST_SUGGESTED_PEOPLE)
        val row = binding.addPeopleSuggestions
        row.removeAllViews()
        binding.addPeopleSuggestionsScroll.beVisibleIf(offered.isNotEmpty())
        val ui = PillUi(this)
        val gap = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.medium_margin)
        offered.forEach { person ->
            val pill = ui.pill(getString(R.string.add_suggested_person, person.name), selected = false, readAsChosen = false).apply {
                contentDescription = getString(R.string.add_suggested_person_description, person.name)
                setOnClickListener {
                    val number = person.phoneNumbers.first()
                    val id = number.normalizedNumber.hashCode()
                    addSelectedContact(person.copy(rawId = id, contactId = id, phoneNumbers = arrayListOf(number)))
                }
            }
            row.addView(pill, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = gap })
        }
    }

    /**
     * Someone was added to or taken off this chat: the chat with exactly those people comes up right away, with its
     * texts, or blank when there's no chat with them yet (nothing is sent). The "add people" box stays open there, and
     * what was typed goes along. A hidden chat asks for the fingerprint or screen lock first; without it, the change
     * is undone. So is a change that leads to no other chat (the same people, or the phone can't say which chat):
     * the people in the box are always the people of the chat on screen, and a text sent from it goes only to them.
     * While the chat is changing, nothing can be sent from here (see [hasSomeoneToSendTo]).
     */
    private fun goToPeopleChat(before: ArrayList<SimpleContact>) {
        val numbers = LinkedHashSet<String>()
        participants.forEach { contact -> contact.phoneNumbers.forEach { numbers.add(it.normalizedNumber) } }
        if (numbers.isEmpty()) {
            undoPeopleChange(before)
            return
        }
        switchingChat = true
        ensureBackgroundThread {
            val newThreadId = try {
                getThreadId(numbers)
            } catch (_: Exception) {
                0L
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (newThreadId == 0L || newThreadId == threadId) {
                    if (newThreadId == 0L) toast(org.fossify.commons.R.string.unknown_error_occurred)
                    undoPeopleChange(before)
                    return@runOnUiThread
                }
                // a hidden or locked chat asks for the fingerprint or screen lock before it shows
                val guarded = chatFlags.isHidden(newThreadId) || chatFlags.isLocked(newThreadId)
                if (guarded && !ChatLock.wasJustUnlocked(newThreadId)) {
                    ChatLock.ask(this, getString(R.string.unlock_chat_title)) { unlocked ->
                        if (unlocked) {
                            ChatLock.markUnlocked(newThreadId)
                            openPeopleChat(newThreadId, numbers)
                        } else {
                            undoPeopleChange(before)
                        }
                    }
                } else {
                    openPeopleChat(newThreadId, numbers)
                }
            }
        }
    }

    /** The chat stays as it is: the people in the box go back to its own people. */
    private fun undoPeopleChange(before: ArrayList<SimpleContact>) {
        switchingChat = false
        participants = before
        showSelectedContacts()
        showSuggestedPeople()
        updateMessageType()
    }

    private fun openPeopleChat(newThreadId: Long, numbers: Set<String>) {
        if (isDestroyed || isFinishing) return
        // what's typed goes along to that chat (so it doesn't stay behind as this chat's draft), and so do photos
        // and files in the box: they're kept as that chat's draft, which it puts back in its box
        val typed = binding.messageHolder.threadTypeMessage.value
        binding.messageHolder.threadTypeMessage.setText("")
        val files = getAttachmentSelections().map { KeptFiles.Kept(it.uri.toString(), it.mimetype, it.filename) }
        if (files.isNotEmpty()) {
            getAttachmentsAdapter()?.clear()
            val app = applicationContext
            DraftFiles.later { DraftFiles.add(app, newThreadId, files) }
        }
        Intent(this, ThreadActivity::class.java).apply {
            putExtra(THREAD_ID, newThreadId)
            putExtra(THREAD_NUMBER, if (numbers.size == 1) numbers.first() else Gson().toJson(numbers))
            if (typed.isNotEmpty()) putExtra(THREAD_TEXT, typed)
            putExtra(KEEP_ADDING_PEOPLE, true)
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startActivity(this)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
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

                // anyone can be taken off, as long as someone is left
                selectedContactRemove.beVisibleIf(participants.size > 1)
                selectedContactRemove.setOnClickListener {
                    if (participants.size > 1) {
                        removeSelectedContact(contact.rawId)
                    }
                }
                views.add(root)
            }
        }
        showSelectedContact(views)
    }

    private fun addSelectedContact(contact: SimpleContact) {
        if (switchingChat) return
        binding.addContactOrNumber.setText("")
        if (participants.map { it.rawId }.contains(contact.rawId)) {
            return
        }

        val before = ArrayList(participants)
        // a new list, never the old one changed in place: that one may also be a scheduled text's people, or the
        // chat's people kept for the next opening
        participants = ArrayList(participants).apply { add(contact) }
        showSelectedContacts()
        showSuggestedPeople()
        updateMessageType()
        goToPeopleChat(before)
    }

    private fun markAsUnread() {
        // nothing still waiting is marked read after this; and this runs after any marking already under way
        markingReadStopped = true
        MARK_READ_QUEUE.execute {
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

    /**
     * The chat's texts as drawn. Writes nothing: unread texts it draws while the chat is on the screen are noted, and
     * marked read only once they are drawn ([markShownTextsRead]), so the chat comes up without waiting for that.
     */
    private fun getThreadItems(): List<ThreadItem> {
        if (isFinishing) {
            return emptyList()
        }

        val messageSnapshot = messages.toSortedMessages()
        val items = ArrayList<ThreadItem>()

        // texts such as: Loved “see you at 6” are shown as an emoji under the text they are about
        val reactions = Reactions.collect(
            messageSnapshot,
            ownTarget = { reactionTargets.targetOf(it) },
            stickerReactions = reactionTargets.stickerReactions(messageSnapshot),
        )
        if (reactions.badges != reactionBadges || reactions.mine != myReactions) {
            reactionBadges = reactions.badges
            myReactions = reactions.mine
            badgeVersion++
        }

        val subscriptionIdToSimId = HashMap<Int, String>()
        subscriptionIdToSimId[-1] = "?"
        // the SIMs as read when the chat opened (off the screen's thread), not asked of the phone on every redraw
        (knownActiveSims() ?: readActiveSims()).forEachIndexed { index, subscriptionInfo ->
            subscriptionIdToSimId[subscriptionInfo.subscriptionId] = "${index + 1}"
        }

        var prevDateTime = 0
        var prevSIMId = -2
        // texts only count as read while the chat is really on screen (not behind Home, not still locked)
        val canMarkRead = isActivityVisible && isChatShown
        // the "new texts" line goes above the first of the texts that came while you were away
        val newIds = newLineIds
        val newCount = if (newIds.isEmpty()) 0 else messageSnapshot.count {
            val key = it.getStableId()
            key in newIds && key !in reactions.hidden
        }
        var newLineDue = newCount > 0
        val cnt = messageSnapshot.size
        for (i in 0 until cnt) {
            val message = messageSnapshot.getOrNull(i) ?: continue
            if (message.getStableId() in reactions.hidden) {
                if (!message.read && canMarkRead) noteUnreadDrawn(message)
                continue
            }
            if (newLineDue && message.getStableId() in newIds) {
                items.add(ThreadNewLine(newCount))
                newLineDue = false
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
                items.add(ThreadError(message.id, message.body, message.isMMS))
            }

            if (message.type == Telephony.Sms.MESSAGE_TYPE_OUTBOX) {
                items.add(ThreadSending(message.id))
            }

            if (!message.read && canMarkRead) noteUnreadDrawn(message)

            if (i == cnt - 1 && (message.type == Telephony.Sms.MESSAGE_TYPE_SENT)) {
                items.add(
                    ThreadSent(
                        messageId = message.id,
                        // a group text's copy in the group chat (sent to each person separately) never says Delivered
                        // by itself: older ones were written as delivered before anything went
                        delivered = message.status == Telephony.Sms.STATUS_COMPLETE &&
                            (message.isMMS || message.participants.size <= 1)
                    )
                )
            }
            prevSIMId = message.subscriptionId
        }

        waitingPreview?.let { items.add(ThreadWaiting(it)) }
        return items
    }

    // Unread texts drawn while the chat was on the screen, waiting to be marked read (by their stable id), and the
    // ones already marked (the copy in memory still says unread until the chat is next read from the phone, so they
    // aren't marked again on every redraw). Both only touched inside synchronized(unreadDrawn).
    private val unreadDrawn = LinkedHashMap<Long, Message>()
    private val markedReadIds = HashSet<Long>()

    // set when the user marks the chat unread: nothing waiting is marked read after that
    @Volatile
    private var markingReadStopped = false

    private fun noteUnreadDrawn(message: Message) {
        val key = message.getStableId()
        synchronized(unreadDrawn) {
            if (key !in markedReadIds) unreadDrawn[key] = message
        }
    }

    /**
     * Each time the chat comes on the screen (off the screen's thread, before anything marks them read): the texts
     * that came in while you were away, read straight from the phone. If there are any, the chat is drawn again with
     * the "new texts" line above the first of them, and opens there.
     */
    private fun noteNewTexts() {
        if (!lookForNewTexts || !isChatShown) return
        lookForNewTexts = false
        val thread = threadId.toString()
        val ids = HashSet<Long>()
        contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
            arrayOf(thread),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) ids.add(generateStableId(THREAD_RECEIVED_MESSAGE, cursor.getLong(0) shl 1))
        }
        contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID),
            "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}",
            arrayOf(thread),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) ids.add(generateStableId(THREAD_RECEIVED_MESSAGE, (cursor.getLong(0) shl 1) or 1L))
        }
        if (ids.isEmpty()) {
            // nothing new since last time: an old line goes away
            if (newLineIds.isNotEmpty()) {
                newLineIds = emptySet()
                setupAdapter()
            }
            return
        }
        newLineIds = ids
        jumpToNewLine = true
        // new texts: the chat goes to them, even if you had scrolled up last time
        runOnUiThread { movedListByHand = false }
        setupAdapter()
    }

    /**
     * Called on the screen's thread just after the chat's texts are drawn: the unread ones among them are marked
     * read now, one after another off the screen's thread, then the chat list, unread widget and watch catch up. Only
     * while the chat is really on the screen (not behind Home, not still locked); otherwise they wait for next time.
     */
    /** True while the whole-app lock is (being) shown over the app: nothing counts as seen until it is passed. */
    private fun appLockShowing(): Boolean = try {
        appLockManager.isLocked()
    } catch (_: Exception) {
        false
    }

    private fun markShownTextsRead() {
        if (!isActivityVisible || !isChatShown || isFinishing || markingReadStopped || holdMarkingRead || isRecycleBin || appLockShowing()) return
        val batch = synchronized(unreadDrawn) {
            val waiting = unreadDrawn.values.toList()
            unreadDrawn.clear()
            waiting
        }
        if (batch.isEmpty()) return
        val thread = threadId
        val app = applicationContext
        MARK_READ_QUEUE.execute {
            if (markingReadStopped) return@execute
            try {
                app.markMessagesRead(thread, batch)
                synchronized(unreadDrawn) { batch.forEach { markedReadIds.add(it.getStableId()) } }
                bus?.post(Events.RefreshConversations())
            } catch (_: Exception) {
                // left unmarked: they are noted again on the next redraw, and opening the chat marks it all read
            }
        }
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

    private fun getOrCreateAttachmentsAdapter(): AttachmentsAdapter {
        getAttachmentsAdapter()?.let { return it }
        val adapter = AttachmentsAdapter(
            activity = this,
            recyclerView = binding.messageHolder.threadAttachmentsRecyclerview,
            onAttachmentsRemoved = {
                binding.messageHolder.threadAttachmentsRecyclerview.beGone()
                checkSendMessageAvailability()
                // photos taken out of the box don't come back with the draft
                clearDraftFiles()
            },
            onReady = { checkSendMessageAvailability() },
            onEditPhoto = { photo -> editPhoto(photo) },
        )
        binding.messageHolder.threadAttachmentsRecyclerview.adapter = adapter
        return adapter
    }

    /** Kept photos and files go (back) into the box; ones already there are left alone. */
    private fun putFilesInBox(files: List<KeptFiles.Kept>) {
        val inBox = getAttachmentSelections().map { it.uri.toString() }.toSet()
        val toAdd = files.filter { it.uri !in inBox && it.source !in inBox }
        if (toAdd.isEmpty()) return
        val adapter = getOrCreateAttachmentsAdapter()
        binding.messageHolder.threadAttachmentsRecyclerview.beVisible()
        toAdd.forEach { file ->
            val uri = Uri.parse(file.uri)
            // a photo is made small enough for a picture message again (quick if it already is)
            val shrink = file.mimetype.isImageMimeType() && !file.mimetype.isGifMimeType()
            adapter.addAttachment(AttachmentSelection(id = file.uri, uri = uri, mimetype = file.mimetype, filename = file.filename, isPending = shrink))
        }
        checkSendMessageAvailability()
    }

    /**
     * Stickers and GIFs sent from the keyboard (like Scooter Keyboard's stickers), and pictures pasted into the
     * message box, go in as attachments. Telling Android which kinds the box takes is what lets keyboards send them.
     */
    private fun acceptKeyboardPictures() {
        ViewCompat.setOnReceiveContentListener(binding.messageHolder.threadTypeMessage, KEYBOARD_PICTURE_TYPES) { _, payload ->
            val split = payload.partition { it.uri != null }
            val pictures = split.first ?: return@setOnReceiveContentListener split.second
            val clipType = pictures.clip.description.takeIf { it.mimeTypeCount > 0 }?.getMimeType(0)
            val uris = (0 until pictures.clip.itemCount).mapNotNull { pictures.clip.getItemAt(it).uri }
            ensureBackgroundThread {
                // copied into the app straight away: the keyboard's permission to read its picture doesn't last.
                // [pictures] is used here so it stays alive (and the permission with it) until the copy is done.
                val copies = uris.mapNotNull { uri -> copyKeyboardPicture(uri, contentResolver.getType(uri) ?: clipType) }
                pictures.linkUri
                runOnUiThread {
                    if (copies.isEmpty()) toast(org.fossify.commons.R.string.unknown_error_occurred)
                    copies.forEach { addAttachment(it) }
                }
            }
            split.second
        }
        // a keyboard that is already open learns about pictures only when the box is set up again for it
        val box = binding.messageHolder.threadTypeMessage
        if (box.hasFocus()) getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.restartInput(box)
    }

    private fun copyKeyboardPicture(uri: Uri, mimeType: String?): Uri? = try {
        val extension = when {
            mimeType == null -> ".png"
            mimeType.isGifMimeType() -> ".gif"
            mimeType.endsWith("webp") -> ".webp"
            mimeType.endsWith("jpeg") || mimeType.endsWith("jpg") -> ".jpg"
            else -> ".png"
        }
        val file = File(getAttachmentsDir(), "keyboard_${System.currentTimeMillis()}_${uri.hashCode().toUInt()}$extension")
        contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: error("can't open")
        getMyFileUri(file)
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }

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

        val adapter = getOrCreateAttachmentsAdapter()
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
     * Undo send: the text moves straight into the chat and waits there a few seconds, with a small
     * Undo under it. The message box is free at once for the next text. Undo puts the text (and
     * any photos) back in the box. Leaving the chat sends a waiting text straight away, and sending
     * another text sends the waiting one first, so texts always go out in the order they were sent.
     * Exactly what was in the box when send was tapped is what goes out.
     */
    private fun sendWithUndo() {
        // a scheduled text is being saved, or was just found sent while it was being changed: a quick second tap
        // (or Enter arriving twice) neither schedules it twice nor sends the changes in the box
        if (schedulingNow || android.os.SystemClock.uptimeMillis() < sendPausedUntil) return
        val box = binding.messageHolder.threadTypeMessage
        val selections = getAttachmentSelections().toList()
        val typed = withComment(box.value, hasFiles = selections.isNotEmpty())
        if (typed.isEmpty() && selections.isEmpty()) {
            // a second tap on send, after the text already moved into the chat, does nothing
            if (waitingId == null) sendMessage()
            return
        }
        // photos still being made ready: send stays off until they are (a scheduled text too, so the smaller
        // photo is the one kept for it)
        if (selections.any { it.isPending }) return
        // a scheduled text goes its own way. With the Undo time Off a text still takes the road below, the same
        // one as a text whose Undo time is up: it shows in the chat at once, and one that can't go comes back
        if (isScheduledMessage) {
            sendMessage()
            return
        }
        // who it's to isn't known yet: nothing is held or sent, and the text stays in the box
        val addresses = participants.getAddresses()
        if (!hasSomeoneToSendTo(addresses)) return
        if (confirmGroupMessageSendIfNeeded()) return

        sendPendingMessageNow()
        val text = removeDiacriticsIfNeeded(typed)
        val subscriptionId = availableSIMCards.getOrNull(currentSIMCardIndex)?.subscriptionId
            ?: SmsManager.getDefaultSmsSubscriptionId()
        val resend = messageToResend
        val preview = listOfNotNull(
            typed.ifEmpty { null },
            if (selections.isEmpty()) null else resources.getQuantityString(R.plurals.waiting_attachments, selections.size, selections.size),
        ).joinToString("\n")

        val waiting = ChatSends.Waiting(
            id = 0,
            kind = ChatSends.KIND_TEXT,
            threadId = threadId,
            addresses = addresses,
            text = text,
            typed = typed,
            subId = subscriptionId,
            resend = resend,
            preview = preview,
            files = selections.map { KeptFiles.Kept(it.uri.toString(), it.mimetype, it.filename) },
            at = 0L,
        )
        clearCurrentMessage()
        startSendCountdown(waiting)
    }

    /**
     * False (with a short note) while the chat's people haven't loaded yet, or while the chat is changing to the
     * people just added or taken off (see [goToPeopleChat]): then nothing may be held or sent.
     */
    private fun hasSomeoneToSendTo(addresses: List<String>): Boolean {
        if (switchingChat) {
            toast(R.string.chat_people_changing)
            return false
        }
        if (addresses.any { it.isNotBlank() }) return true
        toast(R.string.chat_people_still_loading)
        return false
    }

    /**
     * Enter with Send on Enter on: the same as the Send button. With nothing in the box it does nothing, so a press
     * that arrives twice (as the keyboard's Send and as an Enter key) can only send once: the first one empties the box.
     */
    private fun sendOnEnter() {
        val box = binding.messageHolder.threadTypeMessage
        if (box.value.isEmpty() && getAttachmentSelections().isEmpty()) return
        sendWithUndo()
    }

    /** Undo: the text and its photos go back into the message box, ahead of anything typed since. */
    private fun putBackInBox(text: String, files: List<KeptFiles.Kept>, resend: Long?) {
        val box = binding.messageHolder.threadTypeMessage
        val now = box.value
        // a comment comes back as a comment: its quote over the box again, and only its words in the box
        val comment = Comments.parse(text)
        if (comment != null) showComment(comment.quoteLine)
        val typed = comment?.words ?: text
        if (typed.isNotEmpty()) {
            box.setText(if (now.isEmpty()) typed else "$typed $now")
            box.setSelection(box.text?.length ?: 0)
        }
        messageToResend = resend
        putFilesInBox(files)
        checkSendMessageAvailability()
    }

    /**
     * Waits the Undo time before [waiting] really goes. It shows as its preview at the bottom of the chat,
     * with a small "Sending…" and Undo under it. The line stays still (no ticking countdown), so the chat is
     * calm while the text waits. It is kept by [ChatSends], not just this screen, so Back, turning the phone
     * or closing the app neither sends it early nor loses it.
     *
     * With the Undo time Off it goes at once, but still this way: kept by [ChatSends] first, then sent just like
     * one whose time is up. (Until December 2026 it went a separate, older way that could clear the box
     * without the text showing in the chat or going out.)
     */
    private fun startSendCountdown(waiting: ChatSends.Waiting) {
        // one thing waits at a time; whatever is tapped while it waits is ignored, never sent early
        if (waitingId != null) return
        val seconds = maxOf(config.undoSendSeconds, 0)
        val held = ChatSends.hold(applicationContext, waiting.copy(at = System.currentTimeMillis() + seconds * MILLIS_IN_SECOND))
        showWaiting(held)
        if (seconds == 0) sendPendingMessageNow()
    }

    /** Shows a waiting text at the bottom of the chat and sends it from here when its time is up. */
    private fun showWaiting(waiting: ChatSends.Waiting) {
        // The wait is timed here, not by anything on screen, so scrolling the text out of sight
        // can neither send it early nor lose it.
        waitingId = waiting.id
        waitingPreview = waiting.preview
        sendTimer.removeCallbacks(sendWhenTimeIsUp)
        sendTimer.postDelayed(sendWhenTimeIsUp, maxOf(0L, waiting.at - System.currentTimeMillis()))
        showWaitingChange()
    }

    /** Back in the chat: a text still waiting shows again with Undo; one that went meanwhile is no longer shown waiting. */
    private fun restoreWaiting() {
        val waiting = ChatSends.waitingIn(applicationContext, threadId)
        if (waiting?.id == waitingId) return
        if (waiting != null) {
            showWaiting(waiting)
        } else {
            sendTimer.removeCallbacks(sendWhenTimeIsUp)
            waitingId = null
            waitingPreview = null
            showWaitingChange()
        }
    }

    /** Redraws the chat so a waiting text appears at the bottom, or goes away. */
    private fun showWaitingChange() {
        ensureBackgroundThread {
            val items = getThreadItems()
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                threadItems = items
                getOrCreateThreadAdapter().updateMessages(items, items.lastIndex)
                markShownTextsRead()
            }
        }
    }

    /** Undo: stops the waiting text at once. Nothing can send it after this. */
    private fun cancelPendingSend() {
        val id = waitingId ?: return
        sendTimer.removeCallbacks(sendWhenTimeIsUp)
        waitingId = null
        waitingPreview = null
        val waiting = ChatSends.undo(applicationContext, id)
        showWaitingChange()
        // a reaction just doesn't go; a text goes back in the box
        if (waiting != null && waiting.kind == ChatSends.KIND_TEXT) {
            putBackInBox(waiting.typed, waiting.files, waiting.resend)
        }
    }

    /** Sends the waiting text now: when its time is up, or before the next text (so they go in order). */
    private fun sendPendingMessageNow() {
        val id = waitingId ?: return
        sendTimer.removeCallbacks(sendWhenTimeIsUp)
        waitingId = null
        waitingPreview = null
        refreshedSinceSent = false
        val app = applicationContext
        // one at a time, in the order they were sent, off the screen's thread
        SEND_QUEUE.execute {
            try {
                // On screen only while the chat is really showing. ChatSends always keeps a text that couldn't go
                // as the chat's draft; when the chat isn't showing it also says so in a notification, and this
                // chat (if still open) gets it back in its box through chatSendWatcher.
                val onScreen = isActivityVisible && !isDestroyed
                val result = ChatSends.sendNow(app, id, onScreen) ?: return@execute
                val failed = result.outcome != SendOutcome.HANDED_OFF
                if (!onScreen) {
                    // one that went still closes the pop-up as usual
                    if (!failed && result.waiting.kind == ChatSends.KIND_TEXT) {
                        runOnUiThread { if (!isDestroyed) closePopupAfterSending() }
                    }
                    return@execute
                }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (!failed) {
                        if (result.waiting.kind == ChatSends.KIND_TEXT) closePopupAfterSending()
                    } else if (result.waiting.kind == ChatSends.KIND_TEXT) {
                        // it couldn't go: it's back in the box (and it is the chat's draft), nothing lost
                        putBackInBox(result.waiting.typed, result.waiting.files, result.waiting.resend)
                        // left meanwhile: the box is kept as the draft now
                        if (!isActivityVisible) saveDraftMessage()
                    }
                }
            } catch (_: Throwable) {
                // never takes the app down: ChatSends keeps a text it didn't finish as a draft
            }
        }
        showWaitingChange()
    }

    // ------------------------------------------------------------------ Read it

    /**
     * Tapping a text shows big pills for what can be done with it: Read it, React, Star, Remind me
     * and, for sign-in codes, Copy code. Nothing happens until a pill is tapped; nothing is ever read
     * out or sent without that tap.
     */
    private fun offerReadIt(message: Message) {
        if (waitingId != null) return
        readItBar?.dismiss()
        textPills?.dismiss()
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        fun add(label: Int, action: () -> Unit) {
            actions += getString(label) to action
        }
        add(R.string.read_it) { readOut(message) }
        // the built-in voice takes a moment to load the first time: start now, so Read it begins sooner
        com.scooter1084.texts.helpers.ReadItVoice(applicationContext).voice.takeIf { it != com.scooter1084.texts.helpers.ReadItVoice.PHONE }
            ?.let { com.scooter1084.texts.helpers.BuiltInVoice.warmUp(applicationContext, it) }
        if (!message.isScheduled) {
            // no React in a chat that can't take a reply
            if (!isSpecialNumber()) add(R.string.react) { pickReaction(message) }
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
        textPills = PillSheet.show(this) { box, ui, close ->
            ui.note(box, getString(R.string.text_pills_title))
            ui.choices(box, actions.map { it.first }, -1) { index ->
                close()
                if (waitingId == null || index == 0) actions[index].second()
            }
        }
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
            if (!wasRead && waitingId == null) {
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
                if (isActivityVisible) OpenChat.shown(threadId)
                binding.threadCoordinator.beVisible()
                openKeyboardInPopup()
                cancelChatNotification()
                ensureBackgroundThread {
                    // the "new texts" line, read before the texts are marked read
                    try {
                        noteNewTexts()
                    } catch (_: Exception) {
                    }
                    markThreadMessagesRead(threadId)
                }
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

    /** Nickname and own sound for this chat's person, from the More… sheet. */
    private val personSheets by lazy {
        ChatPersonSheets(this, threadId = { threadId }, chatTitle = ::chatTitle) { number, name -> saveNickname(number, name) }
    }

    private fun chatTitle(): String = participants.firstOrNull()?.name ?: conversation?.title.orEmpty()

    private fun chatNumber(): String? = participants.singleOrNull()?.phoneNumbers?.firstOrNull()?.normalizedNumber

    private fun saveNickname(number: String, name: String?) {
        Nicknames(applicationContext).set(number, name)
        ensureBackgroundThread {
            // a nickname wins over an old custom chat name, as in Chat look
            getConversations(threadId).firstOrNull()?.let { insertOrUpdateConversation(it, cachedConv = null) }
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

    /** Copies a sign-in code, marked private and cleared again a minute later. */
    private fun copyCode(code: String) {
        try {
            CodeClipboard.copy(this, code)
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
        PillSheet.show(this) { box, ui, close ->
            ui.note(box, title)
            var picked = false // a fast double tap picks only once, so nothing is sent twice
            ui.choices(box, labels, -1) { index ->
                if (!picked) {
                    picked = true
                    close()
                    onPick(index)
                }
            }
        }
    }

    private fun tomorrowMorning() = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, REMINDER_MORNING_HOUR)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
    }.timeInMillis

    /** Mute: this chat's texts still arrive, but without a notification, for as long as picked. */
    private fun pickMuteTime() {
        com.scooter1084.texts.helpers.QuietChats.pick(this, listOf(threadId)) {
            cancelChatNotification()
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
        fun remindAt(at: Long) {
            val who = conversation?.title ?: participants.firstOrNull()?.name.orEmpty()
            val sentAt = if (sent != null) sent.millis() else now
            val text = sent?.body.orEmpty()
            noReplyReminders.set(threadId, who, text, sentAt, at)
            toast(R.string.no_reply_set)
            refreshMenuItems()
        }
        pillSheet(getString(R.string.no_reply_question), times.map { getString(it.first) } + getString(R.string.remind_pick_time)) { index ->
            if (index == times.size) PickTime.ask(this, picked = { remindAt(it) }) else remindAt(times[index].second)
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
            R.id.cab_comment -> startComment(first)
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

    /** The first line of the comment being written (see [Comments]); null when the box isn't a comment. */
    private var commentQuote: String? = null

    /** Comment: what's typed next goes out under a short quote of [message], so anyone can tell what it answers. */
    private fun startComment(message: Message) {
        // a chat that can't take a reply (a sender with letters, or "Unknown sender")
        if (isSpecialNumber()) {
            toast(R.string.invalid_short_code)
            return
        }
        val firstName = message.senderName.trim().substringBefore(' ').takeIf { it.isNotEmpty() }
        showComment(Comments.quoteLine(message, isGroup = participants.size > 1, writerFirstName = firstName))
        val box = binding.messageHolder.threadTypeMessage
        box.requestFocus()
        showKeyboard(box)
    }

    private fun showComment(quoteLine: String?) {
        commentQuote = quoteLine
        binding.messageHolder.apply {
            commentHolder.beVisibleIf(quoteLine != null)
            if (quoteLine != null) {
                commentText.text = getString(R.string.commenting_on, quoteLine.removePrefix(Comments.MARK).trim())
            }
        }
    }

    /** What goes out for [typed]: with the comment's quote line on top while a comment is being written. */
    private fun withComment(typed: String, hasFiles: Boolean): String {
        val quote = commentQuote ?: return typed
        if (typed.isEmpty() && !hasFiles) return typed
        if (typed.startsWith(quote)) return typed
        return Comments.textFor(quote, typed)
    }

    /** A comment's quote was tapped: the chat goes up to the text it quotes, which blinks so it's easy to spot. */
    private fun goToQuoted(comment: Message) {
        val shown = threadItems.filterIsInstance<Message>()
        val target = Comments.findTarget(shown, comment)
        val index = target?.let { found -> threadItems.indexOfFirst { (it as? Message)?.getStableId() == found.getStableId() } } ?: -1
        if (index < 0) {
            toast(R.string.comment_target_not_found)
            return
        }
        val list = binding.threadMessagesList
        (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(index, list.height / QUOTED_OFFSET_PARTS)
        list.post {
            val view = list.findViewHolderForAdapterPosition(index)?.itemView ?: return@post
            view.animate().cancel()
            view.alpha = QUOTED_BLINK_ALPHA
            view.animate().alpha(1f).setDuration(QUOTED_BLINK_MILLIS).start()
        }
    }

    private fun setupCommentUi() = binding.messageHolder.apply {
        val textColor = getProperTextColor()
        commentHolder.background = commentHolder.background?.mutate()
        commentHolder.background?.applyColorFilter(getProperPrimaryColor().darkenColor())
        commentText.setTextColor(textColor)
        discardComment.apply {
            applyColorFilter(textColor)
            setOnClickListener { showComment(null) }
        }
    }

    private fun starsChanged() {
        badgeVersion++
        (binding.threadMessagesList.adapter as? ThreadAdapter)?.refreshBadges()
    }

    /** Your Scooter stickers first (the same ones as in Scooter Keyboard), then your quick emoji from Settings. */
    private fun pickReaction(message: Message) {
        // a chat that can't take a reply (a sender with letters, or "Unknown sender"): a reaction is a reply too
        if (isSpecialNumber()) {
            toast(R.string.invalid_short_code)
            return
        }
        val emoji = Reactions.quickSet(config.quickReactions)
        // stickers first (the same ones as in Scooter Keyboard), then the quick emoji from Settings
        PillSheet.show(this) { box, ui, close ->
            ui.note(box, getString(R.string.react))
            var picked = false // a fast double tap picks only once, so nothing is sent twice
            val pick = { send: () -> Unit ->
                if (!picked) {
                    picked = true
                    close()
                    send()
                }
            }
            // a sticker goes out as the sticker picture itself, so the other phone sees the real thing
            box.addView(Stickers.grid(this) { sticker -> pick { sendStickerReaction(message, sticker) } })
            ui.choices(box, emoji, -1) { index -> pick { sendReaction(message, emoji[index]) } }
        }
    }

    /** A reaction goes out as a short text every phone can read, and shows here as an emoji under the bubble. */
    private fun sendReaction(message: Message, emoji: String) {
        // a picture or video has no words to quote: the text names the kind, and this phone notes which one it was
        val media = Reactions.mediaOf(message)
        val text = Reactions.textFor(emoji, message.body, media)
        if (!readyToReact()) return
        if (media != null) reactionTargets.remember(threadId, text, message.getStableId())
        startSendCountdown(reactionWaiting(text = text, preview = emoji, files = emptyList()))
    }

    /** A sticker reaction is the sticker picture itself; here it shows under [message] instead of as its own bubble. */
    private fun sendStickerReaction(message: Message, sticker: Stickers.Sticker) {
        if (!readyToReact()) return
        val file = try {
            Stickers.fileForSending(this, sticker)
        } catch (e: Exception) {
            showErrorToast(e)
            return
        }
        reactionTargets.rememberSticker(threadId, sticker, message.getStableId())
        val picture = KeptFiles.Kept(uri = getMyFileUri(file).toString(), mimetype = "image/png", filename = file.name)
        startSendCountdown(reactionWaiting(text = "", preview = sticker.name, files = listOf(picture)))
    }

    private fun readyToReact(): Boolean {
        if (isSpecialNumber()) return false
        if (waitingId != null) {
            toast(R.string.wait_for_sending)
            return false
        }
        return hasSomeoneToSendTo(participants.getAddresses())
    }

    private fun reactionWaiting(text: String, preview: String, files: List<KeptFiles.Kept>): ChatSends.Waiting {
        val subscriptionId = availableSIMCards.getOrNull(currentSIMCardIndex)?.subscriptionId
            ?: SmsManager.getDefaultSmsSubscriptionId()
        return ChatSends.Waiting(
            id = 0,
            kind = ChatSends.KIND_REACTION,
            threadId = threadId,
            addresses = participants.getAddresses(),
            text = text,
            typed = "",
            subId = subscriptionId,
            resend = null,
            preview = preview,
            files = files,
            at = 0L,
        )
    }

    private fun pickReminderTime(message: Message) {
        val now = System.currentTimeMillis()
        val times = listOf(
            R.string.remind_in_30_minutes to now + 30 * MILLIS_IN_MINUTE,
            R.string.remind_in_1_hour to now + 60 * MILLIS_IN_MINUTE,
            R.string.remind_in_3_hours to now + 180 * MILLIS_IN_MINUTE,
            R.string.remind_tomorrow_morning to tomorrowMorning(),
        )
        fun remindAt(at: Long) {
            val who = conversation?.title ?: participants.firstOrNull()?.name.orEmpty()
            val body = message.body.ifEmpty { message.attachment?.text.orEmpty() }
            Reminders(applicationContext).add(threadId, who, body, at)
            toast(R.string.reminder_set)
        }
        pillSheet(getString(R.string.remind_me_later), times.map { getString(it.first) } + getString(R.string.remind_pick_time)) {
            if (it == times.size) PickTime.ask(this, picked = { at -> remindAt(at) }) else remindAt(times[it].second)
        }
    }

    private fun sendMessage() {
        var text = withComment(binding.messageHolder.threadTypeMessage.value, hasFiles = getAttachmentSelections().isNotEmpty())
        if (text.isEmpty() && getAttachmentSelections().isEmpty()) {
            showErrorToast(getString(org.fossify.commons.R.string.unknown_error_occurred))
            return
        }
        // who it's to isn't known yet: nothing is sent or scheduled, and the text stays in the box
        if (!hasSomeoneToSendTo(participants.getAddresses())) return
        scrollToBottom()

        text = removeDiacriticsIfNeeded(text)

        val subscriptionId = availableSIMCards.getOrNull(currentSIMCardIndex)?.subscriptionId
            ?: SmsManager.getDefaultSmsSubscriptionId()

        if (isScheduledMessage) {
            sendScheduledMessage(text, subscriptionId)
        } else if (!confirmGroupMessageSendIfNeeded()) {
            sendNormalMessage(text, subscriptionId, getAttachmentSelections().toList(), messageToResend, clearBox = true)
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
                sendWithUndo()
            },
            onDismiss = { isGroupMessageConfirmationVisible = false }
        )
        return true
    }

    private fun sendScheduledMessage(text: String, subscriptionId: Int) {
        // already being scheduled (a quick second tap, or one press of Enter arriving twice): it is scheduled once
        if (schedulingNow) return
        if (scheduledDateTime.millis < System.currentTimeMillis() + 1000L) {
            toast(R.string.must_pick_time_in_the_future)
            launchScheduleSendDialog(scheduledDateTime)
            return
        }

        if (confirmGroupMessageSendIfNeeded()) {
            return
        }

        // exactly what is in the box now is what gets scheduled (read here, on the screen's thread)
        val files = getAttachmentSelections().map { KeptFiles.Kept(it.uri.toString(), it.mimetype, it.filename) }
        val isMms = isMmsMessage(text)
        val editing = scheduledMessage
        val app = applicationContext
        schedulingNow = true
        refreshedSinceSent = false
        try {
            ensureBackgroundThread {
                // when the text being changed was taken hold of (0: not held)
                var heldSince = 0L
                try {
                    // Its photos, videos and files are copied into the app's own storage first (as for a text
                    // waiting its Undo time), and the copies are what it keeps: a photo picked from the gallery
                    // can't be read any more once this chat is closed, and the phone may clear a made-smaller photo
                    // from the cache before the text's time comes. (Until December 2026 it kept only the picked
                    // file's link: it then couldn't go at its time or with Send now, and changing it lost the photo.)
                    val kept = KeptFiles.keep(app, files)
                    if (kept.any { !KeptFiles.isKept(app, it.uri) }) {
                        // one couldn't be copied: nothing is scheduled, and the text stays in the box
                        runOnUiThread {
                            schedulingNow = false
                            toast(R.string.scheduled_file_not_kept, Toast.LENGTH_LONG)
                        }
                        return@ensureBackgroundThread
                    }
                    val messageId = editing?.id ?: generateRandomId()
                    // A scheduled text being changed is held (claimed) while the change is saved, the same way its
                    // own alarm and Send now hold it while they send it, so only one of them goes ahead. Held by one
                    // of them, or gone (it went while it was being changed), it isn't saved again: it never goes twice.
                    // An alarm that goes off meanwhile finds it held and leaves it; it is set again below.
                    if (editing != null) {
                        if (!ScheduledSends.claim(app, editing.id, takeLeftover = true)) {
                            tellWentWhileChanging()
                            return@ensureBackgroundThread
                        }
                        heldSince = System.currentTimeMillis()
                    }
                    var saved: Message? = null
                    try {
                        val stillThere = editing == null || messagesDB.getMessageWithId(editing.id)?.isScheduled == true
                        if (stillThere) {
                            val message = buildScheduledMessage(text, subscriptionId, messageId, kept, isMms)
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
                            // saved before its alarm is set: an alarm that goes off at once (its time passed while the
                            // photos were being copied) finds it, instead of finding nothing and being used up
                            insertOrUpdateMessage(message)
                            saved = message
                        }
                    } finally {
                        // let go (this also lets go of a claim left by the app stopping while sending it: the user
                        // scheduled it again)
                        if (editing != null) ScheduledSends.release(app, editing.id)
                    }
                    val message = saved
                    if (message == null) {
                        tellWentWhileChanging()
                        return@ensureBackgroundThread
                    }
                    // set to go at its time once it is saved and no longer held (a held text's alarm isn't set).
                    // It is saved now: if this fails, its alarm is set when the app next starts, and it isn't kept in
                    // the box (scheduling it again would make a second one)
                    try {
                        scheduleMessage(message)
                    } catch (_: Exception) {
                    }

                    runOnUiThread {
                        schedulingNow = false
                        clearCurrentMessage()
                        hideScheduleSendUi()
                        scheduledMessage = null
                    }
                } catch (e: Exception) {
                    // the text being changed stays as it was. Its alarm, if it went off while the text was held (and so
                    // left it alone), is set again; one whose time had passed before is left as it was, so a text
                    // that couldn't be sent then isn't sent now by itself
                    if (editing != null && heldSince > 0L) {
                        try {
                            messagesDB.getMessageWithId(editing.id)
                                ?.takeIf { it.isScheduled && it.millis() >= heldSince }
                                ?.let { scheduleMessage(it) }
                        } catch (_: Exception) {
                        }
                    }
                    runOnUiThread {
                        schedulingNow = false
                        showErrorToast(e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred))
                    }
                }
            }
        } catch (e: Exception) {
            schedulingNow = false
            showErrorToast(
                e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred)
            )
        }
    }

    /**
     * The scheduled text being changed went meanwhile, or is being sent right now: the change isn't scheduled, so it
     * can't go a second time. The changed words and photos stay in the box, to send or not. Sending stays off for a
     * moment after the note, so a quick second tap on Send (meant for the scheduling) doesn't send them straight away.
     */
    private fun tellWentWhileChanging() {
        runOnUiThread {
            sendPausedUntil = android.os.SystemClock.uptimeMillis() + SEND_PAUSE_AFTER_NOTE_MILLIS
            schedulingNow = false
            hideScheduleSendUi()
            scheduledMessage = null
            toast(R.string.scheduled_sent_while_changing, Toast.LENGTH_LONG)
        }
    }

    private fun sendNormalMessage(
        text: String,
        subscriptionId: Int,
        selections: List<AttachmentSelection>,
        resend: Long?,
        clearBox: Boolean,
    ) {
        val addresses = participants.getAddresses()
        val attachments = buildMessageAttachments(selections = selections)
        val files = selections.map { KeptFiles.Kept(it.uri.toString(), it.mimetype, it.filename) }
        val thread = threadId

        refreshedSinceSent = false
        // the sending itself (phone's message store, the radio, a picture message's packing) happens
        // off the screen's thread, so the chat never freezes after tapping send
        val app = applicationContext
        // one at a time, in the order they were sent
        SEND_QUEUE.execute {
            val outcome = try {
                app.sendMessageForOutcome(text, addresses, subscriptionId, attachments, resend)
            } catch (e: Throwable) {
                app.showErrorToast(e.localizedMessage ?: app.getString(org.fossify.commons.R.string.unknown_error_occurred))
                SendOutcome.FAILED
            }
            if (outcome != SendOutcome.HANDED_OFF) {
                // it couldn't go (the box was already cleared): kept as the chat's draft, and back in the box
                // if the chat is still showing; otherwise a notification says so
                keepNotSent(app, thread, addresses, text, subscriptionId, resend, files)
                return@execute
            }
            try {
                val existingMessages = messages.toSortedMessages()
                // the text just sent: never a scheduled text (a later one would be read instead) or one in the bin
                val messages = withoutRecycled(getMessages(threadId, includeScheduledMessages = false, limit = maxOf(1, attachments.size)))
                    .filterNotInByKey(existingMessages) { it.getStableId() }
                for (message in messages) {
                    insertOrUpdateMessage(message)
                }
            } catch (e: Exception) {
                app.showErrorToast(e)
            } catch (e: Error) {
                app.showErrorToast(e.localizedMessage ?: app.getString(org.fossify.commons.R.string.unknown_error_occurred))
            }
        }
        if (clearBox) clearCurrentMessage()
        closePopupAfterSending()
    }

    /** A text sent without an Undo time couldn't go: on the sending thread. Nothing of it is lost. */
    private fun keepNotSent(
        app: android.content.Context,
        thread: Long,
        addresses: List<String>,
        text: String,
        subscriptionId: Int,
        resend: Long?,
        files: List<KeptFiles.Kept>,
    ) {
        try {
            val notSent = ChatSends.Waiting(
                id = 0,
                kind = ChatSends.KIND_TEXT,
                threadId = thread,
                addresses = addresses,
                text = text,
                typed = text,
                subId = subscriptionId,
                resend = resend,
                preview = "",
                files = files,
                at = System.currentTimeMillis(),
            )
            ChatSends.keepAsDraft(app, notSent)
            val onScreen = isActivityVisible && !isDestroyed
            if (!onScreen) ChatSends.tellNotSent(app, notSent)
            runOnUiThread {
                if (isDestroyed || threadId != thread) return@runOnUiThread
                val box = binding.messageHolder.threadTypeMessage.value
                val words = Comments.parse(text)?.words ?: text
                val wordsInBox = words.isEmpty() || box == words || box.startsWith("$words ")
                putBackInBox(if (wordsInBox) "" else text, files, resend)
                if (!isActivityVisible) saveDraftMessage()
            }
        } catch (_: Throwable) {
        }
    }

    private fun clearCurrentMessage() {
        val box = binding.messageHolder.threadTypeMessage
        val hadText = !box.text.isNullOrEmpty()
        box.setText("")
        showComment(null)
        // Tell the keyboard this box starts over (the text was sent). That is Android's usual way to
        // say so: keyboards end voice typing, half-typed words and suggestions for the old text,
        // instead of carrying on into the empty box.
        if (hadText && box.hasFocus()) {
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.restartInput(box)
        }
        getAttachmentsAdapter()?.clear()
        checkSendMessageAvailability()
        // the photos that were in the box are on their way (or were taken out): they don't come back with the draft
        clearDraftFiles()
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
            markShownTextsRead()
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
        if (switchingChat) return
        val before = ArrayList(participants)
        participants =
            participants.filter { it.rawId != id }.toMutableList() as ArrayList<SimpleContact>
        showSelectedContacts()
        showSuggestedPeople()
        updateMessageType()
        goToPeopleChat(before)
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
            // the chat's scheduled texts, an overdue one too: it stays in the chat until it is sent or deleted
            // (until December 2026 the next refresh hid it, though its notification says to open the chat for it)
            addAll(scheduledTexts())
            // texts in the recycle bin stay out of the chat, whether the bin is on or off
            val inBin = this@ThreadActivity.recycleBinCheck()
            removeAll { inBin(it) }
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
        // a scheduled text is being saved: it can't be changed, sent or deleted halfway (the save would put it back)
        if (schedulingNow) {
            toast(R.string.scheduled_saving)
            return
        }
        val types = listOf(TYPE_EDIT, TYPE_SEND, TYPE_DELETE)
        val labels = listOf(getString(R.string.update_message), getString(R.string.send_now), getString(org.fossify.commons.R.string.delete))
        val title = if (LateScheduledText.isTooLate(message)) R.string.scheduled_not_sent else R.string.scheduled_message
        pillSheet(getString(title), labels) { index ->
            when (types[index]) {
                // deleting a scheduled text asks first, like deleting anything else
                TYPE_DELETE -> PillSheet.show(this) { box, ui, close ->
                    ui.note(box, getString(R.string.delete_scheduled_confirm))
                    PillSheet.twoButtons(
                        box, ui,
                        main = getString(org.fossify.commons.R.string.delete),
                        other = getString(org.fossify.commons.R.string.cancel),
                        onMain = {
                            close()
                            if (schedulingNow) {
                                toast(R.string.scheduled_saving)
                            } else {
                                // deleted while it was being changed: what's in the box is scheduled as a new text, if wanted
                                if (scheduledMessage?.id == message.id) scheduledMessage = null
                                cancelScheduledMessageAndRefresh(message.id)
                            }
                        },
                        onOther = close,
                    )
                }
                TYPE_EDIT -> editScheduledMessage(message)
                TYPE_SEND -> sendScheduledMessageNow(message)
            }
        }
    }

    /** "Send now" on a scheduled text: sends just that text and its own attachments, never the message box. */
    private fun sendScheduledMessageNow(message: Message) {
        // already sent (by a double tap or by its own alarm while the sheet was open): don't send it again
        if (messages.none { it.id == message.id && it.isScheduled }) return
        // its own alarm may be sending it this very moment: only one of them sends it. (One left over from the
        // app stopping while sending it can still be sent from here: the user chose to.)
        if (!ScheduledSends.claim(applicationContext, message.id, takeLeftover = true)) {
            toast(R.string.scheduled_already_sending)
            return
        }
        messages = messages.toSortedMessages().filterNot { message.id == it.id }
        val attachments = message.attachment?.attachments ?: emptyList()
        refreshedSinceSent = false
        val outcome = try {
            sendMessageForOutcome(message.body, message.participants.getAddresses(), message.subscriptionId, attachments)
        } catch (e: Throwable) {
            showErrorToast(e.localizedMessage ?: getString(org.fossify.commons.R.string.unknown_error_occurred))
            SendOutcome.FAILED
        }
        if (outcome == SendOutcome.HANDED_OFF) {
            ensureBackgroundThread {
                try {
                    val existingMessages = messages.toSortedMessages()
                    // the text just sent: never a scheduled text (a later one would be read instead) or one in the bin
                    withoutRecycled(getMessages(threadId, includeScheduledMessages = false, limit = maxOf(1, attachments.size)))
                        .filterNotInByKey(existingMessages) { it.getStableId() }
                        .forEach { insertOrUpdateMessage(it) }
                } catch (_: Exception) {
                }
            }
            // only once it has really been handed over for sending is the scheduled copy removed (and then let go)
            cancelScheduledMessageAndRefresh(message.id)
        } else {
            // it couldn't go: it stays in the chat as a scheduled text, where it can be sent again
            ScheduledSends.release(applicationContext, message.id)
            refreshMessages()
        }
    }

    /** A scheduled text's photos and files go in the box to be changed: its own kept copies, with their names. */
    private fun extractAttachments(message: Message) {
        val files = message.attachment?.attachments.orEmpty().map { KeptFiles.Kept(it.uriString, it.mimetype, it.filename) }
        if (files.isNotEmpty()) putFilesInBox(files)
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
        val app = applicationContext
        // what is in the box now (it may be this very text, being changed): its photos stay
        val shown = getAttachmentSelections().map { it.uri.toString() }
        ensureBackgroundThread {
            val files: List<String> = try {
                messagesDB.getMessageWithId(messageId)?.takeIf { it.isScheduled }?.attachment?.attachments.orEmpty().map { it.uriString }
            } catch (_: Exception) {
                emptyList()
            }
            deleteScheduledMessage(messageId)
            cancelScheduleSendPendingIntent(messageId)
            // gone: nothing can send it any more, so its claim (if any) is let go
            ScheduledSends.release(app, messageId)
            // and the copies of its photos and files go too, unless something still uses them
            if (files.isNotEmpty()) DraftFiles.later { KeptFiles.letGo(app, files, shown) }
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
                // being saved: it can't be taken back halfway (the save would put it back). It shows in the chat in a
                // moment, to delete from there
                if (schedulingNow) {
                    toast(R.string.scheduled_saving)
                    return@setOnClickListener
                }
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

    /** [files]: the copies kept for it in the app's own storage (see [sendScheduledMessage]). */
    private fun buildScheduledMessage(
        text: String,
        subscriptionId: Int,
        messageId: Long,
        files: List<KeptFiles.Kept>,
        isMms: Boolean,
    ): Message {
        val threadId = if (messages.isEmpty()) messageId else threadId
        val attachments = ArrayList(files.map { Attachment(null, messageId, it.uri, it.mimetype, 0, 0, it.filename) })
        return Message(
            id = messageId,
            body = text,
            type = MESSAGE_TYPE_QUEUED,
            status = STATUS_NONE,
            // its own copy of the chat's people: nothing done on this screen afterwards changes who it goes to
            participants = participants.deepCopyContacts(),
            date = (scheduledDateTime.millis / 1000).toInt(),
            read = false,
            threadId = threadId,
            isMMS = isMms,
            attachment = MessageAttachment(messageId, text, attachments),
            senderPhoneNumber = "",
            senderName = "",
            senderPhotoUri = "",
            subscriptionId = subscriptionId,
            isScheduled = true
        )
    }

    private fun buildMessageAttachments(messageId: Long = -1L, selections: List<AttachmentSelection> = getAttachmentSelections()) = selections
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
        /** A group chat's names at the top: up to two lines at this size. */
        private const val GROUP_TITLE_SP = 18f
        /** At most this many one-tap people under the "add people" box. */
        private const val MOST_SUGGESTED_PEOPLE = 10
        /** After "sent while you were changing it", Send does nothing for this long (a quick second tap is ignored). */
        private const val SEND_PAUSE_AFTER_NOTE_MILLIS = 1_000L
        private val SEND_QUEUE = java.util.concurrent.Executors.newSingleThreadExecutor()
        // marking drawn texts read, and marking a chat unread: one at a time, in the order asked
        private val MARK_READ_QUEUE = java.util.concurrent.Executors.newSingleThreadExecutor()

        /** A chat's words size is saved one at a time, in the order asked (see saveTextScale). */
        private val LOOK_WRITES = java.util.concurrent.Executors.newSingleThreadExecutor()
        /** The More… sheet's groups, in order. Items that don't apply to a chat are left out. */
        private val MORE_GROUPS = listOf(
            R.string.chat_more_person to listOf(
                R.id.give_nickname, R.id.chat_sound, R.id.add_number_to_contact, R.id.copy_number,
                R.id.manage_people, R.id.rename_conversation, R.id.mark_as_unread,
            ),
            R.string.chat_more_reminders to listOf(R.id.remind_no_reply, R.id.cancel_remind_no_reply),
            R.string.chat_more_save to listOf(R.id.save_pdf),
            R.string.chat_more_privacy to listOf(
                R.id.lock_chat, R.id.unlock_chat, R.id.hide_chat, R.id.unhide_chat, R.id.move_to_spam, R.id.not_spam, R.id.block_number,
            ),
        )

        private const val POPUP_CLOSE_DELAY_MILLIS = 900L
        private const val EDIT_PHOTO_REQUEST = 8401
        private const val POPUP_KEYBOARD_DELAY_MILLIS = 250L
        private const val POPUP_RADIUS_DP = 28
        private const val POPUP_SIDE = 0.03f
        private const val POPUP_TOP = 0.06f
        private const val POPUP_GAP_DP = 12
        private const val POPUP_DIM = 0.45f
        private const val POPUP_FLING_DP = 600
        private const val POPUP_DRAG_FADE = 0.6f
        private const val POPUP_DRAG_AWAY = 0.3f
        private const val POPUP_SLIDE_MILLIS = 200L
        private const val VOICE_CANCEL_DISTANCE = 1.5f
        private const val VOICE_TICK_MILLIS = 500L
        private const val SECONDS_IN_MINUTE = 60
        private const val MAX_ALPHA = 255
        private const val MILLIS_IN_SECOND = 1000
        private const val MILLIS_IN_MINUTE = 60_000L
        private const val REMINDER_MORNING_HOUR = 8
        private const val STAR = "★"
        private const val PERCENT = 100
        /** How close to the normal size a pinch has to come to stop there. */
        private const val PINCH_SNAP = 4
        private const val NORMAL_SIZE_PILL_MILLIS = 6_000L
        private const val PILL_ELEVATION_DP = 8
        private const val PILL_TOP_MARGIN_DP = 12
        private const val TIME_REVEAL_DP = 80
        private const val TIME_GAP_DP = 8
        private const val TIME_HIDE_MILLIS = 180L
        private const val DAY_MILLIS = 24 * 60 * 60 * 1000L
        private const val TYPE_EDIT = 14
        private const val TYPE_SEND = 15
        private const val TYPE_DELETE = 16
        private const val MIN_DATE_TIME_DIFF_SECS = 300
        private const val SCROLL_TO_BOTTOM_FAB_LIMIT = 20
        private const val PREFETCH_THRESHOLD = 45

        /** A sticker reaction is drawn a bit bigger than the text, like a large emoji. */
        private const val STICKER_BADGE_SCALE = 1.6f

        /** Going to a quoted text: it lands a third of the way down the screen, and blinks once. */
        private const val QUOTED_OFFSET_PARTS = 3
        private const val QUOTED_BLINK_ALPHA = 0.25f
        private const val QUOTED_BLINK_MILLIS = 900L

        /** Kinds of picture the message box takes from keyboards and pasting. */
        private val KEYBOARD_PICTURE_TYPES = arrayOf("image/*")
    }
}
