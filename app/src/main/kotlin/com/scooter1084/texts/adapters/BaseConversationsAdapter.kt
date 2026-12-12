package com.scooter1084.texts.adapters

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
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

    @SuppressLint("NotifyDataSetChanged")
    fun updateDrafts() {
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

    private fun fetchDrafts(drafts: HashMap<Long, String>) {
        drafts.clear()
        for ((threadId, draft) in activity.getAllDrafts()) {
            drafts[threadId] = draft
        }
    }

    private fun setupView(view: View, conversation: Conversation, position: Int) {
        ItemConversationBinding.bind(view).apply {
            root.background = cardBackground(washFor(conversation.threadId, position), !conversation.read)
            val smsDraft = drafts[conversation.threadId]
            draftIndicator.beVisibleIf(!smsDraft.isNullOrEmpty())
            draftIndicator.setTextColor(properPrimaryColor)

            pinIndicator.beVisibleIf(
                activity.config.pinnedConversations.contains(conversation.threadId.toString())
            )
            pinIndicator.applyColorFilter(textColor)

            conversationFrame.isSelected = selectedKeys.contains(conversation.hashCode())

            conversationAddress.apply {
                // a muted chat gets a small bell mark, so it's clear why it stays quiet
                text = if (activity.chatFlags.isMuted(conversation.threadId)) "\uD83D\uDD15 ${conversation.title}" else conversation.title
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 1.2f)
            }

            conversationBodyShort.apply {
                // a locked chat keeps its last text out of the list
                text = if (activity.chatFlags.isLocked(conversation.threadId)) {
                    activity.getString(R.string.locked_chat)
                } else {
                    smsDraft ?: conversation.snippet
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

            arrayListOf(conversationAddress, conversationBodyShort, conversationDate).forEach {
                it.setTextColor(textColor)
            }

            setupBadgeCount(unreadCountBadge, isUnread, conversation.unreadCount)
            // at group conversations we use an icon as the placeholder, not any letter
            val placeholder = if (conversation.isGroupConversation) {
                SimpleContactsHelper(activity).getColoredGroupIcon(conversation.title)
            } else {
                null
            }

            // a picture chosen for this chat in Chat look wins over the contact photo
            val chatPhoto = activity.chatLooks.chatPhotoFor(conversation.threadId)
            SimpleContactsHelper(activity).loadContactImage(
                path = chatPhoto?.absolutePath ?: conversation.photoUri,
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
        CARD_WASHES[washes.getOrElse(position) { Math.floorMod(threadId, CARD_WASHES.size.toLong()).toInt() }]

    /**
     * Each chat is a rounded card with a little space around it, in its own cheerful colour:
     * orange, blue, purple, pink or lime. Chats with new texts are a little brighter, with an outline.
     */
    private fun cardBackground(wash: Int, isUnread: Boolean): RippleDrawable {
        val density = resources.displayMetrics.density
        val fill = ColorUtils.blendARGB(backgroundColor, wash, if (isUnread) UNREAD_TINT else CARD_TINT)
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
        private const val CARD_TINT = 0.22f
        private const val UNREAD_TINT = 0.34f
        private const val SELECTED_TINT = 0.45f
        private const val UNREAD_STROKE_DP = 2f
        private const val UNREAD_STROKE_ALPHA = 0xCC
        private const val RIPPLE_ALPHA = 0x40

        // Scooter orange, blue, purple, pink and lime green
        private val CARD_WASHES = intArrayOf(
            0xFFFF7A1A.toInt(), 0xFF2F7BFF.toInt(), 0xFF8B5CF6.toInt(), 0xFFFF4F9A.toInt(), 0xFF7ED321.toInt(),
        )
    }
}
