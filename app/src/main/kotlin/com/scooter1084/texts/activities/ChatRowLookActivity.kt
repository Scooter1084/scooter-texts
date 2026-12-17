package com.scooter1084.texts.activities

import android.content.DialogInterface.BUTTON_POSITIVE
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.helpers.ChatLock
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.RowColors
import com.scooter1084.texts.helpers.RowLook
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.RowPictureDrawable
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_TITLE

/**
 * Customize one chat in the chat list (press and hold it, then 🎨 Customize): its own color, a picture behind the
 * words, an emoji tag after the name, and a way to its round picture. Each change shows at once in the preview, and
 * in the list when you go back. Back to normal takes it all off.
 */
class ChatRowLookActivity : PillScreenActivity() {
    override val screenTitle = R.string.row_look_title

    private var threadId = 0L
    private var chatTitle = ""
    private val looks by lazy { RowLooks(this) }

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) photoPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        threadId = intent.getLongExtra(THREAD_ID, 0L)
        chatTitle = intent.getStringExtra(THREAD_TITLE).orEmpty()
        if (threadId == 0L) finish()
    }

    override fun onResume() {
        super.onResume()
        if (threadId != 0L) build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        val look = looks.get(threadId)
        val locked = chatFlags.isLocked(threadId)

        val previewCard = ui.card(holder, getString(R.string.row_look_preview))
        previewCard.addView(preview(look, locked), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // its own color
        val colors = ui.card(holder, getString(R.string.row_look_color))
        val names = resources.getStringArray(R.array.row_look_color_names).toList()
        ui.swatches(
            colors, RowColors.CHOICES, names, look.color, getString(R.string.row_look_more_colors),
            onPick = { color -> save { it.copy(color = color) } },
            onMore = {
                ColorPickerDialog(this, (look.color ?: getProperPrimaryColor()) or OPAQUE) { wasPositivePressed, color ->
                    if (wasPositivePressed) save { it.copy(color = color or OPAQUE) }
                }
            },
        )
        if (look.color != null) ui.button(colors, getString(R.string.row_look_no_color)) { save { it.copy(color = null) } }

        // a picture behind the words
        val picture = ui.card(holder, getString(R.string.row_look_picture))
        ui.note(picture, getString(if (locked) R.string.row_look_picture_locked else R.string.row_look_picture_note))
        ui.button(picture, getString(if (look.picture == null) R.string.row_look_pick_photo else R.string.row_look_change_photo)) {
            pickPhoto.launch("image/*")
        }
        if (look.picture != null) ui.button(picture, getString(R.string.row_look_remove_photo)) { save { it.copy(picture = null) } }

        // an emoji tag after the name
        val tags = ui.card(holder, getString(R.string.row_look_emoji))
        val options = RowLooks.EMOJI + getString(R.string.row_look_type_emoji)
        val chosen = RowLooks.EMOJI.indexOf(look.emoji).let { if (it < 0 && look.emoji != null) RowLooks.EMOJI.size else it }
        ui.choices(tags, options, chosen) { index ->
            if (index < RowLooks.EMOJI.size) save { it.copy(emoji = RowLooks.EMOJI[index]) } else askEmoji(look.emoji.orEmpty())
        }
        if (look.emoji != null) ui.button(tags, getString(R.string.row_look_no_emoji)) { save { it.copy(emoji = null) } }

        // the round picture (set in Chat look, where the chat's inside is changed too)
        val round = ui.card(holder, getString(R.string.row_look_round_picture))
        ui.row(round, getString(R.string.row_look_round_picture_row), getString(R.string.row_look_round_picture_detail)) {
            // Chat look shows the chat's own background: a locked chat asks first, as opening it would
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

        if (!look.isEmpty()) ui.button(holder, getString(R.string.row_look_back_to_normal)) { save { RowLook() } }
    }

    /** Saves a change to this chat's look and shows it. */
    private fun save(change: (RowLook) -> RowLook) {
        looks.set(threadId, change(looks.get(threadId)))
        build()
    }

    private fun photoPicked(uri: Uri) {
        val chat = threadId
        ensureBackgroundThread {
            // saved even if this screen closes meanwhile, so the picture is never left unused
            val name = looks.savePicture(chat, uri)
            if (name != null) looks.set(chat, looks.get(chat).copy(picture = name))
            runOnUiThread {
                if (name == null) toast(R.string.row_look_photo_failed)
                if (!isDestroyed && !isFinishing) build()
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

    /** How the chat's row will look in the list. */
    private fun preview(look: RowLook, locked: Boolean): LinearLayout {
        val density = resources.displayMetrics.density
        val background = getProperBackgroundColor()
        val usualText = getProperTextColor()
        val bitmap = if (locked) null else looks.bitmap(look)
        val fill = look.color?.let { RowColors.fill(background, it, unread = false) }
        val wordsColor = when {
            bitmap != null -> RowColors.WHITE
            fill != null -> RowColors.words(fill, usualText)
            else -> usualText
        }
        val nameColor = when {
            bitmap != null -> RowColors.WHITE
            fill != null && look.color != null -> RowColors.name(fill, look.color)
            else -> usualText
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (PREVIEW_PADDING_DP * density).toInt()
            setPadding(pad, pad, pad, pad)
            this.background = if (bitmap != null) {
                RowPictureDrawable(bitmap, CORNER_DP * density, PICTURE_DIM, 0f, 0)
            } else {
                GradientDrawable().apply {
                    cornerRadius = CORNER_DP * density
                    setColor(fill ?: RowColors.mix(background, getProperPrimaryColor(), PLAIN_TINT))
                }
            }
        }
        val name = (look.emoji?.let { "$it  " } ?: "") + chatTitle.ifBlank { getString(R.string.row_look_title) }
        row.addView(TextView(this).apply {
            text = name
            setTextColor(nameColor)
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, NAME_SP)
            if (bitmap != null) setShadowLayer(SHADOW_RADIUS, 0f, 1f, RowColors.BLACK)
        })
        row.addView(TextView(this).apply {
            text = getString(if (locked) R.string.locked_chat else R.string.row_look_preview_words)
            setTextColor(wordsColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, WORDS_SP)
            if (bitmap != null) setShadowLayer(SHADOW_RADIUS, 0f, 1f, RowColors.BLACK)
        })
        return row
    }

    companion object {
        private const val OPAQUE = 0xFF000000.toInt()
        private const val MOST_EMOJI_CODE_POINTS = 16
        private const val PREVIEW_PADDING_DP = 16
        private const val CORNER_DP = 22f
        private const val PICTURE_DIM = 0x8C
        private const val PLAIN_TINT = 0.14f
        private const val NAME_SP = 18f
        private const val WORDS_SP = 15f
        private const val SHADOW_RADIUS = 3f
    }
}
