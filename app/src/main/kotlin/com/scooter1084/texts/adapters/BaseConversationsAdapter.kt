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
import com.scooter1084.texts.helpers.RowLook
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.RowLookPainter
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
    private val painter by lazy { RowLookPainter(activity) }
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
            if (look.hasOwnColors) setupView(row, conversation, position)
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
            val locked = isLocked(conversation.threadId)
            // a chat's own look (🎨 Customize); a locked chat never shows its picture
            val look = rowLookFor(conversation.threadId)
            val picture: Bitmap? = if (look.picture == null || locked) null else rowLookStore.bitmap(look)
            val smsDraft = drafts[conversation.threadId]
            draftIndicator.beVisibleIf(!smsDraft.isNullOrEmpty())
            pinIndicator.beVisibleIf(isPinned(conversation.threadId))

            conversationFrame.isSelected = selectedKeys.contains(conversation.hashCode())

            // the chat's emoji tag goes first, so a long name can't push it out of sight; a muted chat gets a
            // small bell mark, so it's clear why it stays quiet
            conversationAddress.text = (look.emoji?.let { "$it  " } ?: "") +
                (if (isMuted(conversation.threadId)) "\uD83D\uDD15 ${conversation.title}" else conversation.title)

            // a locked chat keeps its last text out of the list
            conversationBodyShort.text = if (locked) {
                activity.getString(R.string.locked_chat)
            } else {
                // a group chat says who wrote last: "Jane: See you at 5"
                smsDraft ?: lastWriters[conversation.threadId]?.takeIf { conversation.snippet.isNotBlank() }
                    ?.let { "$it: ${conversation.snippet}" } ?: conversation.snippet
            }

            conversationDate.text = (conversation.date * 1000L).formatDateOrTime(
                context = activity,
                hideTimeOnOtherDays = true,
                showCurrentYear = false
            )

            val isUnread = !conversation.read
            val style = if (isUnread) {
                if (conversation.isScheduled) Typeface.BOLD_ITALIC else Typeface.BOLD
            } else {
                if (conversation.isScheduled) Typeface.ITALIC else Typeface.NORMAL
            }
            // the card, the words' colors and sizes, the name's style, the ring and the row's size
            val painted = painter.paint(
                this, look, picture, isUnread, backgroundColor, textColor, properPrimaryColor, fontSize,
                FontHelper.getTypeface(activity), style,
            ) { cardBackground(washFor(conversation.threadId, position), isUnread) }
            conversationBodyShort.alpha = when {
                isUnread -> 1f
                painted.ownColors -> OWN_COLORS_READ_ALPHA
                else -> READ_ALPHA
            }
            draftIndicator.setTextColor(if (painted.ownColors) painted.name else properPrimaryColor)
            pinIndicator.applyColorFilter(painted.words)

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
        private const val READ_ALPHA = 0.7f
        // a read chat's text on a row with its own colors stays a little stronger, to read well on them
        private const val OWN_COLORS_READ_ALPHA = 0.85f
        private val NO_LOOK = RowLook()

        // shades of Scooter orange: apricot, tangerine, peach, deep orange, honey
        private val CARD_WASHES = intArrayOf(
            0xFFFFB347.toInt(), 0xFFFF8A2A.toInt(), 0xFFFF9E6E.toInt(), 0xFFF0620F.toInt(), 0xFFFFC233.toInt(),
        )
        // how strongly each shade shows over the background, so neighbours look clearly different
        private val CARD_STRENGTHS = floatArrayOf(0.24f, 0.30f, 0.20f, 0.34f, 0.18f)
    }
}
