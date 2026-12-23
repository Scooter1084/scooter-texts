package com.scooter1084.texts.adapters

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.TextView
import org.fossify.commons.extensions.getProperTextColor
import com.scooter1084.texts.helpers.Transcripts
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.viewbinding.ViewBinding
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.load.resource.bitmap.FitCenter
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import org.fossify.commons.adapters.MyRecyclerViewListAdapter
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.isRTLLayout
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.shareTextIntent
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.usableScreenSize
import org.fossify.commons.helpers.FontHelper
import com.scooter1084.texts.helpers.MessagingCache
import com.scooter1084.texts.helpers.GroupNames
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyRecyclerView
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.NewConversationActivity
import com.scooter1084.texts.activities.SimpleActivity
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.activities.VCardViewerActivity
import com.scooter1084.texts.databinding.ItemAttachmentDocumentBinding
import com.scooter1084.texts.databinding.ItemAttachmentImageBinding
import com.scooter1084.texts.databinding.ItemAttachmentAudioBinding
import com.scooter1084.texts.databinding.ItemAttachmentVcardBinding
import com.scooter1084.texts.databinding.ItemMessageBinding
import com.scooter1084.texts.databinding.ItemThreadDateTimeBinding
import com.scooter1084.texts.databinding.ItemThreadErrorBinding
import com.scooter1084.texts.databinding.ItemThreadSendingBinding
import com.scooter1084.texts.databinding.ItemThreadWaitingBinding
import com.scooter1084.texts.databinding.ItemThreadNewLineBinding
import com.scooter1084.texts.helpers.TextActions
import com.scooter1084.texts.helpers.CommentQuoteSpan
import com.scooter1084.texts.helpers.TextFinds
import com.scooter1084.texts.helpers.THREAD_NEW_LINE
import com.scooter1084.texts.models.ThreadItem.ThreadNewLine
import com.scooter1084.texts.databinding.ItemThreadSuccessBinding
import com.scooter1084.texts.dialogs.DeleteConfirmationDialog
import com.scooter1084.texts.dialogs.MessageDetailsDialog
import com.scooter1084.texts.dialogs.SelectTextDialog
import com.scooter1084.texts.extensions.chatLooks
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.stars
import com.scooter1084.texts.extensions.getContactFromAddress
import com.scooter1084.texts.extensions.isImageMimeType
import com.scooter1084.texts.extensions.isPlayableAudioMimeType
import com.scooter1084.texts.extensions.isVCardMimeType
import com.scooter1084.texts.extensions.isVideoMimeType
import com.scooter1084.texts.extensions.launchViewIntent
import com.scooter1084.texts.extensions.startContactDetailsIntent
import com.scooter1084.texts.extensions.knownActiveSims
import com.scooter1084.texts.extensions.readActiveSims
import com.scooter1084.texts.helpers.EXTRA_VCARD_URI
import com.scooter1084.texts.helpers.ResolvedChatLook
import com.scooter1084.texts.helpers.VerificationCodes
import com.scooter1084.texts.helpers.LinkCheck
import com.scooter1084.texts.helpers.ScamCheck
import com.scooter1084.texts.helpers.ScamNotes
import com.scooter1084.texts.helpers.PillSheet
import com.scooter1084.texts.helpers.Stars
import com.scooter1084.texts.helpers.THREAD_DATE_TIME
import com.scooter1084.texts.helpers.THREAD_RECEIVED_MESSAGE
import com.scooter1084.texts.helpers.THREAD_SENT_MESSAGE
import com.scooter1084.texts.helpers.THREAD_SENT_MESSAGE_ERROR
import com.scooter1084.texts.helpers.THREAD_SENT_MESSAGE_SENDING
import com.scooter1084.texts.helpers.THREAD_SENT_MESSAGE_SENT
import com.scooter1084.texts.helpers.THREAD_WAITING_TO_SEND
import com.scooter1084.texts.helpers.generateStableId
import com.scooter1084.texts.helpers.setupAudio
import com.scooter1084.texts.helpers.setupDocumentPreview
import com.scooter1084.texts.helpers.setupVCardPreview
import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.models.ThreadItem
import com.scooter1084.texts.models.ThreadItem.ThreadDateTime
import com.scooter1084.texts.models.ThreadItem.ThreadError
import com.scooter1084.texts.models.ThreadItem.ThreadSending
import com.scooter1084.texts.models.ThreadItem.ThreadSent
import com.scooter1084.texts.models.ThreadItem.ThreadWaiting
import org.joda.time.DateTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ThreadAdapter(
    activity: SimpleActivity,
    recyclerView: MyRecyclerView,
    itemClick: (Any) -> Unit,
    val isRecycleBin: Boolean,
    val deleteMessages: (messages: List<Message>, toRecycleBin: Boolean, fromRecycleBin: Boolean) -> Unit
) : MyRecyclerViewListAdapter<ThreadItem>(activity, recyclerView, ThreadItemDiffCallback(), itemClick) {
    // How this chat is drawn (bubble colours and shape, text size, font). Set by the chat screen.
    private var look: ResolvedChatLook = activity.chatLooks.resolve(0L)
    private var showChatPhotoOnBubbles = false

    /** Star, React, Copy code and Remind me later are handled by the chat screen. */
    var onMessageTool: ((menuId: Int, messages: List<Message>) -> Unit)? = null

    /** Turns a voice note into words; the second part shows the result under the note. */
    var onShowWords: ((audio: Uri, show: (String) -> Unit) -> Unit)? = null

    /** The small line under a bubble: its reactions and a star. */
    var badgeFor: (Message) -> CharSequence = { "" }

    /** A comment's quote was tapped: the chat screen goes to the text it quotes. */
    var onQuoteTap: ((Message) -> Unit)? = null

    /** Undo under a text that is still waiting to go out. */
    var onUndoSend: (() -> Unit)? = null

    var badgeVersion: () -> Int = { 0 }
    private var shownBadgeVersion = 0
    private var fontSize = look.textSizePx

    // the SIMs the chat screen already read (off the screen's thread); asked of the phone here only if it hasn't yet
    private var hasMultipleSIMCards = (knownActiveSims() ?: activity.readActiveSims()).size > 1
    private val maxChatBubbleWidth = (activity.usableScreenSize.x * 0.8f).toInt()

    companion object {
        private const val WORDS_TEXT_SP = 15f
        private const val MAX_MEDIA_HEIGHT_RATIO = 3
        private const val SIM_BITS = 21
        private const val SIM_MASK = (1L shl SIM_BITS) - 1
    }

    init {
        setupDragListener(true)
        setHasStableIds(true)
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    /**
     * While the chat is pinched: the words in the bubbles on screen change size at once, without the whole chat being
     * drawn again (that made the zoom jumpy). Bubbles drawn after this use the size too. [updateLook] afterwards
     * brings the rest (dates, notes) to it.
     */
    fun previewTextSize(sizePx: Float) {
        if (sizePx == fontSize) return
        fontSize = sizePx
        for (i in 0 until recyclerView.childCount) {
            val holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(i)) as? ThreadViewHolder ?: continue
            when (val binding = holder.binding) {
                is ItemMessageBinding -> binding.threadMessageBody.apply {
                    val emoji = TextFinds.emojiOnlyCount(text?.toString().orEmpty())
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, if (emoji in 1..JUMBO_EMOJI_MOST) jumboSize() else sizePx)
                }

                is ItemThreadDateTimeBinding -> binding.threadDateTime.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
                is ItemThreadWaitingBinding -> binding.threadWaitingBody.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
                is ItemThreadSendingBinding -> binding.threadSending.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
                else -> {}
            }
        }
    }

    /** [useChatPhoto] is for one-to-one chats: the chat's own picture replaces the sender's contact photo. */
    @SuppressLint("NotifyDataSetChanged")
    fun updateLook(newLook: ResolvedChatLook, useChatPhoto: Boolean) {
        // coming back to the chat with the same look: nothing to redraw
        if (newLook == look && useChatPhoto == showChatPhotoOnBubbles && newLook.textSizePx == fontSize) return
        look = newLook
        showChatPhotoOnBubbles = useChatPhoto
        fontSize = newLook.textSizePx
        notifyDataSetChanged()
    }

    /** The SIM number beside each date shows only with more than one SIM; redrawn when that changed. */
    @SuppressLint("NotifyDataSetChanged")
    fun updateSimCount(simCount: Int) {
        val multiple = simCount > 1
        if (multiple == hasMultipleSIMCards) return
        hasMultipleSIMCards = multiple
        notifyDataSetChanged()
    }

    /** Redraws the bubbles when a reaction or star was added or removed. */
    @SuppressLint("NotifyDataSetChanged")
    fun refreshBadges(onlyIfChanged: Boolean = false) {
        val version = badgeVersion()
        if (onlyIfChanged && version == shownBadgeVersion) return
        shownBadgeVersion = version
        notifyDataSetChanged()
    }

    override fun getActionMenuId() = R.menu.cab_thread

    override fun prepareActionMode(menu: Menu) {
        val isOneItemSelected = isOneItemSelected()
        val selectedMessages = getSelectedItems().filterIsInstance<Message>()
        val hasText = selectedMessages.any { it.body.isNotEmpty() }
        val showSaveAs = getSelectedItems().all {
            it is Message && (it.attachment?.attachments?.size ?: 0) > 0
        } && getSelectedAttachments().isNotEmpty()

        menu.apply {
            findItem(R.id.cab_copy_to_clipboard).isVisible = hasText
            findItem(R.id.cab_save_as).isVisible = showSaveAs
            findItem(R.id.cab_share).isVisible = isOneItemSelected && hasText
            findItem(R.id.cab_forward_message).isVisible = isOneItemSelected
            findItem(R.id.cab_select_text).isVisible = isOneItemSelected && hasText
            findItem(R.id.cab_properties).isVisible = isOneItemSelected
            findItem(R.id.cab_restore).isVisible = isRecycleBin

            val stars = activity.stars
            val one = selectedMessages.singleOrNull()
            val canUseTools = !isRecycleBin && selectedMessages.none { it.isScheduled }
            // pictures and videos can be reacted to as well as words
            findItem(R.id.cab_react).isVisible = canUseTools && one != null &&
                (one.body.isNotBlank() || one.attachment?.attachments?.isNotEmpty() == true)
            findItem(R.id.cab_comment).isVisible = findItem(R.id.cab_react).isVisible
            findItem(R.id.cab_star).isVisible = canUseTools && selectedMessages.any { !stars.isStarred(it) }
            findItem(R.id.cab_unstar).isVisible = canUseTools && selectedMessages.isNotEmpty() &&
                selectedMessages.all { stars.isStarred(it) }
            findItem(R.id.cab_copy_code).isVisible = one != null && VerificationCodes.find(one.body) != null
            findItem(R.id.cab_remind).isVisible = canUseTools && one != null
        }
    }

    override fun actionItemPressed(id: Int) {
        if (selectedKeys.isEmpty()) {
            return
        }

        when (id) {
            R.id.cab_copy_to_clipboard -> copyToClipboard()
            R.id.cab_save_as -> saveAs()
            R.id.cab_share -> shareText()
            R.id.cab_forward_message -> forwardMessage()
            R.id.cab_select_text -> selectText()
            R.id.cab_delete -> askConfirmDelete()
            R.id.cab_restore -> askConfirmRestore()
            R.id.cab_select_all -> selectAll()
            R.id.cab_properties -> showMessageDetails()
            R.id.cab_react, R.id.cab_comment, R.id.cab_star, R.id.cab_unstar, R.id.cab_copy_code, R.id.cab_remind -> {
                val selected = getSelectedItems().filterIsInstance<Message>()
                finishActMode()
                onMessageTool?.invoke(id, selected)
            }
        }
    }

    override fun getSelectableItemCount() = currentList.filterIsInstance<Message>().size

    override fun getIsItemSelectable(position: Int) = !isThreadDateTime(position) && currentList.getOrNull(position) !is ThreadNewLine

    override fun getItemSelectionKey(position: Int): Int? {
        return (currentList.getOrNull(position) as? Message)?.getSelectionKey()
    }

    override fun getItemKeyPosition(key: Int): Int {
        return currentList.indexOfFirst { (it as? Message)?.getSelectionKey() == key }
    }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = when (viewType) {
            THREAD_DATE_TIME -> ItemThreadDateTimeBinding.inflate(layoutInflater, parent, false)
            THREAD_NEW_LINE -> ItemThreadNewLineBinding.inflate(layoutInflater, parent, false)
            THREAD_SENT_MESSAGE_ERROR -> ItemThreadErrorBinding.inflate(layoutInflater, parent, false)
            THREAD_SENT_MESSAGE_SENT -> ItemThreadSuccessBinding.inflate(layoutInflater, parent, false)
            THREAD_SENT_MESSAGE_SENDING -> ItemThreadSendingBinding.inflate(layoutInflater, parent, false)
            THREAD_WAITING_TO_SEND -> ItemThreadWaitingBinding.inflate(layoutInflater, parent, false)
            else -> ItemMessageBinding.inflate(layoutInflater, parent, false)
        }

        return ThreadViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val isClickable = item is ThreadError || item is Message
        val isLongClickable = item is Message
        holder.bindView(item, isClickable, isLongClickable) { itemView, _ ->
            when (item) {
                is ThreadDateTime -> setupDateTime(itemView, item)
                is ThreadNewLine -> setupNewLine(itemView, item)
                is ThreadError -> setupThreadError(itemView)
                is ThreadSent -> setupThreadSuccess(itemView, item.delivered)
                is ThreadSending -> setupThreadSending(itemView)
                is ThreadWaiting -> setupThreadWaiting(itemView, item)
                is Message -> setupView(holder, itemView, item)
            }
        }
        bindViewHolder(holder)
    }

    override fun getItemId(position: Int): Long {
        return when (val item = getItem(position)) {
            is Message -> item.getStableId()
            is ThreadDateTime -> {
                val sim = (item.simID.hashCode().toLong() and SIM_MASK)
                val key = (item.date.toLong() shl SIM_BITS) or sim
                generateStableId(THREAD_DATE_TIME, key)
            }
            is ThreadNewLine -> generateStableId(THREAD_NEW_LINE, 0L)
            is ThreadError -> generateStableId(THREAD_SENT_MESSAGE_ERROR, item.messageId)
            is ThreadSending -> generateStableId(THREAD_SENT_MESSAGE_SENDING, item.messageId)
            is ThreadWaiting -> generateStableId(THREAD_WAITING_TO_SEND, 0L)
            is ThreadSent -> generateStableId(THREAD_SENT_MESSAGE_SENT, item.messageId)
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (val item = getItem(position)) {
            is ThreadDateTime -> THREAD_DATE_TIME
            is ThreadNewLine -> THREAD_NEW_LINE
            is ThreadError -> THREAD_SENT_MESSAGE_ERROR
            is ThreadSent -> THREAD_SENT_MESSAGE_SENT
            is ThreadSending -> THREAD_SENT_MESSAGE_SENDING
            is ThreadWaiting -> THREAD_WAITING_TO_SEND
            is Message -> if (item.isReceivedMessage()) THREAD_RECEIVED_MESSAGE else THREAD_SENT_MESSAGE
        }
    }

    private fun copyToClipboard() {
        val selectedMessages = getSelectedItems().filterIsInstance<Message>()
        if (selectedMessages.isEmpty()) return

        val textToCopy = if (selectedMessages.size == 1) {
            selectedMessages.first().body
        } else {
            selectedMessages.filter { it.body.isNotEmpty() }.joinToString("\n\n") { message ->
                val format = "${activity.config.dateFormat}, ${activity.getTimeFormat()}"
                val dateTime = DateTime(message.millis()).toString(format)
                val sender = if (message.isReceivedMessage()) message.senderName else activity.getString(R.string.me)
                "[$dateTime] $sender: ${message.body}"
            }
        }

        if (textToCopy.isNotEmpty()) {
            activity.copyToClipboard(textToCopy)
        }
    }

    private fun getSelectedAttachments(): List<Attachment> {
        val selectedMessages = getSelectedItems().filterIsInstance<Message>()
        return selectedMessages.flatMap { it.attachment?.attachments.orEmpty() }
    }

    private fun saveAs() {
        val attachments = getSelectedAttachments()
        if (attachments.isNotEmpty()) {
            (activity as ThreadActivity).saveMMS(attachments)
        }
    }

    private fun shareText() {
        val firstItem = getSelectedItems().firstOrNull() as? Message ?: return
        activity.shareTextIntent(firstItem.body)
    }

    private fun selectText() {
        val firstItem = getSelectedItems().firstOrNull() as? Message ?: return
        if (firstItem.body.trim().isNotEmpty()) {
            SelectTextDialog(activity, firstItem.body)
        }
    }

    private fun showMessageDetails() {
        val message = getSelectedItems().firstOrNull() as? Message ?: return
        MessageDetailsDialog(activity, message)
    }

    private fun askConfirmDelete() {
        val itemsCnt = selectedKeys.size

        // not sure how we can get UnknownFormatConversionException here, so show the error and hope that someone reports it
        val items = try {
            resources.getQuantityString(R.plurals.delete_messages, itemsCnt, itemsCnt)
        } catch (e: Exception) {
            activity.showErrorToast(e)
            return
        }

        val baseString = if (activity.config.useRecycleBin && !isRecycleBin) {
            org.fossify.commons.R.string.move_to_recycle_bin_confirmation
        } else {
            org.fossify.commons.R.string.deletion_confirmation
        }
        val question = String.format(resources.getString(baseString), items)

        DeleteConfirmationDialog(activity, question, activity.config.useRecycleBin && !isRecycleBin) { skipRecycleBin ->
            ensureBackgroundThread {
                val messagesToRemove = getSelectedItems()
                if (messagesToRemove.isNotEmpty()) {
                    val toRecycleBin = !skipRecycleBin && activity.config.useRecycleBin && !isRecycleBin
                    deleteMessages(messagesToRemove.filterIsInstance<Message>(), toRecycleBin, false)
                }
            }
        }
    }

    private fun askConfirmRestore() {
        val itemsCnt = selectedKeys.size

        // not sure how we can get UnknownFormatConversionException here, so show the error and hope that someone reports it
        val items = try {
            resources.getQuantityString(R.plurals.delete_messages, itemsCnt, itemsCnt)
        } catch (e: Exception) {
            activity.showErrorToast(e)
            return
        }

        val baseString = R.string.restore_confirmation
        val question = String.format(resources.getString(baseString), items)

        ConfirmationDialog(activity, question) {
            ensureBackgroundThread {
                val messagesToRestore = getSelectedItems()
                if (messagesToRestore.isNotEmpty()) {
                    deleteMessages(messagesToRestore.filterIsInstance<Message>(), false, true)
                }
            }
        }
    }

    private fun forwardMessage() {
        val message = getSelectedItems().firstOrNull() as? Message ?: return
        val attachment = message.attachment?.attachments?.firstOrNull()
        Intent(activity, NewConversationActivity::class.java).apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, message.body)

            if (attachment != null) {
                putExtra(Intent.EXTRA_STREAM, attachment.getUri())
            }

            activity.startActivity(this)
        }
    }

    private fun getSelectedItems(): ArrayList<ThreadItem> {
        return currentList.filter {
            selectedKeys.contains((it as? Message)?.getSelectionKey() ?: 0)
        } as ArrayList<ThreadItem>
    }

    private fun isThreadDateTime(position: Int) = currentList.getOrNull(position) is ThreadDateTime

    fun updateMessages(
        newMessages: List<ThreadItem>,
        scrollPosition: Int = -1,
        smoothScroll: Boolean = false,
        alignTop: Boolean = false,
        onDone: (() -> Unit)? = null,
    ) {
        val latestMessages = newMessages.toMutableList()
        submitList(latestMessages) {
            refreshBadges(onlyIfChanged = true)
            if (scrollPosition != -1) {
                val manager = recyclerView.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager
                if (alignTop && manager != null) {
                    // the new-texts line at the top of the screen, the texts after it below
                    manager.scrollToPositionWithOffset(scrollPosition, 0)
                } else if (smoothScroll) {
                    recyclerView.smoothScrollToPosition(scrollPosition)
                } else {
                    recyclerView.scrollToPosition(scrollPosition)
                }
            }
            onDone?.invoke()
        }
    }

    /** Each text's own time, as the phone shows times (12 or 24 hour). */
    private val exactTimeFormat by lazy { SimpleDateFormat(activity.getTimeFormat(), Locale.getDefault()) }

    private fun setupView(holder: ViewHolder, view: View, message: Message) {
        ItemMessageBinding.bind(view).apply {
            threadMessageHolder.isSelected = selectedKeys.contains(message.getSelectionKey())
            // the exact time, shown at the right while the chat is dragged to the left (ThreadActivity.showTimes)
            threadMessageWrapper.animate().cancel()
            threadMessageWrapper.translationX = 0f
            threadMessageExactTime.apply {
                animate().cancel()
                text = exactTimeFormat.format(Date(message.millis()))
                setTextColor(look.onBackgroundTextColor(textColor))
                visibility = View.INVISIBLE
                alpha = 0f
                translationX = 0f
            }
            threadMessageBody.apply {
                setText(message.body, TextView.BufferType.SPANNABLE)
                // a comment's quote line shows as a small box on top; tapping it goes to what it quotes
                val bubbleText = if (message.isReceivedMessage()) look.receivedTextColor else look.sentTextColor
                CommentQuoteSpan.apply(this, bubbleText) { onQuoteTap?.invoke(message) }
                // links ask first and show where they really go
                LinkCheck.guardLinks(this, activity)
                // phone numbers, addresses, and days with times can be tapped too
                TextActions.addTaps(this, activity, message.date.toLong(), message.body)
                // a text that's just one to three emoji shows them big
                val emoji = TextFinds.emojiOnlyCount(message.body)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, if (emoji in 1..JUMBO_EMOJI_MOST) jumboSize() else fontSize)
                beVisibleIf(message.body.isNotEmpty())
                setOnLongClickListener {
                    holder.viewLongClicked()
                    true
                }

                setOnClickListener {
                    if (LinkCheck.linkJustTapped()) return@setOnClickListener
                    holder.viewClicked(message)
                }
            }

            val badge = badgeFor(message)
            threadMessageBadge.apply {
                beVisibleIf(badge.isNotEmpty())
                text = badge
                setTextColor(look.onBackgroundTextColor(textColor))
                updateLayoutParams<RelativeLayout.LayoutParams> {
                    removeRule(RelativeLayout.ALIGN_START)
                    removeRule(RelativeLayout.ALIGN_END)
                    val side = if (message.isReceivedMessage()) RelativeLayout.ALIGN_START else RelativeLayout.ALIGN_END
                    // a picture or video with no words: the reaction sits under the picture's own side
                    val anchor = if (message.body.isNotEmpty()) R.id.thread_message_body else R.id.thread_message_attachments_holder
                    addRule(side, anchor)
                }
            }

            // a received text that looks like a scam gets a warning pill under it
            val scamReasons = if (message.isReceivedMessage() && !scamNotes.isDismissed(Stars.keyOf(message))) {
                // checked once per text, not on every scroll
                scamCache.getOrPut(Stars.keyOf(message) + ":" + message.body.hashCode()) { ScamCheck.check(message.body) }
            } else {
                emptyList()
            }
            threadMessageWarning.apply {
                beVisibleIf(scamReasons.isNotEmpty())
                setOnClickListener { if (scamReasons.isNotEmpty()) explainScam(message, scamReasons) }
            }

            if (message.isReceivedMessage()) {
                setupReceivedMessageView(messageBinding = this, message = message)
            } else {
                setupSentMessageView(messageBinding = this, message = message)
            }

            // in a group chat, who wrote it: their first name over the first of their texts in a row
            val writer = if (message.isReceivedMessage() && message.participants.size > 1) writerName(message)?.takeIf { it.isNotBlank() } else null
            val showWriter = writer != null && !sameWriterJustBefore(currentList, holder.bindingAdapterPosition, message)
            threadMessageSenderName.apply {
                beVisibleIf(showWriter)
                if (showWriter) {
                    text = writer
                    setTextColor(look.onBackgroundTextColor(textColor))
                }
            }

            threadMessageAttachmentsHolder.removeAllViews()
            if (message.attachment?.attachments?.isNotEmpty() == true) {
                threadMessageAttachmentsHolder.beVisible()
                for (attachment in message.attachment.attachments) {
                    val mimetype = attachment.mimetype
                    when {
                        mimetype.isImageMimeType() || mimetype.isVideoMimeType() -> setupImageView(holder, binding = this, message, attachment)
                        mimetype.isPlayableAudioMimeType() ->
                            setupAudioView(holder, threadMessageAttachmentsHolder, message, attachment)
                        mimetype.isVCardMimeType() -> setupVCardView(holder, threadMessageAttachmentsHolder, message, attachment)
                        else -> setupFileView(holder, threadMessageAttachmentsHolder, message, attachment)
                    }

                    threadMessagePlayOutline.beVisibleIf(mimetype.startsWith("video/"))
                }
            } else {
                threadMessageAttachmentsHolder.beGone()
                threadMessagePlayOutline.beGone()
            }
        }
    }

    private val scamNotes by lazy { ScamNotes(activity) }
    private val scamCache = HashMap<String, List<ScamCheck.Reason>>()

    private fun explainScam(message: Message, reasons: List<ScamCheck.Reason>) {
        PillSheet.show(activity) { box, ui, close ->
            ui.note(box, activity.getString(R.string.scam_title))
            ui.note(box, ScamCheck.reasonsText(activity, reasons))
            ui.note(box, activity.getString(R.string.scam_advice))
            PillSheet.twoButtons(
                box, ui,
                main = activity.getString(R.string.scam_got_it),
                other = activity.getString(R.string.scam_not_a_scam),
                onMain = close,
                onOther = {
                    close()
                    scamNotes.dismiss(Stars.keyOf(message))
                    notifyDataSetChanged()
                },
            )
        }
    }

    /** A group text's writer by first name, with a last initial when two in the group share it ("Sam J."). */
    private fun writerName(message: Message): String? {
        val people = message.participants
        // only a real match (getSender() would fall back to the first person, labeling the text with the wrong name)
        val index = if (message.senderPhoneNumber.isEmpty()) -1 else people.indexOfFirst { it.doesHavePhoneNumber(message.senderPhoneNumber) }
        return if (index >= 0) {
            GroupNames.firstNames(people.map { it.name })[index]
        } else {
            GroupNames.firstName(message.senderName)
        }
    }

    /** The text just above is from the same person (so their name is already showing). */
    private fun sameWriterJustBefore(list: List<ThreadItem>, position: Int, message: Message): Boolean {
        val before = list.getOrNull(position - 1) as? Message ?: return false
        return message.senderPhoneNumber.isNotEmpty() && before.isReceivedMessage() && before.senderPhoneNumber == message.senderPhoneNumber
    }

    /** Whether a group text shows its writer's name over it (the first of their texts in a row). */
    private fun showsWriter(list: List<ThreadItem>, position: Int, message: Message) =
        message.isReceivedMessage() && message.participants.size > 1 && !sameWriterJustBefore(list, position, message)

    /**
     * A writer's name depends on the text above it. When that changed without the text itself changing (older
     * texts loaded above, a text deleted, the new-texts line put in), the name is redrawn so it's never left wrong.
     */
    override fun onCurrentListChanged(previousList: MutableList<ThreadItem>, currentList: MutableList<ThreadItem>) {
        super.onCurrentListChanged(previousList, currentList)
        if (previousList.isEmpty()) return
        val before = HashMap<Long, Boolean>()
        previousList.forEachIndexed { index, item ->
            if (item is Message && item.isReceivedMessage() && item.participants.size > 1) {
                before[item.getStableId()] = showsWriter(previousList, index, item)
            }
        }
        if (before.isEmpty()) return
        val changed = ArrayList<Long>()
        currentList.forEachIndexed { index, item ->
            if (item is Message) {
                val was = before[item.getStableId()] ?: return@forEachIndexed
                if (was != showsWriter(currentList, index, item)) changed.add(item.getStableId())
            }
        }
        if (changed.isEmpty()) return
        recyclerView.post {
            changed.forEach { key ->
                val at = this.currentList.indexOfFirst { (it as? Message)?.getStableId() == key }
                if (at >= 0) notifyItemChanged(at, WRITER_CHANGED)
            }
        }
    }

    /** Big emoji: a few times the text size, but never huge. */
    private fun jumboSize(): Float {
        val most = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, JUMBO_EMOJI_MAX_SP, activity.resources.displayMetrics)
        return maxOf(fontSize, minOf(fontSize * JUMBO_EMOJI_SCALE, most))
    }

    private fun setupNewLine(view: View, line: ThreadNewLine) {
        ItemThreadNewLineBinding.bind(view).apply {
            val color = activity.getProperPrimaryColor()
            threadNewLineLabel.text = activity.resources.getQuantityString(R.plurals.new_texts_line, line.count, line.count)
            threadNewLineLabel.setTextColor(color)
            threadNewLineLeft.setBackgroundColor(color)
            threadNewLineRight.setBackgroundColor(color)
        }
    }

    private fun setupReceivedMessageView(messageBinding: ItemMessageBinding, message: Message) {
        messageBinding.apply {
            with(ConstraintSet()) {
                clone(threadMessageHolder)
                clear(threadMessageWrapper.id, ConstraintSet.END)
                connect(threadMessageWrapper.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                applyTo(threadMessageHolder)
            }

            threadMessageSenderPhoto.beVisible()
            // a one-line bubble is at least as tall as the round picture beside it, so the picture is never cut off
            threadMessageBody.minHeight = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.list_icon_size_medium)
            threadMessageBody.gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
            threadMessageSenderPhoto.setOnClickListener {
                val contact = message.getSender()!!
                activity.getContactFromAddress(contact.phoneNumbers.first().normalizedNumber) {
                    if (it != null) {
                        activity.startContactDetailsIntent(it)
                    }
                }
            }

            threadMessageBody.apply {
                background = look.bubble(isReceived = true, isRtl = activity.isRTLLayout)
                setPadding(look.paddingPx, look.paddingPx, look.paddingPx, look.paddingPx)
                setTextColor(look.receivedTextColor)
                setLinkTextColor(look.receivedLinkColor)
                typeface = look.typeface
                setCompoundDrawables(null, null, null, null)
            }

            if (!activity.isFinishing && !activity.isDestroyed) {
                // made once per name, not on every bubble shown
                val contactLetterIcon = MessagingCache.letterIcon(activity, message.senderName)
                val placeholder = contactLetterIcon.toDrawable(activity.resources)

                val options = RequestOptions()
                    .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                    .error(placeholder)
                    .centerCrop()

                Glide.with(activity)
                    .load(look.chatPhoto?.takeIf { showChatPhotoOnBubbles } ?: message.senderPhotoUri)
                    .placeholder(placeholder)
                    .apply(options)
                    .apply(RequestOptions.circleCropTransform())
                    .into(threadMessageSenderPhoto)
            }
        }
    }

    private fun setupSentMessageView(messageBinding: ItemMessageBinding, message: Message) {
        messageBinding.apply {
            with(ConstraintSet()) {
                clone(threadMessageHolder)
                clear(threadMessageWrapper.id, ConstraintSet.START)
                connect(threadMessageWrapper.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
                applyTo(threadMessageHolder)
            }

            val contrastColor = look.sentTextColor

            threadMessageBody.apply {
                updateLayoutParams<RelativeLayout.LayoutParams> {
                    removeRule(RelativeLayout.END_OF)
                    addRule(RelativeLayout.ALIGN_PARENT_END)
                }

                background = look.bubble(isReceived = false, isRtl = activity.isRTLLayout)
                setPadding(look.paddingPx, look.paddingPx, look.paddingPx, look.paddingPx)
                setTextColor(contrastColor)
                setLinkTextColor(contrastColor)

                if (message.isScheduled) {
                    typeface = Typeface.create(look.typeface, Typeface.ITALIC)
                    val scheduledDrawable = AppCompatResources.getDrawable(activity, org.fossify.commons.R.drawable.ic_clock_vector)?.apply {
                        applyColorFilter(contrastColor)
                        val size = lineHeight
                        setBounds(0, 0, size, size)
                    }

                    setCompoundDrawables(null, null, scheduledDrawable, null)
                } else {
                    typeface = look.typeface
                    setCompoundDrawables(null, null, null, null)
                }
            }
        }
    }

    private fun setupImageView(holder: ViewHolder, binding: ItemMessageBinding, message: Message, attachment: Attachment) = binding.apply {
        val mimetype = attachment.mimetype
        val uri = attachment.getUri()

        val imageView = ItemAttachmentImageBinding.inflate(layoutInflater)
        threadMessageAttachmentsHolder.addView(imageView.root)

        val placeholderDrawable = Color.TRANSPARENT.toDrawable()
        val options = RequestOptions()
            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
            .placeholder(placeholderDrawable)
            .transform(FitCenter())

        Glide.with(root.context)
            .load(uri)
            .apply(options)
            .dontAnimate()
            .override(maxChatBubbleWidth, maxChatBubbleWidth * MAX_MEDIA_HEIGHT_RATIO)
            .downsample(DownsampleStrategy.AT_MOST)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
                    threadMessagePlayOutline.beGone()
                    threadMessageAttachmentsHolder.removeView(imageView.root)
                    return false
                }

                override fun onResourceReady(dr: Drawable, a: Any, t: Target<Drawable>, d: DataSource, i: Boolean) = false
            })
            .into(imageView.attachmentImage)

        // as wide as the bubble's space really is (it is narrower than 80% of the screen once the
        // side margins and the sender's photo are taken off), so the whole picture shows, never clipped
        imageView.attachmentImage.updateLayoutParams<ViewGroup.LayoutParams> {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.WRAP_CONTENT
        }

        imageView.attachmentImage.setOnClickListener {
            if (actModeCallback.isSelectable) {
                holder.viewClicked(message)
            } else {
                // full screen, with the chat's other pictures and videos a swipe away: the ones shown in the chat,
                // in the chat's order, go along so swiping works at once (older ones are added when they're found)
                val inChat = currentList.filterIsInstance<Message>()
                    .flatMap { it.attachment?.attachments.orEmpty() }
                    .filter { it.mimetype.isImageMimeType() || it.mimetype.isVideoMimeType() }
                    .map { com.scooter1084.texts.activities.MediaViewerActivity.Shown(it.getUri(), it.mimetype, it.filename) }
                com.scooter1084.texts.activities.MediaViewerActivity.open(activity, message.threadId, uri, mimetype, attachment.filename, inChat)
            }
        }
        imageView.root.setOnLongClickListener {
            holder.viewLongClicked()
            true
        }
    }

    private fun setupAudioView(holder: ViewHolder, parent: LinearLayout, message: Message, attachment: Attachment) {
        val audioView = ItemAttachmentAudioBinding.inflate(layoutInflater).apply {
            setupAudio(
                uri = attachment.getUri(),
                onOpenWith = {
                    activity.launchViewIntent(attachment.getUri(), attachment.mimetype, attachment.filename)
                },
                onSelect = { holder.viewClicked(message) },
                onLongClick = { holder.viewLongClicked() },
                isSelecting = { actModeCallback.isSelectable }
            )
        }.root
        parent.addView(audioView)
        addShowWords(parent, attachment.getUri())
    }

    /** A small "Show words" link under a voice note. Words are only made when it is tapped, and kept after. */
    private fun addShowWords(parent: LinearLayout, uri: Uri) {
        if (onShowWords == null) return
        val saved = Transcripts(activity).get(uri)
        val primary = activity.getProperPrimaryColor()
        val plain = activity.getProperTextColor()
        val padding = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.medium_margin)
        val words = TextView(activity).apply {
            id = R.id.thread_voice_words
            setPadding(padding, padding / 2, padding, padding / 2)
            textSize = WORDS_TEXT_SP
            if (saved != null) {
                text = saved
                setTextColor(plain)
            } else {
                text = activity.getString(R.string.show_words)
                setTextColor(primary)
                typeface = Typeface.DEFAULT_BOLD
                setOnClickListener {
                    if (actModeCallback.isSelectable) return@setOnClickListener
                    setOnClickListener(null)
                    text = activity.getString(R.string.making_words)
                    typeface = Typeface.DEFAULT
                    onShowWords?.invoke(uri) { result ->
                        text = result
                        setTextColor(plain)
                    }
                }
            }
        }
        parent.addView(words)
    }

    private fun setupVCardView(holder: ViewHolder, parent: LinearLayout, message: Message, attachment: Attachment) {
        val uri = attachment.getUri()
        val vCardView = ItemAttachmentVcardBinding.inflate(layoutInflater).apply {
            setupVCardPreview(
                activity = activity,
                uri = uri,
                onClick = {
                    if (actModeCallback.isSelectable) {
                        holder.viewClicked(message)
                    } else {
                        val intent = Intent(activity, VCardViewerActivity::class.java).also {
                            it.putExtra(EXTRA_VCARD_URI, uri)
                        }
                        activity.startActivity(intent)
                    }
                },
                onLongClick = { holder.viewLongClicked() }
            )
        }.root

        parent.addView(vCardView)
    }

    private fun setupFileView(holder: ViewHolder, parent: LinearLayout, message: Message, attachment: Attachment) {
        val mimetype = attachment.mimetype
        val uri = attachment.getUri()
        val attachmentView = ItemAttachmentDocumentBinding.inflate(layoutInflater).apply {
            setupDocumentPreview(
                uri = uri,
                title = attachment.filename,
                mimeType = attachment.mimetype,
                onClick = {
                    if (actModeCallback.isSelectable) {
                        holder.viewClicked(message)
                    } else {
                        activity.launchViewIntent(uri, mimetype, attachment.filename)
                    }
                },
                onLongClick = { holder.viewLongClicked() }
            )
        }.root

        parent.addView(attachmentView)
    }

    private fun setupDateTime(view: View, dateTime: ThreadDateTime) {
        ItemThreadDateTimeBinding.bind(view).apply {
            threadDateTime.apply {
                text = (dateTime.date * 1000L).formatDateOrTime(
                    context = context,
                    hideTimeOnOtherDays = false,
                    showCurrentYear = false
                )
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
            }
            threadDateTime.setTextColor(look.onBackgroundTextColor(textColor))

            threadSimIcon.beVisibleIf(hasMultipleSIMCards)
            threadSimNumber.beVisibleIf(hasMultipleSIMCards)
            if (hasMultipleSIMCards) {
                threadSimNumber.text = dateTime.simID
                threadSimNumber.setTextColor(textColor.getContrastColor())
                threadSimIcon.applyColorFilter(textColor)
            }
        }
    }

    private fun setupThreadSuccess(view: View, isDelivered: Boolean) {
        ItemThreadSuccessBinding.bind(view).apply {
            threadSuccess.setImageResource(if (isDelivered) R.drawable.ic_check_double_vector else org.fossify.commons.R.drawable.ic_check_vector)
            threadSuccess.applyColorFilter(look.onBackgroundTextColor(textColor))
        }
    }

    private fun setupThreadError(view: View) {
        val binding = ItemThreadErrorBinding.bind(view)
        binding.threadError.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize - 4)
    }

    private fun setupThreadSending(view: View) {
        ItemThreadSendingBinding.bind(view).threadSending.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
            setTextColor(look.onBackgroundTextColor(textColor))
        }
    }

    private fun setupThreadWaiting(view: View, item: ThreadWaiting) {
        ItemThreadWaitingBinding.bind(view).apply {
            threadWaitingBody.apply {
                text = item.text
                maxWidth = maxChatBubbleWidth
                background = look.bubble(isReceived = false, isRtl = activity.isRTLLayout)
                setPadding(look.paddingPx, look.paddingPx, look.paddingPx, look.paddingPx)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                setTextColor(look.sentTextColor)
                typeface = look.typeface
            }
            threadWaitingLabel.setTextColor(look.onBackgroundTextColor(textColor))
            threadWaitingUndo.setTextColor(activity.getProperPrimaryColor())
            threadWaitingUndo.setOnClickListener { onUndoSend?.invoke() }
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed && !activity.isFinishing) {
            val binding = (holder as ThreadViewHolder).binding
            if (binding is ItemMessageBinding) {
                Glide.with(activity).clear(binding.threadMessageSenderPhoto)
            }
        }
    }

    inner class ThreadViewHolder(val binding: ViewBinding) : ViewHolder(binding.root)
}

private class ThreadItemDiffCallback : DiffUtil.ItemCallback<ThreadItem>() {

    override fun areItemsTheSame(oldItem: ThreadItem, newItem: ThreadItem): Boolean {
        if (oldItem::class.java != newItem::class.java) return false
        return when (oldItem) {
            is ThreadError -> oldItem.messageId == (newItem as ThreadError).messageId
            is ThreadSent -> oldItem.messageId == (newItem as ThreadSent).messageId
            is ThreadSending -> oldItem.messageId == (newItem as ThreadSending).messageId
            is ThreadWaiting -> true
            is ThreadNewLine -> true
            is Message -> Message.areItemsTheSame(oldItem, newItem as Message)
            is ThreadDateTime -> {
                val new = newItem as ThreadDateTime
                oldItem.date == new.date && oldItem.simID == new.simID
            }
        }
    }

    override fun areContentsTheSame(oldItem: ThreadItem, newItem: ThreadItem): Boolean {
        if (oldItem::class.java != newItem::class.java) return false
        return when (oldItem) {
            is ThreadSending -> true
            is ThreadWaiting -> oldItem.text == (newItem as ThreadWaiting).text
            is ThreadNewLine -> oldItem.count == (newItem as ThreadNewLine).count
            is ThreadDateTime -> oldItem.simID == (newItem as ThreadDateTime).simID
            is ThreadError -> oldItem.messageText == (newItem as ThreadError).messageText
            is ThreadSent -> oldItem.delivered == (newItem as ThreadSent).delivered
            is Message -> Message.areContentsTheSame(oldItem, newItem as Message)
        }
    }
}

private const val WRITER_CHANGED = "writer"
private const val JUMBO_EMOJI_MOST = 3
private const val JUMBO_EMOJI_SCALE = 2.5f
private const val JUMBO_EMOJI_MAX_SP = 64f
