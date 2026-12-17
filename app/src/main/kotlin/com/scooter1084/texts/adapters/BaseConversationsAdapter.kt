package com.scooter1084.texts.adapters

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import androidx.core.graphics.ColorUtils
import android.os.Parcelable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.qtalk.recyclerviewfastscroller.RecyclerViewFastScroller
import org.fossify.commons.adapters.MyRecyclerViewListAdapter
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.helpers.FontHelper
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyRecyclerView
import com.scooter1084.texts.activities.SimpleActivity
import com.scooter1084.texts.databinding.ItemConversationBinding
import com.scooter1084.texts.extensions.chatLooks
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.getAllDrafts
import com.scooter1084.texts.helpers.LastWriters
import com.scooter1084.texts.helpers.MessagingCache
import com.scooter1084.texts.helpers.RowColors
import com.scooter1084.texts.helpers.RowLook
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.RowPictureDrawable
import com.scooter1084.texts.models.Conversation

@Suppress("LeakingThis")
abstract class BaseConversationsAdapter(
    activity: SimpleActivity,
    recyclerView: MyRecyclerView,
    onRefresh: () -> Unit,
    itemClick: (Any) -> Unit,
) : MyRecyclerViewListAdapter<Conversation>(
    activity = activity,
    recyclerView = recyclerView,
    diffUtil = ConversationDiffCallback(),
    itemClick = itemClick,
    onRefresh = onRefresh
),
    RecyclerViewFastScroller.OnPopupTextUpdate {
    private var fontSize = activity.getTextSize()
    private var drafts = HashMap<Long, String>()

    private var recyclerViewState: Parcelable? = null

    // What each row needs from settings, read once and reused while scrolling instead of on every row.
    // These come before init, which already uses them.
    private var lockedThreads: Set<Long>? = null
    private var pinnedThreads: Set<String>? = null
    private val mutedThreads = HashMap<Long, Boolean>()
    private val chatPhotos = HashMap<Long, String?>()
    // each chat's own look (🎨 Customize): read once, again when one is changed
    private val rowLookStore by lazy { RowLooks(activity) }
    private var rowLooks: Map<Long, RowLook>? = null
    private var shownRowLooks = RowLooks.version

    init {
        setupDragListener(true)
        setHasStableIds(true)
        updateDrafts()

        registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = restoreRecyclerViewState()
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) =
                restoreRecyclerViewState()

            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) =
                restoreRecyclerViewState()
        })
    }

    @SuppressLint("NotifyDataSetChanged")
    fun updateFontSize() {
        fontSize = activity.getTextSize()
        notifyDataSetChanged()
    }

    fun updateConversations(
        newConversations: ArrayList<Conversation>,
        commitCallback: (() -> Unit)? = null,
    ) {
        saveRecyclerViewState()
        submitList(newConversations.toList(), commitCallback)
    }

    /** Redraws every row now, after a chat was quieted or switched back on. */
    @SuppressLint("NotifyDataSetChanged")
    fun redrawRows() {
        forgetRowFacts()
        notifyDataSetChanged()
    }

    // who wrote the newest text in each group chat ("Jane"), for "Jane: See you at 5"
    private var lastWriters: Map<Long, String> = emptyMap()

    /** Works out who wrote last in each group chat, off the screen's thread, and redraws if that changed. */
    @SuppressLint("NotifyDataSetChanged")
    fun updateLastWriters(chats: List<Conversation>) {
        if (chats.none { it.isGroupConversation }) return
        ensureBackgroundThread {
            val found = try {
                LastWriters.of(activity, chats)
            } catch (_: Exception) {
                return@ensureBackgroundThread
            }
            activity.runOnUiThread {
                if (found != lastWriters) {
                    lastWriters = found
                    notifyDataSetChanged()
                }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun updateDrafts() {
        // coming back to the list: locks, mutes, pins and chat pictures may have changed
        forgetRowFacts()
        // a chat was just customized: show its new look straight away
        if (shownRowLooks != RowLooks.version) {
            shownRowLooks = RowLooks.version
            notifyDataSetChanged()
        }
        ensureBackgroundThread {
            val newDrafts = HashMap<Long, String>()
            fetchDrafts(newDrafts)
            activity.runOnUiThread {
                if (drafts.hashCode() != newDrafts.hashCode()) {
                    drafts = newDrafts
                    notifyDataSetChanged()
                }
            }
        }
    }

    override fun getSelectableItemCount() = itemCount

    protected fun getSelectedItems() = currentList.filter {
        selectedKeys.contains(it.hashCode())
    } as ArrayList<Conversation>

    override fun getIsItemSelectable(position: Int) = true

    override fun getItemSelectionKey(position: Int) = currentList.getOrNull(position)?.hashCode()

    override fun getItemKeyPosition(key: Int) = currentList.indexOfFirst { it.hashCode() == key }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemConversationBinding.inflate(layoutInflater, parent, false)
        return createViewHolder(binding.root)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val conversation = getItem(position)
        holder.bindView(
            conversation,
            allowSingleClick = true,
            allowLongClick = true
        ) { itemView, _ ->
            setupView(itemView, conversation, position)
        }
        bindViewHolder(holder)
    }

    override fun getItemId(position: Int) = getItem(position).threadId

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed && !activity.isFinishing) {
            val itemView = ItemConversationBinding.bind(holder.itemView)
            Glide.with(activity).clear(itemView.conversationImage)
        }
    }

    private fun forgetRowFacts() {
        lockedThreads = null
        pinnedThreads = null
        mutedThreads.clear()
        chatPhotos.clear()
        rowLooks = null
    }

    /**
     * Coming back to the list, the screen paints every row's words in the usual text color: put the colors of
     * chats with a color or picture of their own back straight away.
     */
    fun repaintCustomRows() {
        for (i in 0 until recyclerView.childCount) {
            val row = recyclerView.getChildAt(i)
            val position = recyclerView.getChildAdapterPosition(row)
            val conversation = currentList.getOrNull(position) ?: continue
            val look = rowLookFor(conversation.threadId)
            if (look.color != null || look.picture != null) setupView(row, conversation, position)
        }
    }

    private fun rowLookFor(threadId: Long): RowLook =
        (rowLooks ?: rowLookStore.all().also { rowLooks = it })[threadId] ?: NO_LOOK

    private fun isLocked(threadId: Long) =
        threadId in (lockedThreads ?: activity.chatFlags.lockedThreads.also { lockedThreads = it })

    private fun isPinned(threadId: Long) =
        threadId.toString() in (pinnedThreads ?: activity.config.pinnedConversations.toSet().also { pinnedThreads = it })

    private fun isMuted(threadId: Long) = mutedThreads.getOrPut(threadId) { activity.chatFlags.isMuted(threadId) }

    private fun chatPhotoPath(threadId: Long) =
        chatPhotos.getOrPut(threadId) { activity.chatLooks.chatPhotoFor(threadId)?.absolutePath }

    private fun fetchDrafts(drafts: HashMap<Long, String>) {
        drafts.clear()
        for ((threadId, draft) in activity.getAllDrafts()) {
            drafts[threadId] = draft
        }
    }

    private fun setupView(view: View, conversation: Conversation, position: Int) {
        ItemConversationBinding.bind(view).apply {
            // a chat's own look (🎨 Customize): its color, or a picture behind the words (never on a locked chat)
            val look = rowLookFor(conversation.threadId)
            val picture: Bitmap? = if (look.picture == null || isLocked(conversation.threadId)) null else rowLookStore.bitmap(look)
            val ownColor = look.color
            val fill = ownColor?.let { RowColors.fill(backgroundColor, it, !conversation.read) }
            val wordsColor = when {
                picture != null -> Color.WHITE
                fill != null -> RowColors.words(fill, textColor)
                else -> textColor
            }
            val nameColor = when {
                picture != null -> Color.WHITE
                fill != null && ownColor != null -> RowColors.name(fill, ownColor)
                else -> textColor
            }
            root.background = when {
                picture != null -> pictureBackground(picture, !conversation.read)
                fill != null -> colorBackground(fill, nameColor, wordsColor, !conversation.read)
                else -> cardBackground(washFor(conversation.threadId, position), !conversation.read)
            }
            val smsDraft = drafts[conversation.threadId]
            draftIndicator.beVisibleIf(!smsDraft.isNullOrEmpty())
            draftIndicator.setTextColor(if (picture != null || fill != null) nameColor else properPrimaryColor)

            pinIndicator.beVisibleIf(isPinned(conversation.threadId))
            pinIndicator.applyColorFilter(wordsColor)

            conversationFrame.isSelected = selectedKeys.contains(conversation.hashCode())

            conversationAddress.apply {
                // a muted chat gets a small bell mark, so it's clear why it stays quiet
                // the chat's emoji tag goes first, so a long name can't push it out of sight
                text = (look.emoji?.let { "$it  " } ?: "") +
                    (if (isMuted(conversation.threadId)) "\uD83D\uDD15 ${conversation.title}" else conversation.title)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 1.2f)
            }

            conversationBodyShort.apply {
                // a locked chat keeps its last text out of the list
                text = if (isLocked(conversation.threadId)) {
                    activity.getString(R.string.locked_chat)
                } else {
                    // a group chat says who wrote last: "Jane: See you at 5"
                    smsDraft ?: lastWriters[conversation.threadId]?.takeIf { conversation.snippet.isNotBlank() }
                        ?.let { "$it: ${conversation.snippet}" } ?: conversation.snippet
                }
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.9f)
            }

            conversationDate.apply {
                text = (conversation.date * 1000L).formatDateOrTime(
                    context = context,
                    hideTimeOnOtherDays = true,
                    showCurrentYear = false
                )

                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.8f)
            }

            val isUnread = !conversation.read
            val style = if (isUnread) {
                conversationBodyShort.alpha = 1f
                if (conversation.isScheduled) Typeface.BOLD_ITALIC else Typeface.BOLD
            } else {
                conversationBodyShort.alpha = 0.7f
                if (conversation.isScheduled) Typeface.ITALIC else Typeface.NORMAL
            }
            val customTypeface = FontHelper.getTypeface(activity)
            conversationAddress.setTypeface(customTypeface, style)
            conversationBodyShort.setTypeface(customTypeface, style)
            conversationDate.setTypeface(customTypeface, style)

            conversationAddress.setTextColor(nameColor)
            conversationBodyShort.setTextColor(wordsColor)
            conversationDate.setTextColor(wordsColor)
            // on a picture, a soft shadow keeps the words clear (rows are reused, so always set it)
            val shadow = if (picture != null) PICTURE_SHADOW_DP * resources.displayMetrics.density else 0f
            arrayListOf(conversationAddress, conversationBodyShort, conversationDate, draftIndicator).forEach {
                it.setShadowLayer(shadow, 0f, if (picture != null) 1f else 0f, if (picture != null) Color.BLACK else Color.TRANSPARENT)
            }

            setupBadgeCount(unreadCountBadge, isUnread, conversation.unreadCount)
            // at group conversations we use an icon as the placeholder, not any letter; the letter picture is
            // made once per name, not on every row shown
            val placeholder = if (conversation.isGroupConversation) {
                SimpleContactsHelper(activity).getColoredGroupIcon(conversation.title)
            } else {
                BitmapDrawable(activity.resources, MessagingCache.letterIcon(activity, conversation.title))
            }

            // a picture chosen for this chat in Chat look wins over the contact photo
            SimpleContactsHelper(activity).loadContactImage(
                path = chatPhotoPath(conversation.threadId) ?: conversation.photoUri,
                imageView = conversationImage,
                placeholderName = conversation.title,
                placeholderImage = placeholder
            )
        }
    }

    // Each chat's colour, worked out once per list so two chats next to each other never match.
    private var washes = IntArray(0)

    override fun onCurrentListChanged(previousList: MutableList<Conversation>, currentList: MutableList<Conversation>) {
        super.onCurrentListChanged(previousList, currentList)
        forgetRowFacts()
        val old = HashMap<Long, Int>(washes.size)
        previousList.forEachIndexed { i, c -> washes.getOrNull(i)?.let { old[c.threadId] = it } }
        val fresh = IntArray(currentList.size)
        currentList.forEachIndexed { i, conversation ->
            var wash = Math.floorMod(conversation.threadId, CARD_WASHES.size.toLong()).toInt()
            if (i > 0 && wash == fresh[i - 1]) wash = (wash + 1) % CARD_WASHES.size
            fresh[i] = wash
        }
        washes = fresh
        // a chat that kept its place in the list but changed colour is redrawn
        currentList.forEachIndexed { i, conversation ->
            val before = old[conversation.threadId]
            if (before != null && before != fresh[i]) notifyItemChanged(i)
        }
    }

    private fun washFor(threadId: Long, position: Int): Int =
        washes.getOrElse(position) { Math.floorMod(threadId, CARD_WASHES.size.toLong()).toInt() }

    /**
     * Each chat is a rounded card with a little space around it, all in one soft tint of the app colour,
     * so the list looks even whatever colours the user picks. Chats with new texts are a little stronger, with an outline.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun cardBackground(shade: Int, isUnread: Boolean): RippleDrawable {
        val density = resources.displayMetrics.density
        val strength = CARD_TINT + if (isUnread) UNREAD_EXTRA else 0f
        val fill = ColorUtils.blendARGB(backgroundColor, properPrimaryColor, strength)
        fun card(color: Int) = GradientDrawable().apply {
            cornerRadius = CARD_CORNER_DP * density
            setColor(color)
            if (isUnread) setStroke((UNREAD_STROKE_DP * density).toInt(), ColorUtils.setAlphaComponent(properPrimaryColor, UNREAD_STROKE_ALPHA))
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), card(ColorUtils.blendARGB(backgroundColor, properPrimaryColor, SELECTED_TINT)))
            addState(intArrayOf(), card(fill))
        }
        val ripple = ColorStateList.valueOf(ColorUtils.setAlphaComponent(properPrimaryColor, RIPPLE_ALPHA))
        return RippleDrawable(ripple, states, card(Color.BLACK))
    }

    /**
     * A chat with a color of its own: its card in that color. New texts give it an outline in the name's color;
     * picked with a long press, a thicker outline in the words' color.
     */
    private fun colorBackground(fill: Int, nameColor: Int, wordsColor: Int, isUnread: Boolean): RippleDrawable {
        val density = resources.displayMetrics.density
        fun card(strokeColor: Int?, strokeDp: Float) = GradientDrawable().apply {
            cornerRadius = CARD_CORNER_DP * density
            setColor(fill)
            if (strokeColor != null) setStroke((strokeDp * density).toInt(), strokeColor)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), card(wordsColor, SELECTED_STROKE_DP))
            addState(intArrayOf(), card(if (isUnread) nameColor else null, UNREAD_STROKE_DP))
        }
        return RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(wordsColor, RIPPLE_ALPHA)), states, cardMask(density))
    }

    /** A chat with a picture of its own: the picture fills the card, darkened so the white words stay clear. */
    private fun pictureBackground(picture: Bitmap, isUnread: Boolean): RippleDrawable {
        val density = resources.displayMetrics.density
        val corner = CARD_CORNER_DP * density
        val states = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_selected),
                RowPictureDrawable(picture, corner, PICTURE_DIM_SELECTED, SELECTED_STROKE_DP * density, properPrimaryColor),
            )
            addState(intArrayOf(), RowPictureDrawable(picture, corner, PICTURE_DIM, if (isUnread) UNREAD_STROKE_DP * density else 0f, properPrimaryColor))
        }
        return RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(Color.WHITE, RIPPLE_ALPHA)), states, cardMask(density))
    }

    private fun cardMask(density: Float) = GradientDrawable().apply {
        cornerRadius = CARD_CORNER_DP * density
        setColor(Color.BLACK)
    }

    private fun setupBadgeCount(view: TextView, isUnread: Boolean, count: Int) {
        view.apply {
            beVisibleIf(isUnread)
            if (isUnread) {
                text = when {
                    count > MAX_UNREAD_BADGE_COUNT -> "$MAX_UNREAD_BADGE_COUNT+"
                    count == 0 -> ""
                    else -> count.toString()
                }
                setTextColor(properPrimaryColor.getContrastColor())
                background?.applyColorFilter(properPrimaryColor)
            }
        }
    }

    override fun onChange(position: Int) = currentList.getOrNull(position)?.title ?: ""

    private fun saveRecyclerViewState() {
        recyclerViewState = recyclerView.layoutManager?.onSaveInstanceState()
    }

    private fun restoreRecyclerViewState() {
        recyclerView.layoutManager?.onRestoreInstanceState(recyclerViewState)
    }

    private class ConversationDiffCallback : DiffUtil.ItemCallback<Conversation>() {
        override fun areItemsTheSame(oldItem: Conversation, newItem: Conversation): Boolean {
            return Conversation.areItemsTheSame(oldItem, newItem)
        }

        override fun areContentsTheSame(oldItem: Conversation, newItem: Conversation): Boolean {
            return Conversation.areContentsTheSame(oldItem, newItem)
        }
    }

    companion object {
        private const val MAX_UNREAD_BADGE_COUNT = 99
        private const val CARD_CORNER_DP = 22f
        private const val UNREAD_EXTRA = 0.08f
        // every chat card: this much of the app colour over the background
        private const val CARD_TINT = 0.14f
        private const val SELECTED_TINT = 0.45f
        private const val UNREAD_STROKE_DP = 2f
        private const val UNREAD_STROKE_ALPHA = 0xCC
        private const val RIPPLE_ALPHA = 0x40
        private const val SELECTED_STROKE_DP = 4f
        // how dark a row's picture gets under the words (out of 255), and a little more when picked
        private const val PICTURE_DIM = 0x8C
        private const val PICTURE_DIM_SELECTED = 0xB4
        private const val PICTURE_SHADOW_DP = 2f
        private val NO_LOOK = RowLook()

        // shades of Scooter orange: apricot, tangerine, peach, deep orange, honey
        private val CARD_WASHES = intArrayOf(
            0xFFFFB347.toInt(), 0xFFFF8A2A.toInt(), 0xFFFF9E6E.toInt(), 0xFFF0620F.toInt(), 0xFFFFC233.toInt(),
        )
        // how strongly each shade shows over the background, so neighbours look clearly different
        private val CARD_STRENGTHS = floatArrayOf(0.24f, 0.30f, 0.20f, 0.34f, 0.18f)
    }
}
