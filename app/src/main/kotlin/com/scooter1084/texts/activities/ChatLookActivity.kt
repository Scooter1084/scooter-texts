package com.scooter1084.texts.activities

import android.content.DialogInterface.BUTTON_POSITIVE
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.graphics.drawable.IconCompat
import com.bumptech.glide.Glide
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.dialogs.ConfirmationDialog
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
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityChatLookBinding
import com.scooter1084.texts.dialogs.RenameConversationDialog
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.chatLooks
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.launchChatLook
import com.scooter1084.texts.extensions.renameConversation
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.helpers.ChatLook
import com.scooter1084.texts.helpers.Nicknames
import com.scooter1084.texts.helpers.NotificationLook
import com.scooter1084.texts.helpers.NotificationLooks
import com.scooter1084.texts.helpers.PersonSounds
import com.scooter1084.texts.helpers.PillSheet
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.SavedChatLook
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.models.Conversation
import com.scooter1084.texts.watch.WatchLink

/**
 * Where the look of a chat is changed: one-tap themes, bubble colours and shape, background, text,
 * nickname and picture, and how its notifications look. Opened for one chat it edits only that chat;
 * opened with thread id 0 it edits the look for all chats. Every change is saved straight away and
 * shown in the sample chat pinned at the top.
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

    private val drawIcon = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val name = result.data?.getStringExtra(DrawIconActivity.EXTRA_DRAWING)
        if (result.resultCode == RESULT_OK && name != null) {
            ownNotificationLook = ownNotificationLook.copy(icon = NotificationLook.ICON_DRAWN, drawing = name)
        } else {
            buildRows()
        }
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

        // the sample chat gets round corners like everything else on the screen
        binding.chatLookPreview.background = GradientDrawable().apply {
            cornerRadius = PREVIEW_RADIUS_DP * resources.displayMetrics.density
            setColor(Color.TRANSPARENT)
        }
        binding.chatLookPreview.clipToOutline = true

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

    /**
     * Saves a change. For all chats, every change you make by hand also becomes the Scooter theme,
     * so Scooter is always your own look; tapping a ready-made theme ([fromReadyTheme]) doesn't.
     */
    private fun save(look: ChatLook, fromReadyTheme: Boolean = false) {
        ownLook = look
        if (isForAllChats && !fromReadyTheme) {
            chatLooks.scooterLook = look
            chatLooks.lastTheme = R.string.theme_scooter
        }
        buildRows()
    }

    private fun saveColors(look: ChatLook) = save(look)

    /** Scooter first: it is your own look, so it wins when another theme has the same colours. */
    private fun themes(): List<Theme> {
        val (sent, received, background) = chatLooks.scooterColors
        return listOf(Theme(R.string.theme_scooter, sent, received, background)) + THEMES
    }

    // ------------------------------------------------------------------ the sample chat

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

    // ------------------------------------------------------------------ the cards of choices

    private fun buildRows() {
        val ui = PillUi(this)
        val holder = binding.chatLookRows
        val scroll = binding.chatLookNestedScrollview.scrollY
        holder.removeAllViews()

        val own = ownLook
        val shown = shownLook
        val resolved = chatLooks.resolve(shown)
        val colorNames = SWATCH_NAMES.map { getString(it) }
        val more = getString(R.string.more_colors)

        // one tap changes all the colours at once
        val themes = ui.card(holder, getString(R.string.chat_look_themes))
        val allThemes = themes()
        val matching = allThemes.withIndex().filter { (_, it) ->
            it.sent == shown.sentColor && it.received == shown.receivedColor && it.background == shown.backgroundColor
        }
        // Scooter and Plain can have the same colours: the one last tapped shows as chosen
        val themeIndex = (matching.firstOrNull { it.value.name == chatLooks.lastTheme } ?: matching.firstOrNull())?.index ?: -1
        ui.choices(themes, allThemes.map { getString(it.name) }, themeIndex) {
            val theme = allThemes[it]
            if (isForAllChats) chatLooks.lastTheme = theme.name
            val scooter = chatLooks.scooterLook
            if (theme.name == R.string.theme_scooter && scooter != null) {
                // Scooter brings back your whole look, not only its colours (this chat's own picture stays)
                save(scooter.copy(chatPhoto = ownLook.chatPhoto), fromReadyTheme = true)
            } else {
                save(ownLook.copy(sentColor = theme.sent, receivedColor = theme.received, backgroundColor = theme.background), fromReadyTheme = true)
            }
        }
        // right under the themes, so a look you like is easy to share with other chats
        ui.row(themes, getString(R.string.copy_look_to_chat), getString(R.string.copy_look_to_chat_detail)) { copyLookToChat() }

        val bubbles = ui.card(holder, getString(R.string.chat_look_bubbles))
        ui.row(bubbles, getString(R.string.sent_bubble_color))
        ui.swatches(bubbles, SWATCHES, colorNames, resolved.sentColor, more, onPick = { saveColors(ownLook.copy(sentColor = it)) }) {
            pickColor(resolved.sentColor) { saveColors(ownLook.copy(sentColor = it)) }
        }
        ui.row(bubbles, getString(R.string.received_bubble_color))
        ui.swatches(bubbles, SWATCHES, colorNames, resolved.receivedColor, more, onPick = { saveColors(ownLook.copy(receivedColor = it)) }) {
            pickColor(resolved.receivedColor) { saveColors(ownLook.copy(receivedColor = it)) }
        }
        ui.row(bubbles, getString(R.string.bubble_roundness))
        val corner = shown.cornerDp ?: ChatLook.DEFAULT_CORNER_DP
        ui.choices(bubbles, SHAPES.map { getString(it.first) }, SHAPES.indexOfFirst { it.second == corner }) {
            save(ownLook.copy(cornerDp = SHAPES[it].second))
        }
        ui.row(bubbles, getString(R.string.bubble_size))
        val padding = shown.paddingDp ?: ChatLook.DEFAULT_PADDING_DP
        ui.choices(bubbles, SIZES.map { getString(it.first) }, SIZES.indexOfFirst { it.second == padding }) {
            save(ownLook.copy(paddingDp = SIZES[it].second))
        }

        val background = ui.card(holder, getString(R.string.chat_look_background))
        ui.row(background, getString(R.string.chat_background_color))
        ui.swatches(
            background, BACKGROUND_SWATCHES, BACKGROUND_NAMES.map { getString(it) }, resolved.backgroundColor, more,
            onPick = { saveColors(ownLook.copy(backgroundColor = it)) },
        ) {
            pickColor(resolved.backgroundColor ?: getProperBackgroundColor()) { saveColors(ownLook.copy(backgroundColor = it)) }
        }
        if (own.backgroundColor != null) {
            ui.row(background, getString(R.string.remove_background_color)) { saveColors(ownLook.copy(backgroundColor = null)) }
        }
        ui.row(background, getString(R.string.chat_background_photo), getString(R.string.chat_background_photo_detail)) {
            choosePicture(PICTURE_BACKGROUND)
        }
        if (own.backgroundPhoto != null) {
            ui.row(background, getString(R.string.remove_background_photo)) { save(ownLook.copy(backgroundPhoto = null)) }
        }
        if (resolved.backgroundPhoto != null) {
            ui.row(background, getString(R.string.photo_darkness))
            val dim = shown.photoDim ?: ChatLook.DEFAULT_PHOTO_DIM
            ui.choices(background, DIMS.map { getString(it.first) }, DIMS.indexOfFirst { it.second == dim }) {
                save(ownLook.copy(photoDim = DIMS[it].second))
            }
        }

        val text = ui.card(holder, getString(R.string.chat_look_text))
        ui.row(text, getString(R.string.chat_text_size))
        val scale = shown.textScale ?: ChatLook.DEFAULT_TEXT_SCALE
        ui.choices(text, TEXT_SIZES.map { getString(it.first) }, TEXT_SIZES.indices.minByOrNull { kotlin.math.abs(TEXT_SIZES[it].second - scale) } ?: 1) {
            save(ownLook.copy(textScale = TEXT_SIZES[it].second))
        }
        ui.row(text, getString(R.string.chat_font_title))
        val font = shown.font ?: ChatLook.FONT_APP
        ui.choices(text, FONTS.map { getString(it.first) }, FONTS.indexOfFirst { it.second == font }) {
            save(ownLook.copy(font = FONTS[it].second))
        }

        val chat = conversation
        if (!isForAllChats && chat != null) {
            val thisChat = ui.card(holder, getString(R.string.chat_look_this_chat))
            if (!chat.isGroupConversation && chat.phoneNumber.isNotBlank()) {
                // the same nickname as More… › Give a nickname, so notifications use it too
                ui.row(thisChat, getString(R.string.chat_nickname_title), value = chat.title) {
                    personSheets.askNickname(chat.phoneNumber, suggested = chat.title.takeIf { chat.usesCustomTitle })
                }
            } else {
                ui.row(thisChat, getString(R.string.conversation_name), value = chat.title) { renameChat(chat) }
            }
            ui.row(thisChat, getString(R.string.chat_picture), getString(R.string.chat_picture_detail)) { choosePicture(PICTURE_CHAT) }
            if (own.chatPhoto != null) {
                ui.row(thisChat, getString(R.string.remove_chat_picture)) { save(ownLook.copy(chatPhoto = null)) }
            }
        }

        buildNotificationCard(ui, holder, chat?.title.orEmpty(), own.chatPhoto != null)

        val saved = ui.card(holder, getString(R.string.chat_look_saved_looks))
        val savedLooks = chatLooks.savedLooks
        if (savedLooks.isNotEmpty()) {
            ui.note(saved, getString(R.string.saved_looks_tap))
            ui.choices(saved, savedLooks.map { it.name }, -1) {
                save(savedLooks[it].look.copy(chatPhoto = ownLook.chatPhoto))
                toast(getString(R.string.look_used, savedLooks[it].name))
            }
        }
        ui.row(saved, getString(R.string.save_this_look), value = "+") { askLookName() }
        if (savedLooks.isNotEmpty()) {
            ui.row(saved, getString(R.string.delete_saved_look)) { deleteSavedLook(savedLooks) }
        }

        val share = ui.card(holder, getString(R.string.chat_look_more))
        if (isForAllChats) {
            if (!own.isEmpty()) {
                ui.row(share, getString(R.string.reset_chat_look_all)) {
                    confirm(R.string.reset_look_all_confirm) { save(ChatLook(), fromReadyTheme = true) } // starting over keeps your Scooter theme to come back to
                }
            }
        } else {
            if (!own.copy(chatPhoto = null).isEmpty()) {
                ui.row(share, getString(R.string.reset_chat_look_this)) {
                    confirm(R.string.reset_look_this_confirm) { save(ChatLook(chatPhoto = ownLook.chatPhoto)) }
                }
            }
            ui.row(share, getString(R.string.change_look_for_all_chats)) { launchChatLook(0L) }
        }

        updateTextColors(binding.chatLookHolder)
        showPreview()
        binding.chatLookNestedScrollview.post { binding.chatLookNestedScrollview.scrollTo(0, scroll) }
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

    private fun buildNotificationCard(ui: PillUi, holder: LinearLayout, chatName: String, hasChatPicture: Boolean) {
        val own = ownNotificationLook
        val shown = notificationLooks.resolve(threadId)
        val card = ui.card(holder, getString(R.string.chat_look_notifications))
        if (!isForAllChats) {
            // the same sheet as More… › Sound and buzz for this chat
            ui.row(card, getString(R.string.chat_sound), value = PersonSounds(applicationContext).soundName(threadId)) {
                personSheets.pickSound { buildRows() }
            }
        }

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
            NotificationLook.ICON_DRAWN to R.string.icon_drawn,
        )
        if (hasChatPicture) iconNames[NotificationLook.ICON_PICTURE] = R.string.icon_from_picture
        val iconKeys = iconNames.keys.toList()
        val currentIcon = (shown.icon ?: NotificationLook.ICON_APP).takeIf { it in iconNames } ?: NotificationLook.ICON_APP

        // the label row shows a sample of the icon, drawn in one colour like the status bar does
        val iconRow = ui.row(card, getString(R.string.status_bar_icon_title), getString(R.string.status_bar_icon_detail))
        val size = (ICON_SAMPLE_DP * resources.displayMetrics.density).toInt()
        val sample = try {
            (notificationLooks.statusBarIcon(shown, threadId, chatName)
                ?: IconCompat.createWithResource(this, R.drawable.ic_messenger)).loadDrawable(this)
        } catch (_: Exception) {
            null
        }
        sample?.mutate()?.let { drawable ->
            drawable.setTint(getProperTextColor())
            (iconRow as LinearLayout).addView(android.widget.ImageView(this).apply {
                setImageDrawable(drawable)
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(size, size))
        }
        ui.choices(card, iconKeys.map { getString(iconNames.getValue(it)) }, iconKeys.indexOf(currentIcon)) {
            val picked = iconKeys[it]
            if (picked == NotificationLook.ICON_DRAWN) {
                drawIcon.launch(Intent(this, DrawIconActivity::class.java).putExtra(DrawIconActivity.EXTRA_THREAD_ID, threadId))
            } else if (picked == NotificationLook.ICON_LETTER) {
                val start = shown.letter ?: chatName.take(1)
                askText(R.string.icon_letter, R.string.icon_letter_hint, start, R.string.empty_letter) { letter ->
                    ownNotificationLook = ownNotificationLook.copy(icon = picked, letter = letter)
                }
            } else {
                ownNotificationLook = ownNotificationLook.copy(icon = picked)
            }
        }

        val pictureNames = linkedMapOf(
            NotificationLook.PICTURE_CONTACT to R.string.picture_contact,
            NotificationLook.PICTURE_EMOJI to R.string.picture_emoji,
        )
        if (hasChatPicture) pictureNames[NotificationLook.PICTURE_CHAT] = R.string.picture_chat
        val pictureKeys = pictureNames.keys.toList()
        val currentPicture = (shown.picture ?: NotificationLook.PICTURE_CONTACT).takeIf { it in pictureNames }
            ?: NotificationLook.PICTURE_CONTACT
        val pictureValue = if (currentPicture == NotificationLook.PICTURE_EMOJI) shown.emoji else null
        ui.row(card, getString(R.string.notification_picture_title), value = pictureValue)
        ui.choices(card, pictureKeys.map { getString(pictureNames.getValue(it)) }, pictureKeys.indexOf(currentPicture)) {
            val picked = pictureKeys[it]
            if (picked == NotificationLook.PICTURE_EMOJI) {
                askText(R.string.picture_emoji, R.string.picture_emoji_hint, shown.emoji.orEmpty(), R.string.empty_emoji) { emoji ->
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

        val on = getString(R.string.setting_on)
        val off = getString(R.string.setting_off)
        val previews = shown.photoPreviews != false
        ui.toggle(card, getString(R.string.photos_in_notifications_title), null, previews, on, off) {
            ownNotificationLook = ownNotificationLook.copy(photoPreviews = it)
        }
        // for all chats this is Settings › Notifications › "On pop-ups and the lock screen, show"; it only
        // stays here for all chats if it was switched on before, so it can be switched off again
        if (!isForAllChats || own.hideOnLockScreen == true) {
            val hidden = shown.hideOnLockScreen == true
            ui.toggle(card, getString(R.string.hide_on_lock_screen_title), getString(R.string.hide_on_lock_screen_detail), hidden, on, off) {
                ownNotificationLook = ownNotificationLook.copy(hideOnLockScreen = it)
            }
        }

        if (!own.isEmpty()) {
            val reset = if (isForAllChats) R.string.reset_notifications_all else R.string.reset_notifications_this
            ui.row(card, getString(reset)) {
                confirm(R.string.reset_notifications_confirm) { ownNotificationLook = NotificationLook() }
            }
        }
    }

    // ------------------------------------------------------------------ small dialogs

    private fun confirm(messageId: Int, onYes: () -> Unit) {
        ConfirmationDialog(
            activity = this,
            message = "",
            messageId = messageId,
            positive = org.fossify.commons.R.string.yes,
            negative = org.fossify.commons.R.string.no,
        ) { onYes() }
    }

    private fun pickColor(start: Int, onPicked: (Int) -> Unit) {
        ColorPickerDialog(this, start or OPAQUE) { wasPositivePressed, newColor ->
            if (wasPositivePressed) onPicked(newColor)
        }
    }

    /** A small dialog that asks for one short piece of text. [emptyId] says what to type if it is left empty. */
    private fun askText(titleId: Int, hintId: Int, start: String, emptyId: Int, onText: (String) -> Unit) {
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
                            toast(emptyId)
                            return@setOnClickListener
                        }
                        alertDialog.dismiss()
                        onText(text)
                    }
                }
            }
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

    // ------------------------------------------------------------------ nickname, saved looks, copying

    /** The nickname and sound sheets of the chat's More… menu, so both places change the same thing. */
    private val personSheets by lazy {
        ChatPersonSheets(this, threadId = { threadId }, chatTitle = { conversation?.title.orEmpty() }) { number, name ->
            saveNickname(number, name)
        }
    }

    // the sound picker answers here, as it does on the chat screen
    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == ChatPersonSheets.PICK_SOUND_REQUEST && resultCode == RESULT_OK) {
            personSheets.onSoundPicked(resultData)
            buildRows()
        }
    }

    /** Saves a one-person chat's nickname, the name its notifications use too. */
    private fun saveNickname(number: String, name: String?) {
        Nicknames(applicationContext).set(number, name)
        ensureBackgroundThread {
            // the nickname now names the chat everywhere, also over a name typed here in an older version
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
                if (renamed != null) conversation = renamed
                if (!isDestroyed) buildRows()
            }
        }
        toast(if (name.isNullOrBlank()) R.string.nickname_removed else R.string.nickname_saved)
    }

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
        askText(R.string.save_this_look, R.string.look_name, "", R.string.empty_look_name) { name ->
            // a saved look is about colours, shape and text, never one chat's own picture
            val look = shownLook.copy(chatPhoto = null)
            chatLooks.savedLooks = chatLooks.savedLooks.filter { it.name != name } + SavedChatLook(name, look)
            toast(R.string.look_saved)
            buildRows()
        }
    }

    private fun deleteSavedLook(saved: List<SavedChatLook>) {
        PillSheet.pickRow(this, getString(R.string.delete_saved_look), saved.map { it.name }) { picked ->
            val removed = saved[picked]
            ConfirmationDialog(
                activity = this,
                message = getString(R.string.delete_saved_look_confirm, removed.name),
                positive = org.fossify.commons.R.string.yes,
                negative = org.fossify.commons.R.string.no,
            ) {
                chatLooks.savedLooks = chatLooks.savedLooks.filter { it.name != removed.name }
                buildRows()
            }
        }
    }

    /** Gives another chat the same colours, shape and text as this one. Its own picture stays. */
    private fun copyLookToChat() {
        ensureBackgroundThread {
            val chats = try {
                val keptOut = chatFlags.spamThreads + chatFlags.hiddenThreads
                conversationsDB.getNonArchived()
                    .filter { it.threadId != threadId && it.threadId !in keptOut }
                    .sortedByDescending { it.date }
            } catch (_: Exception) {
                emptyList()
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (chats.isEmpty()) {
                    toast(R.string.no_other_chats)
                    return@runOnUiThread
                }
                PillSheet.pickMany(
                    this,
                    getString(R.string.copy_look_pick),
                    chats.map { it.title },
                    button = { count ->
                        if (count == 0) getString(R.string.copy_look_pick_none)
                        else resources.getQuantityString(R.plurals.copy_look_button, count, count)
                    },
                ) { picked ->
                    picked.map { chats[it] }.forEach { target ->
                        val look = shownLook.copy(chatPhoto = chatLooks.lookFor(target.threadId).chatPhoto)
                        chatLooks.setLookFor(target.threadId, look)
                    }
                    toast(
                        if (picked.size == 1) getString(R.string.look_copied, chats[picked.first()].title)
                        else resources.getQuantityString(R.plurals.look_copied_many, picked.size, picked.size)
                    )
                }
            }
        }
    }

    private class Theme(val name: Int, val sent: Int?, val received: Int?, val background: Int?)

    companion object {
        private const val STATE_PENDING_PICTURE = "pending_picture"
        private const val PICTURE_BACKGROUND = 0
        private const val PICTURE_CHAT = 1
        private const val ICON_SAMPLE_DP = 28
        private const val PREVIEW_RADIUS_DP = 24
        private const val MAX_ALPHA = 255
        private const val PERCENT = 100
        private const val OPAQUE = 0xFF000000.toInt()

        private val THEMES = listOf(
            Theme(R.string.theme_plain, null, null, null),
            Theme(R.string.theme_ocean, 0xFF1E88E5.toInt(), 0xFFE3F2FD.toInt(), 0xFFF5FAFF.toInt()),
            Theme(R.string.theme_mint, 0xFF2E9D6F.toInt(), 0xFFDDF3E9.toInt(), 0xFFF4FBF8.toInt()),
            Theme(R.string.theme_grape, 0xFF7E57C2.toInt(), 0xFFEDE7F6.toInt(), 0xFFF8F5FC.toInt()),
            Theme(R.string.theme_sunset, 0xFFE5486B.toInt(), 0xFFFFE4D6.toInt(), 0xFFFFF7F2.toInt()),
            Theme(R.string.theme_night, 0xFF5C6BC0.toInt(), 0xFF2C2F3A.toInt(), 0xFF15171E.toInt()),
        )

        private val SWATCHES = listOf(
            0xFFF57C00, 0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF3949AB, 0xFF1E88E5, 0xFF00897B,
            0xFF43A047, 0xFFFDD835, 0xFF6D4C41, 0xFF757575, 0xFF212121, 0xFFEEEEEE, 0xFFFFFFFF,
        ).map { it.toInt() }
        private val SWATCH_NAMES = listOf(
            R.string.color_orange, R.string.color_red, R.string.color_pink, R.string.color_purple, R.string.color_indigo,
            R.string.color_blue, R.string.color_teal, R.string.color_green, R.string.color_yellow, R.string.color_brown,
            R.string.color_gray, R.string.color_black, R.string.color_light_gray, R.string.color_white,
        )
        private val BACKGROUND_SWATCHES = listOf(
            0xFFFFFFFF, 0xFFFFF8F0, 0xFFF5FAFF, 0xFFF4FBF8, 0xFFF8F5FC, 0xFFFFF7F2, 0xFFEEEEEE, 0xFF15171E, 0xFF000000,
        ).map { it.toInt() }
        private val BACKGROUND_NAMES = listOf(
            R.string.color_white, R.string.color_cream, R.string.color_sky, R.string.color_mint, R.string.color_lilac,
            R.string.color_peach, R.string.color_light_gray, R.string.color_night, R.string.color_black,
        )

        private val SHAPES = listOf(
            R.string.shape_square to 2,
            R.string.shape_soft to 10,
            R.string.shape_round to ChatLook.DEFAULT_CORNER_DP,
            R.string.shape_bubbly to ChatLook.MAX_CORNER_DP,
        )
        private val SIZES = listOf(
            R.string.size_snug to 8,
            R.string.size_normal to ChatLook.DEFAULT_PADDING_DP,
            R.string.size_roomy to 18,
        )
        private val TEXT_SIZES = listOf(
            R.string.text_small to 85,
            R.string.size_normal to ChatLook.DEFAULT_TEXT_SCALE,
            R.string.text_big to 125,
            R.string.text_huge to 155,
        )
        private val DIMS = listOf(
            R.string.dim_light to 10,
            R.string.dim_medium to ChatLook.DEFAULT_PHOTO_DIM,
            R.string.dim_dark to 55,
        )
        private val FONTS = listOf(
            R.string.chat_font_app to ChatLook.FONT_APP,
            R.string.chat_font_plain to ChatLook.FONT_SANS,
            R.string.chat_font_serif to ChatLook.FONT_SERIF,
            R.string.chat_font_typewriter to ChatLook.FONT_MONO,
        )
    }
}
