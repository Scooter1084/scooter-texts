package com.scooter1084.texts.activities

import android.app.Activity
import android.content.Intent
import android.text.TextUtils
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.SimpleContactsHelper
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.helpers.AutoBackup
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.models.Conversation

/**
 * The cards above the chat list: a friendly backup reminder when backups haven't worked for a
 * while, and (if switched on in Settings) a row of favourite people as big round photos.
 */
class TopCards(private val activity: Activity, private val holder: LinearLayout) {
    private val ui = PillUi(activity)

    /** [chats] is the chat list as shown, pinned chats first. */
    fun show(chats: List<Conversation>) {
        lastChats = chats
        holder.removeAllViews()
        backupReminder()
        if (activity.config.showFavourites) favourites(chats)
        holder.beVisibleIf(holder.childCount > 0)
    }

    private fun backupReminder() {
        val backup = AutoBackup(activity)
        val message = backup.reminder() ?: return
        val card = ui.card(holder)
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
        val gap = (GAP_DP * activity.resources.displayMetrics.density).toInt()
        buttons.addView(later, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = gap })
        buttons.addView(now)
        card.addView(buttons)
    }

    private var lastChats: List<Conversation> = emptyList()

    private fun favourites(chats: List<Conversation>) {
        // pinned chats first, then the people you've texted most recently; one person each, no groups
        val people = chats.filter { !it.isGroupConversation }.take(MAX_FAVOURITES)
        if (people.isEmpty()) return
        val density = activity.resources.displayMetrics.density
        val size = (PHOTO_DP * density).toInt()
        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val helper = SimpleContactsHelper(activity)
        people.forEach { chat ->
            val firstName = chat.title.trim().split(" ").firstOrNull().orEmpty().ifEmpty { chat.title }
            val person = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val pad = (PERSON_PAD_DP * density).toInt()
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
                maxWidth = size + (NAME_EXTRA_DP * density).toInt()
            })
            row.addView(person)
        }
        val scroller = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        holder.addView(scroller)
    }

    companion object {
        private const val MAX_FAVOURITES = 6
        private const val PHOTO_DP = 60
        private const val PERSON_PAD_DP = 6
        private const val NAME_EXTRA_DP = 12
        private const val GAP_DP = 8
    }
}
