package com.scooter1084.texts.activities

import android.content.DialogInterface.BUTTON_POSITIVE
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.graphics.drawable.IconCompat
import com.bumptech.glide.Glide
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.isRTLLayout
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.RadioItem
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityChatLookBinding
import com.scooter1084.texts.databinding.ItemChatLookHeadingBinding
import com.scooter1084.texts.databinding.ItemChatLookRowBinding
import com.scooter1084.texts.databinding.ItemChatLookSliderBinding
import com.scooter1084.texts.dialogs.RenameConversationDialog
import com.scooter1084.texts.extensions.chatLooks
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.launchChatLook
import com.scooter1084.texts.extensions.renameConversation
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.helpers.ChatLook
import com.scooter1084.texts.helpers.NotificationLook
import com.scooter1084.texts.helpers.NotificationLooks
import com.scooter1084.texts.helpers.SavedChatLook
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.models.Conversation

/**
 * Where the look of a chat is changed: bubble colours and shape, background, text, nickname and picture.
 * Opened for one chat it edits only that chat; opened with thread id 0 it edits the look for all chats.
 * Every change is saved straight away and shown in the two sample bubbles at the top.
 */
class ChatLookActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityChatLookBinding::inflate)

    private var threadId = 0L
    private var conversation: Conversation? = null
    private var pendingPicture = PICTURE_BACKGROUND
    private val notificationLooks by lazy { NotificationLooks(applicationContext) }

    private val pickPicture = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pictureChosen(uri)
    }

    private val isForAllChats get() = threadId == 0L

    /** Only what was changed here (for this chat, or for all chats). */
    private var ownLook: ChatLook
        get() = if (isForAllChats) chatLooks.defaultLook else chatLooks.lookFor(threadId)
        set(value) {
            if (isForAllChats) chatLooks.defaultLook = value else chatLooks.setLookFor(threadId, value)
        }

    /** What is actually shown: this chat's changes on top of the look for all chats. */
    private val shownLook: ChatLook
        get() = if (isForAllChats) ownLook else ownLook.over(chatLooks.defaultLook)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        setupEdgeToEdge(padBottomSystem = listOf(binding.chatLookNestedScrollview))
        setupMaterialScrollListener(
            scrollingView = binding.chatLookNestedScrollview,
            topAppBar = binding.chatLookAppbar,
        )

        threadId = intent.getLongExtra(THREAD_ID, 0L)
        pendingPicture = savedInstanceState?.getInt(STATE_PENDING_PICTURE, PICTURE_BACKGROUND) ?: PICTURE_BACKGROUND
        binding.chatLookToolbar.title = getString(if (isForAllChats) R.string.chat_look_all_chats else R.string.chat_look)
        binding.chatLookScope.setText(if (isForAllChats) R.string.chat_look_scope_all else R.string.chat_look_scope_this)

        if (!isForAllChats) {
            ensureBackgroundThread {
                val found = conversationsDB.getConversationWithThreadId(threadId)
                runOnUiThread {
                    conversation = found
                    buildRows()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.chatLookAppbar, NavigationIcon.Arrow)
        buildRows()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PENDING_PICTURE, pendingPicture)
    }

    private fun save(look: ChatLook, rebuildRows: Boolean = true) {
        ownLook = look
        if (rebuildRows) buildRows() else showPreview()
    }

    // ------------------------------------------------------------------ the sample bubbles

    private fun showPreview() {
        val look = chatLooks.resolve(shownLook)
        val isRtl = isRTLLayout
        binding.chatLookPreviewBackground.apply {
            val photo = look.backgroundPhoto
            if (photo != null) {
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(Color.argb(look.photoDim * MAX_ALPHA / PERCENT, 0, 0, 0))
                if (!isDestroyed && !isFinishing) {
                    Glide.with(this@ChatLookActivity).load(photo).centerCrop().into(this)
                }
            } else {
                clearColorFilter()
                setImageDrawable(null)
                setBackgroundColor(look.backgroundColor ?: getProperBackgroundColor())
            }
        }

        fun style(bubble: TextView, isReceived: Boolean) = bubble.apply {
            background = look.bubble(isReceived = isReceived, isRtl = isRtl)
            setPadding(look.paddingPx, look.paddingPx, look.paddingPx, look.paddingPx)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, look.textSizePx)
            setTextColor(if (isReceived) look.receivedTextColor else look.sentTextColor)
            typeface = look.typeface
        }
        style(binding.chatLookPreviewReceived, isReceived = true)
        style(binding.chatLookPreviewSent, isReceived = false)
    }

    // ------------------------------------------------------------------ the list of settings

    private fun buildRows() {
        val own = ownLook
        val shown = shownLook
        val resolved = chatLooks.resolve(shown)
        binding.chatLookRows.removeAllViews()

        heading(R.string.chat_look_bubbles)
        colorRow(R.string.sent_bubble_color, resolved.sentColor) { save(ownLook.copy(sentColor = it)) }
        colorRow(R.string.received_bubble_color, resolved.receivedColor) { save(ownLook.copy(receivedColor = it)) }
        slider(
            label = R.string.bubble_roundness,
            min = ChatLook.MIN_CORNER_DP,
            max = ChatLook.MAX_CORNER_DP,
            value = shown.cornerDp ?: ChatLook.DEFAULT_CORNER_DP,
        ) { save(ownLook.copy(cornerDp = it), rebuildRows = false) }
        slider(
            label = R.string.bubble_size,
            min = ChatLook.MIN_PADDING_DP,
            max = ChatLook.MAX_PADDING_DP,
            value = shown.paddingDp ?: ChatLook.DEFAULT_PADDING_DP,
        ) { save(ownLook.copy(paddingDp = it), rebuildRows = false) }

        heading(R.string.chat_look_background)
        colorRow(R.string.chat_background_color, resolved.backgroundColor ?: getProperBackgroundColor()) {
            save(ownLook.copy(backgroundColor = it))
        }
        if (own.backgroundColor != null) {
            row(getString(R.string.remove_background_color)) { save(ownLook.copy(backgroundColor = null)) }
        }
        row(getString(R.string.chat_background_photo)) { choosePicture(PICTURE_BACKGROUND) }
        if (own.backgroundPhoto != null) {
            row(getString(R.string.remove_background_photo)) { save(ownLook.copy(backgroundPhoto = null)) }
        }
        if (resolved.backgroundPhoto != null) {
            slider(
                label = R.string.photo_darkness,
                min = 0,
                max = ChatLook.MAX_PHOTO_DIM,
                value = shown.photoDim ?: ChatLook.DEFAULT_PHOTO_DIM,
            ) { save(ownLook.copy(photoDim = it), rebuildRows = false) }
        }

        heading(R.string.chat_look_text)
        slider(
            label = R.string.chat_text_size,
            min = ChatLook.MIN_TEXT_SCALE,
            max = ChatLook.MAX_TEXT_SCALE,
            value = shown.textScale ?: ChatLook.DEFAULT_TEXT_SCALE,
        ) { save(ownLook.copy(textScale = it), rebuildRows = false) }
        val fontNames = mapOf(
            ChatLook.FONT_APP to R.string.chat_font_app,
            ChatLook.FONT_SANS to R.string.chat_font_plain,
            ChatLook.FONT_SERIF to R.string.chat_font_serif,
            ChatLook.FONT_MONO to R.string.chat_font_typewriter,
        )
        val currentFont = shown.font ?: ChatLook.FONT_APP
        row(getString(R.string.chat_font, getString(fontNames.getValue(currentFont)))) {
            val items = ArrayList(fontNames.map { RadioItem(it.key, getString(it.value)) })
            RadioGroupDialog(this, items, currentFont) { save(ownLook.copy(font = it as Int)) }
        }

        val chat = conversation
        if (!isForAllChats && chat != null) {
            heading(R.string.chat_look_this_chat)
            row(getString(R.string.chat_nickname, chat.title)) { renameChat(chat) }
            row(getString(R.string.chat_picture)) { choosePicture(PICTURE_CHAT) }
            if (own.chatPhoto != null) {
                row(getString(R.string.remove_chat_picture)) { save(ownLook.copy(chatPhoto = null)) }
            }
        }

        buildNotificationRows(chat?.title.orEmpty(), own.chatPhoto != null)

        heading(R.string.chat_look_saved_looks)
        row(getString(R.string.save_this_look)) { askLookName() }
        val saved = chatLooks.savedLooks
        if (saved.isNotEmpty()) {
            row(getString(R.string.use_saved_look)) {
                pickSavedLook(saved) { save(it.look.copy(chatPhoto = ownLook.chatPhoto)) }
            }
            row(getString(R.string.delete_saved_look)) {
                pickSavedLook(saved) { removed ->
                    chatLooks.savedLooks = chatLooks.savedLooks.filter { it.name != removed.name }
                    buildRows()
                }
            }
        }
        if (isForAllChats) {
            if (!own.isEmpty()) row(getString(R.string.reset_chat_look_all)) { save(ChatLook()) }
        } else {
            if (!own.copy(chatPhoto = null).isEmpty()) {
                row(getString(R.string.reset_chat_look_this)) { save(ChatLook(chatPhoto = ownLook.chatPhoto)) }
            }
            row(getString(R.string.change_look_for_all_chats)) { launchChatLook(0L) }
        }

        updateTextColors(binding.chatLookHolder)
        val primaryColor = getProperPrimaryColor()
        for (index in 0 until binding.chatLookRows.childCount) {
            val child = binding.chatLookRows.getChildAt(index)
            if (child.id == R.id.chat_look_heading) (child as TextView).setTextColor(primaryColor)
        }
        showPreview()
    }

    // ------------------------------------------------------------------ notifications

    private var ownNotificationLook: NotificationLook
        get() = if (isForAllChats) notificationLooks.defaultLook else notificationLooks.lookFor(threadId)
        set(value) {
            if (isForAllChats) {
                notificationLooks.defaultLook = value
            } else {
                notificationLooks.setLookFor(threadId, value)
                // the chat's shortcut carries the picture Android shows on its notifications
                ensureBackgroundThread {
                    try {
                        shortcutHelper.createOrUpdateShortcut(threadId)
                    } catch (_: Exception) {
                        // the next text from this chat makes the shortcut again
                    }
                }
            }
            buildRows()
        }

    private fun buildNotificationRows(chatName: String, hasChatPicture: Boolean) {
        val own = ownNotificationLook
        val shown = notificationLooks.resolve(threadId)
        heading(R.string.chat_look_notifications)

        val iconNames = linkedMapOf(
            NotificationLook.ICON_APP to R.string.icon_app,
            "heart" to R.string.icon_heart,
            "star" to R.string.icon_star,
            "bell" to R.string.icon_bell,
            "pin" to R.string.icon_pin,
            "person" to R.string.icon_person,
            "people" to R.string.icon_people,
            "phone" to R.string.icon_phone,
            "tag" to R.string.icon_tag,
            NotificationLook.ICON_LETTER to R.string.icon_letter,
        )
        if (hasChatPicture) iconNames[NotificationLook.ICON_PICTURE] = R.string.icon_from_picture
        val iconKeys = iconNames.keys.toList()
        val currentIcon = (shown.icon ?: NotificationLook.ICON_APP).takeIf { it in iconNames } ?: NotificationLook.ICON_APP
        val iconRow = row(getString(R.string.status_bar_icon, getString(iconNames.getValue(currentIcon)))) {
            val items = ArrayList(iconKeys.mapIndexed { index, key -> RadioItem(index, getString(iconNames.getValue(key))) })
            RadioGroupDialog(this, items, iconKeys.indexOf(currentIcon)) {
                val picked = iconKeys[it as Int]
                if (picked == NotificationLook.ICON_LETTER) {
                    val start = shown.letter ?: chatName.take(1)
                    askText(R.string.icon_letter, R.string.icon_letter_hint, start) { letter ->
                        ownNotificationLook = ownNotificationLook.copy(icon = picked, letter = letter)
                    }
                } else {
                    ownNotificationLook = ownNotificationLook.copy(icon = picked)
                }
            }
        }
        // a sample of the icon at the end of the row, drawn in one colour like the status bar does
        val size = (SWATCH_DP * resources.displayMetrics.density).toInt()
        val sample = try {
            (notificationLooks.statusBarIcon(shown, threadId, chatName)
                ?: IconCompat.createWithResource(this, R.drawable.ic_messenger)).loadDrawable(this)
        } catch (_: Exception) {
            null
        }
        sample?.mutate()?.apply {
            setTint(getProperTextColor())
            setBounds(0, 0, size, size)
            iconRow.setCompoundDrawablesRelative(null, null, this, null)
        }

        val pictureNames = linkedMapOf(
            NotificationLook.PICTURE_CONTACT to R.string.picture_contact,
            NotificationLook.PICTURE_EMOJI to R.string.picture_emoji,
        )
        if (hasChatPicture) pictureNames[NotificationLook.PICTURE_CHAT] = R.string.picture_chat
        val pictureKeys = pictureNames.keys.toList()
        val currentPicture = (shown.picture ?: NotificationLook.PICTURE_CONTACT).takeIf { it in pictureNames }
            ?: NotificationLook.PICTURE_CONTACT
        val pictureLabel = if (currentPicture == NotificationLook.PICTURE_EMOJI && shown.emoji != null) {
            shown.emoji
        } else {
            getString(pictureNames.getValue(currentPicture))
        }
        row(getString(R.string.notification_picture, pictureLabel)) {
            val items = ArrayList(pictureKeys.mapIndexed { index, key -> RadioItem(index, getString(pictureNames.getValue(key))) })
            RadioGroupDialog(this, items, pictureKeys.indexOf(currentPicture)) {
                val picked = pictureKeys[it as Int]
                if (picked == NotificationLook.PICTURE_EMOJI) {
                    askText(R.string.picture_emoji, R.string.picture_emoji_hint, shown.emoji.orEmpty()) { emoji ->
                        val startColor = (shown.emojiColor ?: getProperPrimaryColor()) or OPAQUE
                        ColorPickerDialog(this, startColor) { wasPositivePressed, color ->
                            ownNotificationLook = ownNotificationLook.copy(
                                picture = picked,
                                emoji = emoji,
                                emojiColor = if (wasPositivePressed) color else startColor,
                            )
                        }
                    }
                } else {
                    ownNotificationLook = ownNotificationLook.copy(picture = picked)
                }
            }
        }

        val previews = shown.photoPreviews != false
        val previewsLabel = getString(if (previews) R.string.setting_on else R.string.setting_off)
        row(getString(R.string.photos_in_notifications, previewsLabel)) {
            ownNotificationLook = ownNotificationLook.copy(photoPreviews = !previews)
        }

        val hidden = shown.hideOnLockScreen == true
        val hiddenLabel = getString(if (hidden) R.string.setting_on else R.string.setting_off)
        row(getString(R.string.hide_on_lock_screen, hiddenLabel)) {
            ownNotificationLook = ownNotificationLook.copy(hideOnLockScreen = !hidden)
        }

        if (!own.isEmpty()) {
            val reset = if (isForAllChats) R.string.reset_notifications_all else R.string.reset_notifications_this
            row(getString(reset)) { ownNotificationLook = NotificationLook() }
        }
    }

    /** A small dialog that asks for one short piece of text. */
    private fun askText(titleId: Int, hintId: Int, start: String, onText: (String) -> Unit) {
        val input = AppCompatEditText(this).apply {
            setSingleLine()
            hint = getString(hintId)
            setText(start)
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(holder, this, titleId) { alertDialog ->
                    alertDialog.showKeyboard(input)
                    alertDialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        val text = input.text?.toString()?.trim().orEmpty()
                        if (text.isEmpty()) {
                            toast(org.fossify.commons.R.string.empty_name)
                            return@setOnClickListener
                        }
                        alertDialog.dismiss()
                        onText(text)
                    }
                }
            }
    }

    private fun heading(textId: Int) {
        val heading = ItemChatLookHeadingBinding.inflate(layoutInflater, binding.chatLookRows, false)
        heading.root.setText(textId)
        binding.chatLookRows.addView(heading.root)
    }

    private fun row(text: String, onClick: () -> Unit): TextView {
        val row = ItemChatLookRowBinding.inflate(layoutInflater, binding.chatLookRows, false).root
        row.text = text
        row.setOnClickListener { onClick() }
        binding.chatLookRows.addView(row)
        return row
    }

    /** A row with a round sample of the colour at its end. */
    private fun colorRow(textId: Int, color: Int, onPicked: (Int) -> Unit) {
        val row = row(getString(textId)) {
            ColorPickerDialog(this, color or OPAQUE) { wasPositivePressed, newColor ->
                if (wasPositivePressed) onPicked(newColor)
            }
        }
        val size = (SWATCH_DP * resources.displayMetrics.density).toInt()
        val swatch = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), getProperTextColor())
            setBounds(0, 0, size, size)
        }
        row.setCompoundDrawablesRelative(null, null, swatch, null)
    }

    private fun slider(label: Int, min: Int, max: Int, value: Int, onChanged: (Int) -> Unit) {
        val item = ItemChatLookSliderBinding.inflate(layoutInflater, binding.chatLookRows, false)
        item.chatLookSliderLabel.setText(label)
        item.chatLookSlider.apply {
            contentDescription = getString(label)
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChanged(min + progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        binding.chatLookRows.addView(item.root)
    }

    // ------------------------------------------------------------------ pictures

    private fun choosePicture(kind: Int) {
        pendingPicture = kind
        try {
            pickPicture.launch("image/*")
        } catch (_: Exception) {
            toast(R.string.could_not_use_picture)
        }
    }

    private fun pictureChosen(uri: Uri) {
        val kind = pendingPicture
        ensureBackgroundThread {
            val name = chatLooks.importPicture(uri, if (kind == PICTURE_CHAT) "chat" else "background")
            runOnUiThread {
                when {
                    name == null -> toast(R.string.could_not_use_picture)
                    kind == PICTURE_CHAT -> save(ownLook.copy(chatPhoto = name))
                    else -> save(ownLook.copy(backgroundPhoto = name))
                }
            }
        }
    }

    // ------------------------------------------------------------------ nickname and saved looks

    private fun renameChat(chat: Conversation) {
        RenameConversationDialog(this, chat) { title ->
            ensureBackgroundThread {
                val renamed = renameConversation(chat, newTitle = title)
                runOnUiThread {
                    conversation = renamed
                    buildRows()
                }
            }
        }
    }

    private fun askLookName() {
        val input = AppCompatEditText(this).apply {
            setSingleLine()
            hint = getString(R.string.look_name)
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(holder, this, R.string.save_this_look) { alertDialog ->
                    alertDialog.showKeyboard(input)
                    alertDialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        val name = input.text?.toString()?.trim().orEmpty()
                        if (name.isEmpty()) {
                            toast(org.fossify.commons.R.string.empty_name)
                            return@setOnClickListener
                        }
                        // a saved look is about colours, shape and text, never one chat's own picture
                        val look = shownLook.copy(chatPhoto = null)
                        chatLooks.savedLooks = chatLooks.savedLooks.filter { it.name != name } + SavedChatLook(name, look)
                        toast(R.string.look_saved)
                        alertDialog.dismiss()
                        buildRows()
                    }
                }
            }
    }

    private fun pickSavedLook(saved: List<SavedChatLook>, onPicked: (SavedChatLook) -> Unit) {
        val items = ArrayList(saved.mapIndexed { index, look -> RadioItem(index, look.name) })
        RadioGroupDialog(this, items) { onPicked(saved[it as Int]) }
    }

    companion object {
        private const val STATE_PENDING_PICTURE = "pending_picture"
        private const val PICTURE_BACKGROUND = 0
        private const val PICTURE_CHAT = 1
        private const val SWATCH_DP = 28
        private const val MAX_ALPHA = 255
        private const val PERCENT = 100
        private const val OPAQUE = 0xFF000000.toInt()
    }
}
