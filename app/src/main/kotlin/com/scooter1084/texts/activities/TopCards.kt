package com.scooter1084.texts.activities

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.SimpleContactsHelper
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.helpers.AutoBackup
import com.scooter1084.texts.helpers.GroupNames
import com.scooter1084.texts.helpers.MissedTexts
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.models.Conversation

/**
 * The extras around the chat list: a friendly backup reminder at the top when backups haven't
 * worked for a while, and (if switched on in Settings) a row of favourite people as big round
 * photos along the bottom, where the thumb reaches. Your #1 sits on the right, or on the left with
 * the Left hand choice. Everyone keeps their normal place in the chat list too.
 */
class TopCards(
    private val activity: Activity,
    private val top: LinearLayout,
    private val bottom: FrameLayout,
    private val list: RecyclerView,
    private val fab: View,
) {
    private val ui = PillUi(activity)
    private var lastChats: List<Conversation> = emptyList()

    /** "Unread only": the chat list shows just the chats with unread texts. The app opens on the one last chosen. */
    var unreadOnly = activity.config.chatListUnreadOnly
        private set
    var onFilterChanged: (() -> Unit)? = null

    /** An emoji tag picked above the chats (🎨 Customize): the list shows just the chats with it. Null: all. */
    var emojiFilter: String? = null
        private set
    private val rowLooks by lazy { RowLooks(activity) }
    private var bottomInset = 0

    /** Room at the end of the chat list, so the last chat never hides behind the favourites. */
    private var listRoom = 0
    private val room = object : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val last = (parent.adapter?.itemCount ?: 0) - 1
            if (parent.getChildAdapterPosition(view) == last) outRect.bottom = listRoom
        }
    }

    init {
        list.addItemDecoration(room)
        ViewCompat.setOnApplyWindowInsetsListener(bottom) { view, insets ->
            bottomInset = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.setPadding(0, 0, 0, bottomInset)
            view.post { makeRoom() }
            insets
        }
    }

    private var isSearching = false

    /** While searching, the favourites step aside so they don't cover the results. */
    fun searching(on: Boolean) {
        if (on == isSearching) return
        isSearching = on
        bottom.beVisibleIf(!on && bottom.childCount > 0)
        bottom.post { makeRoom() }
    }

    /** The chat list changed (a chat moved, came or went): give the room to whichever is last now. */
    fun listChanged() {
        list.invalidateItemDecorations()
    }

    /** [chats] is the chat list as shown, pinned chats first. */
    fun show(chats: List<Conversation>) {
        lastChats = chats
        top.removeAllViews()
        missedTextsWarning()
        backupReminder()
        unreadPills(chats)
        emojiPills(chats)
        top.beVisibleIf(top.childCount > 0)

        bottom.removeAllViews()
        if (activity.config.showFavourites) favourites(chats)
        bottom.beVisibleIf(bottom.childCount > 0 && !isSearching)
        bottom.post { makeRoom() }
    }

    /** Lifts the new-text button above the favourites and leaves room under the last chat. */
    private fun makeRoom() {
        // in case the screen never handed the insets over, ask for them directly
        if (bottomInset == 0) {
            val inset = ViewCompat.getRootWindowInsets(bottom)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            if (inset > 0) {
                bottomInset = inset
                bottom.setPadding(0, 0, 0, inset)
                bottom.post { makeRoom() }
                return
            }
        }
        val height = if (bottom.visibility == View.VISIBLE) bottom.height - bottomInset else 0
        fab.translationY = -height.toFloat()
        if (listRoom != height) {
            listRoom = height
            list.invalidateItemDecorations()
        }
    }

    /** Two pills above the chats: All chats, or Unread only (with how many). */
    private fun unreadPills(chats: List<Conversation>) {
        if (chats.isEmpty()) return
        val unread = chats.count { !it.read }
        val unreadLabel = if (unread > 0) activity.getString(R.string.unread_only_count, unread) else activity.getString(R.string.unread_only)
        ui.choices(top, listOf(activity.getString(R.string.all_chats), unreadLabel), if (unreadOnly) 1 else 0) {
            val on = it == 1
            if (on == unreadOnly) return@choices
            unreadOnly = on
            activity.config.chatListUnreadOnly = on
            show(lastChats)
            onFilterChanged?.invoke()
            list.scrollToPosition(0)
        }
    }

    /** A pill for each emoji tag the chats have: tap one to see just those chats, tap it again for all. */
    private fun emojiPills(chats: List<Conversation>) {
        val looks = rowLooks.all()
        val emojis = chats.mapNotNull { looks[it.threadId]?.emoji }.distinct()
        if (emojiFilter != null && emojiFilter !in emojis) {
            // no chat has that emoji any more: back to all chats
            emojiFilter = null
            top.post { onFilterChanged?.invoke() }
        }
        if (emojis.isEmpty()) return
        ui.choices(top, emojis, emojis.indexOf(emojiFilter)) { index ->
            val picked = emojis[index]
            emojiFilter = if (picked == emojiFilter) null else picked
            show(lastChats)
            onFilterChanged?.invoke()
            list.scrollToPosition(0)
        }
    }

    /** A card at the very top when new texts could be missed, with a button to fix it. */
    private fun missedTextsWarning() {
        val problem = MissedTexts.firstProblem(activity) ?: return
        val (title, detail, fix) = when (problem) {
            MissedTexts.Problem.NOT_TEXTING_APP -> Triple(R.string.missed_not_texting_title, R.string.missed_not_texting_detail, R.string.missed_not_texting_fix)
            MissedTexts.Problem.NOTIFICATIONS_OFF -> Triple(R.string.missed_notifications_title, R.string.missed_notifications_detail, R.string.missed_notifications_fix)
            MissedTexts.Problem.BATTERY_RESTRICTED -> Triple(R.string.missed_restricted_title, R.string.missed_restricted_detail, R.string.missed_fix_settings)
            MissedTexts.Problem.BATTERY_OPTIMIZED -> Triple(R.string.missed_optimized_title, R.string.missed_optimized_detail, R.string.missed_optimized_fix)
        }
        val card = ui.card(top)
        ui.row(card, activity.getString(title), activity.getString(detail), arrow = false)
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val gap = dp(GAP_DP)
        // only the gentle battery tip can be put off; the others mean texts are being missed now
        if (problem == MissedTexts.Problem.BATTERY_OPTIMIZED) {
            val later = ui.bigPill(activity.getString(R.string.missed_not_now), filled = false).apply {
                setOnClickListener {
                    MissedTexts.snooze(activity)
                    show(lastChats)
                }
            }
            buttons.addView(later, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = gap })
        }
        buttons.addView(ui.bigPill(activity.getString(fix), filled = true).apply {
            setOnClickListener { MissedTexts.fix(activity, problem) }
        })
        card.addView(buttons)
    }

    private fun backupReminder() {
        val backup = AutoBackup(activity)
        val message = backup.reminder() ?: return
        val card = ui.card(top)
        ui.row(card, activity.getString(R.string.backup_reminder_title), message, arrow = false)
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val later = ui.bigPill(activity.getString(R.string.backup_reminder_later), filled = false).apply {
            setOnClickListener {
                backup.snoozeReminder()
                show(lastChats)
            }
        }
        val now = ui.bigPill(activity.getString(R.string.backup_reminder_go), filled = true).apply {
            setOnClickListener { activity.startActivity(Intent(activity, AutoBackupActivity::class.java)) }
        }
        val gap = dp(GAP_DP)
        buttons.addView(later, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = gap })
        buttons.addView(now)
        card.addView(buttons)
    }

    private fun favourites(chats: List<Conversation>) {
        // pinned chats first, then the people you've texted most recently; one person each, no groups.
        // Besides pinned chats, only people with a name (a contact or a nickname), not bare numbers or shops' codes
        val pinned = activity.config.pinnedConversations
        val people = chats.filter { !it.isGroupConversation && (it.title != it.phoneNumber || it.threadId.toString() in pinned) }.take(MAX_FAVOURITES)
        if (people.isEmpty()) return
        val size = dp(PHOTO_DP)
        // right hand: #1 on the right, then leftwards; left hand: #1 on the left
        val direction = if (activity.config.favouritesLeftHand) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = direction
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            val pad = dp(ROW_PAD_DP)
            setPaddingRelative(pad, pad / 2, pad, pad / 2)
        }
        val helper = SimpleContactsHelper(activity)
        people.forEachIndexed { index, chat ->
            // the first name, without Dr., Mr. and the like
            val firstName = GroupNames.firstName(chat.title).ifEmpty { chat.title }
            val person = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                val pad = dp(PERSON_PAD_DP)
                setPadding(pad, pad, pad, pad)
                contentDescription = activity.getString(R.string.favourite_open, chat.title)
                setOnClickListener {
                    activity.startActivity(
                        Intent(activity, ThreadActivity::class.java)
                            .putExtra(THREAD_ID, chat.threadId)
                            .putExtra(THREAD_TITLE, chat.title)
                    )
                }
            }
            val photo = ImageView(activity)
            helper.loadContactImage(chat.photoUri, photo, chat.title)
            person.addView(photo, LinearLayout.LayoutParams(size, size))
            person.addView(TextView(activity).apply {
                text = firstName
                setTextColor(activity.getProperTextColor())
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                maxWidth = size + dp(NAME_EXTRA_DP)
            })
            row.addView(person)
        }
        val scroller = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            layoutDirection = direction
            addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bottom.background = GradientDrawable().apply {
            setColor(activity.getProperBackgroundColor())
            val radius = dp(CORNER_DP).toFloat()
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        bottom.addView(scroller, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // start at your #1, whichever side that is
        scroller.post { scroller.fullScroll(if (direction == View.LAYOUT_DIRECTION_RTL) View.FOCUS_RIGHT else View.FOCUS_LEFT) }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    companion object {
        private const val MAX_FAVOURITES = 8
        private const val PHOTO_DP = 56
        private const val PERSON_PAD_DP = 6
        private const val ROW_PAD_DP = 8
        private const val NAME_EXTRA_DP = 12
        private const val GAP_DP = 8
        private const val CORNER_DP = 24
    }
}
