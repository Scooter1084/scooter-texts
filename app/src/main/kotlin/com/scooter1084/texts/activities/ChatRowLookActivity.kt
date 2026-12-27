package com.scooter1084.texts.activities

import android.content.DialogInterface.BUTTON_POSITIVE
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.FontHelper
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ItemConversationBinding
import com.scooter1084.texts.dialogs.RenameConversationDialog
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.chatLooks
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.renameConversation
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.helpers.ChatLock
import com.scooter1084.texts.helpers.MessagingCache
import com.scooter1084.texts.helpers.Nicknames
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.RowColors
import com.scooter1084.texts.helpers.RowLook
import com.scooter1084.texts.helpers.RowLookPainter
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.RowPatterns
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.models.Conversation
import com.scooter1084.texts.watch.WatchLink

/**
 * Customize one chat in the chat list (press and hold it, then 🎨 Customize): its own color or a fade of two, a
 * pattern, a picture behind the words, an emoji by the name, the name's style, a ring around the round picture and
 * a bigger card. Each change shows at once in the preview (the real row), and in the list when you go back.
 * It also leads to the chat's nickname, sound and buzz, and Chat look; and a look can be copied to other chats.
 * Back to normal takes it all off.
 */
class ChatRowLookActivity : PillScreenActivity() {
    override val screenTitle = R.string.row_look_title

    private var threadId = 0L
    private var chatTitle = ""
    private var conversation: Conversation? = null
    private val looks by lazy { RowLooks(this) }
    private val painter by lazy { RowLookPainter(this) }

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) photoPicked(uri)
    }

    /** The chat menu's nickname and sound sheets, so every place changes the same thing. */
    private val personSheets by lazy {
        ChatPersonSheets(this, threadId = { threadId }, chatTitle = { chatTitle }) { number, name -> saveNickname(number, name) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        threadId = intent.getLongExtra(THREAD_ID, 0L)
        chatTitle = intent.getStringExtra(THREAD_TITLE).orEmpty()
        if (threadId == 0L) {
            finish()
            return
        }
        ensureBackgroundThread {
            val chat = try {
                conversationsDB.getConversationWithThreadId(threadId)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (chat == null || isDestroyed || isFinishing) return@runOnUiThread
                conversation = chat
                chatTitle = chat.title
                build()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (threadId != 0L) build()
    }

    // the sound picker answers here, as it does on the chat screen
    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == ChatPersonSheets.PICK_SOUND_REQUEST && resultCode == RESULT_OK) {
            personSheets.onSoundPicked(resultData)
            build()
        }
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        val look = looks.get(threadId)
        val locked = chatFlags.isLocked(threadId)
        val names = resources.getStringArray(R.array.row_look_color_names).toList()
        val usual = getString(R.string.row_look_usual)

        val previewCard = ui.card(holder, getString(R.string.row_look_preview))
        previewCard.addView(preview(look, locked), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // its own color, and a second one to fade into
        val colors = ui.card(holder, getString(R.string.row_look_color))
        ui.swatches(
            colors, RowColors.CHOICES, names, look.color, getString(R.string.row_look_more_colors),
            onPick = { color -> save { it.copy(color = color) } },
            onMore = { pickAnyColor(look.color) { color -> save { it.copy(color = color) } } },
        )
        if (look.color != null) {
            ui.button(colors, getString(R.string.row_look_no_color)) { save { it.copy(color = null, color2 = null) } }
            ui.caption(colors, getString(R.string.row_look_fade))
            ui.swatches(
                colors, RowColors.CHOICES, names, look.color2, getString(R.string.row_look_more_colors),
                onPick = { color -> save { it.copy(color2 = color) } },
                onMore = { pickAnyColor(look.color2 ?: look.color) { color -> save { it.copy(color2 = color) } } },
            )
            if (look.color2 != null) ui.button(colors, getString(R.string.row_look_no_fade)) { save { it.copy(color2 = null) } }
        }

        // a pattern over it
        val patterns = ui.card(holder, getString(R.string.row_look_pattern))
        val patternNames = listOf(
            getString(R.string.row_look_pattern_none),
            getString(R.string.row_look_dots),
            getString(R.string.row_look_stripes),
            getString(R.string.row_look_hearts),
            getString(R.string.row_look_stars),
        )
        ui.choices(patterns, patternNames, RowPatterns.ALL.indexOf(look.pattern) + 1) { index ->
            save { it.copy(pattern = RowPatterns.ALL.getOrNull(index - 1)) }
        }

        // a picture behind the words
        val picture = ui.card(holder, getString(R.string.row_look_picture))
        ui.note(picture, getString(if (locked) R.string.row_look_picture_locked else R.string.row_look_picture_note))
        ui.button(picture, getString(if (look.picture == null) R.string.row_look_pick_photo else R.string.row_look_change_photo)) {
            pickPhoto.launch("image/*")
        }
        if (look.picture != null) {
            if (look.source != null) {
                ui.caption(picture, getString(R.string.row_look_which_part))
                val parts = listOf(
                    R.string.row_look_part_top, R.string.row_look_part_higher, R.string.row_look_part_middle,
                    R.string.row_look_part_lower, R.string.row_look_part_bottom,
                ).map { getString(it) }
                val focus = look.focus ?: RowLooks.DEFAULT_FOCUS
                val nearest = FOCUSES.indices.minByOrNull { kotlin.math.abs(FOCUSES[it] - focus) } ?: 1
                ui.choices(picture, parts, nearest) { index -> moveStrip(FOCUSES[index]) }
            }
            ui.caption(picture, getString(R.string.row_look_how_dark))
            val darkness = listOf(R.string.row_look_dark_lighter, R.string.row_look_dark_medium, R.string.row_look_dark_darker).map { getString(it) }
            val dim = look.dim ?: RowLooks.DEFAULT_DIM
            ui.choices(picture, darkness, DIMS.indexOf(dim).let { if (it < 0) 1 else it }) { index ->
                save { it.copy(dim = DIMS[index]) }
            }
            ui.button(picture, getString(R.string.row_look_remove_photo)) { save { it.copy(picture = null, source = null, focus = null, dim = null) } }
        }

        // an emoji by the name
        val tags = ui.card(holder, getString(R.string.row_look_emoji))
        val options = RowLooks.EMOJI + getString(R.string.row_look_type_emoji)
        val chosen = RowLooks.EMOJI.indexOf(look.emoji).let { if (it < 0 && look.emoji != null) RowLooks.EMOJI.size else it }
        ui.choices(tags, options, chosen) { index ->
            if (index < RowLooks.EMOJI.size) save { it.copy(emoji = RowLooks.EMOJI[index]) } else askEmoji(look.emoji.orEmpty())
        }
        if (look.emoji != null) ui.button(tags, getString(R.string.row_look_no_emoji)) { save { it.copy(emoji = null) } }

        // the name's style
        val name = ui.card(holder, getString(R.string.row_look_name))
        ui.caption(name, getString(R.string.row_look_name_size))
        ui.choices(name, listOf(usual, getString(R.string.row_look_bigger)), if (look.nameBig) 1 else 0) { index ->
            save { it.copy(nameBig = index == 1) }
        }
        ui.caption(name, getString(R.string.row_look_bold))
        ui.choices(name, listOf(usual, getString(R.string.row_look_bold_on)), if (look.nameBold) 1 else 0) { index ->
            save { it.copy(nameBold = index == 1) }
        }
        ui.caption(name, getString(R.string.row_look_font))
        val fontNames = listOf(usual) + listOf(
            R.string.row_look_font_classic, R.string.row_look_font_typewriter, R.string.row_look_font_handwriting,
            R.string.row_look_font_casual, R.string.row_look_font_narrow,
        ).map { getString(it) }
        ui.choices(name, fontNames, RowLookPainter.FONTS.indexOf(look.nameFont) + 1) { index ->
            save { it.copy(nameFont = RowLookPainter.FONTS.getOrNull(index - 1)) }
        }

        // a ring around the round picture
        val ring = ui.card(holder, getString(R.string.row_look_ring))
        ui.swatches(
            ring, RowColors.CHOICES, names, look.ringColor, getString(R.string.row_look_more_colors),
            onPick = { color -> save { it.copy(ringColor = color) } },
            onMore = { pickAnyColor(look.ringColor ?: look.color) { color -> save { it.copy(ringColor = color) } } },
        )
        if (look.ringColor != null) ui.button(ring, getString(R.string.row_look_no_ring)) { save { it.copy(ringColor = null) } }

        // the row's size
        val size = ui.card(holder, getString(R.string.row_look_size))
        ui.choices(size, listOf(usual, getString(R.string.row_look_big_card)), if (look.big) 1 else 0) { index ->
            save { it.copy(big = index == 1) }
        }

        // the chat's nickname, sound and buzz, and Chat look: the same as in the chat's menu
        val more = ui.card(holder, getString(R.string.row_look_more))
        val chat = conversation
        if (chat != null) {
            if (!chat.isGroupConversation && chat.phoneNumber.isNotBlank()) {
                ui.row(more, getString(R.string.chat_nickname_title), value = chat.title) {
                    personSheets.askNickname(chat.phoneNumber, suggested = chat.title.takeIf { chat.usesCustomTitle })
                }
            } else {
                ui.row(more, getString(R.string.conversation_name), value = chat.title) { renameGroup(chat) }
            }
        }
        ui.row(more, getString(R.string.row_look_sound)) { personSheets.pickSound { build() } }
        ui.row(more, getString(R.string.row_look_round_picture_row), getString(R.string.row_look_round_picture_detail)) { openChatLook() }

        if (!look.isEmpty()) {
            ui.button(holder, getString(R.string.row_look_copy)) { copyLook() }
            ui.button(holder, getString(R.string.row_look_back_to_normal)) { save { RowLook() } }
        }
    }

    /** Saves a change to this chat's look and shows it. */
    private fun save(change: (RowLook) -> RowLook) {
        looks.update(threadId, change)
        build()
    }

    private fun pickAnyColor(start: Int?, onPicked: (Int) -> Unit) {
        ColorPickerDialog(this, (start ?: getProperPrimaryColor()) or OPAQUE) { wasPositivePressed, color ->
            if (wasPositivePressed) onPicked(color or OPAQUE)
        }
    }

    private fun photoPicked(uri: Uri) {
        val chat = threadId
        ensureBackgroundThread {
            // saved even if this screen closes meanwhile, so the picture is never left unused
            val withPicture = looks.savePicture(chat, uri, looks.get(chat))
            // only the new picture goes in: anything else changed meanwhile stays
            if (withPicture != null) {
                looks.update(chat) { it.copy(picture = withPicture.picture, source = withPicture.source, focus = withPicture.focus) }
            }
            runOnUiThread {
                if (withPicture == null) toast(R.string.row_look_photo_failed)
                if (!isDestroyed && !isFinishing) build()
            }
        }
    }

    /** Shows another part of the photo (cut again from the kept copy). */
    private fun moveStrip(focus: Float) {
        val chat = threadId
        ensureBackgroundThread {
            val moved = looks.moveStrip(chat, looks.get(chat), focus)
            if (moved != null) {
                looks.update(chat) { now ->
                    if (now.source != null && now.source == moved.source) {
                        now.copy(picture = moved.picture, focus = moved.focus)
                    } else {
                        // the photo was changed or taken off meanwhile: this strip is not wanted
                        looks.discard(moved.picture)
                        null
                    }
                }
            }
            runOnUiThread { if (!isDestroyed && !isFinishing) build() }
        }
    }

    /** Chat look shows the chat's own background: a locked chat asks first, as opening it would. */
    private fun openChatLook() {
        val open = { startActivity(Intent(this, ChatLookActivity::class.java).putExtra(THREAD_ID, threadId)) }
        if (chatFlags.isLocked(threadId) && !ChatLock.wasJustUnlocked(threadId)) {
            ChatLock.ask(this, getString(R.string.unlock_chat_title)) { unlocked ->
                if (unlocked) {
                    ChatLock.markUnlocked(threadId)
                    open()
                }
            }
        } else {
            open()
        }
    }

    /** Gives other chats this same look, picked from a list (their old looks are replaced). */
    private fun copyLook() {
        // a locked chat's picture only leaves it after unlocking, as opening the chat would need
        if (chatFlags.isLocked(threadId) && !ChatLock.wasJustUnlocked(threadId)) {
            ChatLock.ask(this, getString(R.string.unlock_chat_title)) { unlocked ->
                if (unlocked) {
                    ChatLock.markUnlocked(threadId)
                    copyLook()
                }
            }
            return
        }
        ensureBackgroundThread {
            val hidden = chatFlags.hiddenThreads
            val chats = try {
                conversationsDB.getNonArchived().filter { it.threadId != threadId && it.threadId !in hidden }.sortedByDescending { it.date }
            } catch (_: Exception) {
                emptyList()
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (chats.isEmpty()) {
                    toast(R.string.row_look_no_other_chats)
                    return@runOnUiThread
                }
                val picked = BooleanArray(chats.size)
                getAlertDialogBuilder()
                    .setTitle(R.string.row_look_copy_title)
                    .setMultiChoiceItems(chats.map { it.title }.toTypedArray(), picked) { _, which, isChecked -> picked[which] = isChecked }
                    .setPositiveButton(R.string.row_look_copy_do) { _, _ ->
                        val targets = chats.filterIndexed { index, _ -> picked[index] }.map { it.threadId }
                        if (targets.isNotEmpty()) {
                            ensureBackgroundThread {
                                looks.copyTo(threadId, targets)
                                runOnUiThread { toast(resources.getQuantityString(R.plurals.row_look_copied, targets.size, targets.size)) }
                            }
                        }
                    }
                    .setNegativeButton(org.fossify.commons.R.string.cancel, null)
                    .show()
            }
        }
    }

    /** Saves a one-person chat's nickname (the name its notifications use too), as the chat menu does. */
    private fun saveNickname(number: String, name: String?) {
        Nicknames(applicationContext).set(number, name)
        ensureBackgroundThread {
            getConversations(threadId).firstOrNull()?.let { insertOrUpdateConversation(it, cachedConv = null) }
            val renamed = conversationsDB.getConversationWithThreadId(threadId)
            try {
                shortcutHelper.createOrUpdateShortcut(threadId)
            } catch (_: Exception) {
                // the next text from this chat makes the shortcut again
            }
            refreshConversations()
            WatchLink.unreadChanged(applicationContext)
            runOnUiThread {
                if (renamed != null) {
                    conversation = renamed
                    chatTitle = renamed.title
                }
                if (!isDestroyed && !isFinishing) build()
            }
        }
        toast(if (name.isNullOrBlank()) R.string.nickname_removed else R.string.nickname_saved)
    }

    private fun renameGroup(chat: Conversation) {
        RenameConversationDialog(this, chat) { title ->
            ensureBackgroundThread {
                val renamed = renameConversation(chat, newTitle = title)
                refreshConversations()
                WatchLink.unreadChanged(applicationContext)
                runOnUiThread {
                    conversation = renamed
                    chatTitle = renamed.title
                    if (!isDestroyed && !isFinishing) build()
                }
            }
        }
    }

    /** "Type your own": any emoji (or two). */
    private fun askEmoji(start: String) {
        val input = AppCompatEditText(this).apply {
            setSingleLine()
            hint = getString(R.string.row_look_type_emoji_hint)
            setText(start)
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val box = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(box, this, R.string.row_look_emoji) { dialog ->
                    dialog.showKeyboard(input)
                    dialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        val typed = input.text?.toString()?.trim().orEmpty().let { text ->
                            // an emoji or two (one emoji can be several characters, so count whole ones)
                            if (text.codePointCount(0, text.length) <= MOST_EMOJI_CODE_POINTS) text
                            else text.substring(0, text.offsetByCodePoints(0, MOST_EMOJI_CODE_POINTS))
                        }
                        dialog.dismiss()
                        save { it.copy(emoji = typed.ifBlank { null }) }
                    }
                }
            }
    }

    /** The chat's real row, painted the way the list will show it. */
    private fun preview(look: RowLook, locked: Boolean): ViewGroup {
        val row = ItemConversationBinding.inflate(layoutInflater)
        val title = chatTitle.ifBlank { getString(R.string.row_look_title) }
        row.conversationAddress.text = (look.emoji?.let { "$it  " } ?: "") + title
        row.conversationBodyShort.text = getString(if (locked) R.string.locked_chat else R.string.row_look_preview_words)
        row.conversationDate.text = System.currentTimeMillis().formatDateOrTime(context = this, hideTimeOnOtherDays = true, showCurrentYear = false)
        row.draftIndicator.beGone()
        row.pinIndicator.beGone()
        row.unreadCountBadge.beGone()
        row.root.isClickable = false
        row.root.isFocusable = false

        val background = getProperBackgroundColor()
        val primary = getProperPrimaryColor()
        val picture = if (locked) null else looks.bitmap(look)
        painter.paint(
            row, look, picture, unread = false, background = background, usualText = getProperTextColor(), primary = primary,
            fontSize = getTextSize(), typeface = FontHelper.getTypeface(this), style = android.graphics.Typeface.NORMAL,
        ) {
            GradientDrawable().apply {
                cornerRadius = CORNER_DP * resources.displayMetrics.density
                setColor(RowColors.mix(background, primary, PLAIN_TINT))
            }
        }

        val chat = conversation
        val placeholder = if (chat?.isGroupConversation == true) {
            SimpleContactsHelper(this).getColoredGroupIcon(title)
        } else {
            BitmapDrawable(resources, MessagingCache.letterIcon(this, title))
        }
        SimpleContactsHelper(this).loadContactImage(
            path = chatLooks.chatPhotoFor(threadId)?.absolutePath ?: chat?.photoUri.orEmpty(),
            imageView = row.conversationImage,
            placeholderName = title,
            placeholderImage = placeholder,
        )
        return row.root
    }

    companion object {
        private const val OPAQUE = 0xFF000000.toInt()
        private const val MOST_EMOJI_CODE_POINTS = 16
        private const val CORNER_DP = 22f
        private const val PLAIN_TINT = 0.14f

        /** Top, higher, middle, lower, bottom. */
        private val FOCUSES = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

        /** Lighter, medium (the usual), darker: how dark the picture gets, out of 255. */
        private val DIMS = listOf(0x80, RowLooks.DEFAULT_DIM, 0xB0)
    }
}
