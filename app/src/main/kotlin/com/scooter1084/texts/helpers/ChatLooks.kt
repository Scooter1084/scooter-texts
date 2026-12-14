package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import androidx.core.content.ContextCompat
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.helpers.FontHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * How a chat looks. Every value is optional: a chat's own look only holds what was changed for that chat,
 * and anything left empty comes from the look for all chats, and after that from the app's theme.
 */
data class ChatLook(
    val sentColor: Int? = null,
    val receivedColor: Int? = null,
    val backgroundColor: Int? = null,
    val backgroundPhoto: String? = null, // file name inside the chat looks folder
    val photoDim: Int? = null,           // 0..80, how much the background photo is darkened
    val cornerDp: Int? = null,           // 0..28
    val paddingDp: Int? = null,          // 6..20
    val textScale: Int? = null,          // 70..170, percent of the app's text size
    val font: Int? = null,               // one of the FONT_ values
    val chatPhoto: String? = null,       // picture for this chat, instead of the contact photo
) {
    fun isEmpty() = this == ChatLook()

    /** This look, with [other]'s values wherever this one has none. */
    fun over(other: ChatLook) = ChatLook(
        sentColor = sentColor ?: other.sentColor,
        receivedColor = receivedColor ?: other.receivedColor,
        backgroundColor = backgroundColor ?: other.backgroundColor,
        backgroundPhoto = backgroundPhoto ?: other.backgroundPhoto,
        photoDim = photoDim ?: other.photoDim,
        cornerDp = cornerDp ?: other.cornerDp,
        paddingDp = paddingDp ?: other.paddingDp,
        textScale = textScale ?: other.textScale,
        font = font ?: other.font,
        chatPhoto = chatPhoto ?: other.chatPhoto,
    )

    fun toJson() = JSONObject().apply {
        sentColor?.let { put("sentColor", it) }
        receivedColor?.let { put("receivedColor", it) }
        backgroundColor?.let { put("backgroundColor", it) }
        backgroundPhoto?.let { put("backgroundPhoto", it) }
        photoDim?.let { put("photoDim", it) }
        cornerDp?.let { put("cornerDp", it) }
        paddingDp?.let { put("paddingDp", it) }
        textScale?.let { put("textScale", it) }
        font?.let { put("font", it) }
        chatPhoto?.let { put("chatPhoto", it) }
    }

    companion object {
        const val FONT_APP = 0
        const val FONT_SANS = 1
        const val FONT_SERIF = 2
        const val FONT_MONO = 3

        const val DEFAULT_CORNER_DP = 24
        const val DEFAULT_PADDING_DP = 12
        const val DEFAULT_TEXT_SCALE = 100
        const val DEFAULT_PHOTO_DIM = 20

        const val MIN_CORNER_DP = 0
        const val MAX_CORNER_DP = 28
        const val MIN_PADDING_DP = 6
        const val MAX_PADDING_DP = 20
        const val MIN_TEXT_SCALE = 70
        const val MAX_TEXT_SCALE = 170
        const val MAX_PHOTO_DIM = 80

        fun fromJson(json: JSONObject?): ChatLook {
            if (json == null) return ChatLook()
            fun int(key: String) = if (json.has(key)) json.optInt(key) else null
            fun string(key: String) = if (json.has(key)) json.optString(key).ifEmpty { null } else null
            return ChatLook(
                sentColor = int("sentColor"),
                receivedColor = int("receivedColor"),
                backgroundColor = int("backgroundColor"),
                backgroundPhoto = string("backgroundPhoto"),
                photoDim = int("photoDim")?.coerceIn(0, MAX_PHOTO_DIM),
                cornerDp = int("cornerDp")?.coerceIn(MIN_CORNER_DP, MAX_CORNER_DP),
                paddingDp = int("paddingDp")?.coerceIn(MIN_PADDING_DP, MAX_PADDING_DP),
                textScale = int("textScale")?.coerceIn(MIN_TEXT_SCALE, MAX_TEXT_SCALE),
                font = int("font")?.coerceIn(FONT_APP, FONT_MONO),
                chatPhoto = string("chatPhoto"),
            )
        }
    }
}

/** A look the user saved under a name, to use again on other chats. */
data class SavedChatLook(val name: String, val look: ChatLook)

/** A chat look with every value filled in, ready to draw with. */
data class ResolvedChatLook(
    val sentColor: Int,
    val sentTextColor: Int,
    val receivedColor: Int,
    val receivedTextColor: Int,
    val receivedLinkColor: Int,
    val backgroundColor: Int?,
    val backgroundPhoto: File?,
    val photoDim: Int,
    val cornerPx: Float,
    val tailCornerPx: Float,
    val paddingPx: Int,
    val textSizePx: Float,
    val typeface: Typeface,
    val chatPhoto: File?,
) {
    /** The bubble behind a text. The corner nearest the sender's side is the small "tail" corner. */
    fun bubble(isReceived: Boolean, isRtl: Boolean): GradientDrawable {
        val tailOnLeft = isReceived != isRtl
        val bottomLeft = if (tailOnLeft) tailCornerPx else cornerPx
        val bottomRight = if (tailOnLeft) cornerPx else tailCornerPx
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            // top-left, top-right, bottom-right, bottom-left (x and y for each)
            cornerRadii = floatArrayOf(
                cornerPx, cornerPx, cornerPx, cornerPx, bottomRight, bottomRight, bottomLeft, bottomLeft
            )
            setColor(if (isReceived) receivedColor else sentColor)
        }
    }

    /** Text that stays readable on top of the chat background (date lines, sent ticks). */
    fun onBackgroundTextColor(themeTextColor: Int): Int = when {
        backgroundPhoto != null -> if (photoDim >= PHOTO_DIM_FOR_LIGHT_TEXT) LIGHT_TEXT else themeTextColor
        backgroundColor != null -> backgroundColor.getContrastColor()
        else -> themeTextColor
    }

    companion object {
        private const val PHOTO_DIM_FOR_LIGHT_TEXT = 35
        private const val LIGHT_TEXT = 0xFFFFFFFF.toInt()
    }
}

/** Stores chat looks: one for all chats, one per chat, and the named saved looks. */
class ChatLooks(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val folder: File
        get() = File(context.filesDir, FOLDER).apply { mkdirs() }

    var defaultLook: ChatLook
        get() = read(KEY_DEFAULT)
        set(value) = write(KEY_DEFAULT, value)

    /**
     * The "Scooter" one-tap chat theme is yours: it starts as the look the app came with (no colours
     * picked) and follows the colours you pick by hand for all chats. Sent, received, background.
     */
    var scooterColors: List<Int?>
        get() = listOf(KEY_SCOOTER_SENT, KEY_SCOOTER_RECEIVED, KEY_SCOOTER_BACKGROUND).map { key ->
            if (prefs.contains(key)) prefs.getInt(key, 0) else null
        }
        set(value) {
            prefs.edit().apply {
                listOf(KEY_SCOOTER_SENT, KEY_SCOOTER_RECEIVED, KEY_SCOOTER_BACKGROUND).forEachIndexed { i, key ->
                    val color = value.getOrNull(i)
                    if (color == null) remove(key) else putInt(key, color)
                }
            }.apply()
        }

    /**
     * The whole Scooter theme: your own look for all chats (colours, bubble shape and size, text,
     * background), kept in step with every change you make there except tapping a ready-made theme.
     */
    var scooterLook: ChatLook?
        get() = if (prefs.contains(KEY_SCOOTER_LOOK)) read(KEY_SCOOTER_LOOK) else null
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_SCOOTER_LOOK).apply()
            } else {
                prefs.edit().putString(KEY_SCOOTER_LOOK, value.copy(chatPhoto = null).toJson().toString()).apply()
                scooterColors = listOf(value.sentColor, value.receivedColor, value.backgroundColor)
            }
        }

    /** Once, after updating: the look you have for all chats right now becomes the Scooter theme. */
    fun adoptCurrentAsScooterOnce() {
        if (prefs.contains(KEY_SCOOTER_LOOK)) return
        scooterLook = defaultLook
        lastTheme = com.scooter1084.texts.R.string.theme_scooter
    }

    /** The one-tap theme last picked (its name), so the right one shows as chosen when two match. */
    var lastTheme: Int
        get() = prefs.getInt(KEY_LAST_THEME, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_THEME, value).apply()

    /**
     * Once: if all chats still wear the old ready-made Scooter colours, they go back to the look the
     * app came with, which is what "Scooter" means now.
     */
    fun restoreOldScooterOnce() {
        if (prefs.getBoolean(KEY_SCOOTER_RESTORED, false)) return
        val look = defaultLook
        if (look.sentColor == OLD_SCOOTER_SENT && look.receivedColor == OLD_SCOOTER_RECEIVED && look.backgroundColor == OLD_SCOOTER_BACKGROUND) {
            defaultLook = look.copy(sentColor = null, receivedColor = null, backgroundColor = null)
        }
        prefs.edit().putBoolean(KEY_SCOOTER_RESTORED, true).apply()
    }

    fun lookFor(threadId: Long): ChatLook = read(KEY_THREAD + threadId)

    fun setLookFor(threadId: Long, look: ChatLook) = write(KEY_THREAD + threadId, look)

    fun hasOwnLook(threadId: Long) = !lookFor(threadId).isEmpty()

    var savedLooks: List<SavedChatLook>
        get() = try {
            val array = JSONArray(prefs.getString(KEY_SAVED, "[]"))
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val name = item.optString("name")
                if (name.isEmpty()) null else SavedChatLook(name, ChatLook.fromJson(item.optJSONObject("look")))
            }
        } catch (_: Exception) {
            emptyList()
        }
        set(value) {
            val array = JSONArray()
            value.forEach { array.put(JSONObject().put("name", it.name).put("look", it.look.toJson())) }
            prefs.edit().putString(KEY_SAVED, array.toString()).apply()
            deleteUnusedPictures()
        }

    /** The look to draw a chat with. A [threadId] of 0 gives the look for all chats. */
    fun resolve(threadId: Long): ResolvedChatLook {
        val look = if (threadId == 0L) defaultLook else lookFor(threadId).over(defaultLook)
        return resolve(look)
    }

    fun resolve(look: ChatLook): ResolvedChatLook {
        val density = context.resources.displayMetrics.density
        val themeText = context.getProperTextColor()
        val primary = context.getProperPrimaryColor()
        val sent = look.sentColor ?: primary
        val received = look.receivedColor
        val corner = (look.cornerDp ?: ChatLook.DEFAULT_CORNER_DP) * density
        val backgroundPhoto = look.backgroundPhoto?.let { File(folder, it) }?.takeIf { it.exists() }
        return ResolvedChatLook(
            sentColor = sent,
            sentTextColor = sent.getContrastColor(),
            receivedColor = received
                ?: ContextCompat.getColor(context, org.fossify.commons.R.color.activated_item_foreground),
            // the default grey bubble is see-through, so on a photo or colour its text follows the background
            receivedTextColor = received?.getContrastColor() ?: themeText,
            receivedLinkColor = received?.getContrastColor() ?: primary,
            backgroundColor = look.backgroundColor,
            backgroundPhoto = backgroundPhoto,
            photoDim = look.photoDim ?: ChatLook.DEFAULT_PHOTO_DIM,
            cornerPx = corner,
            tailCornerPx = minOf(corner, TAIL_CORNER_DP * density),
            paddingPx = ((look.paddingDp ?: ChatLook.DEFAULT_PADDING_DP) * density).toInt(),
            textSizePx = context.getTextSize() * (look.textScale ?: ChatLook.DEFAULT_TEXT_SCALE) / PERCENT,
            typeface = when (look.font) {
                ChatLook.FONT_SANS -> Typeface.SANS_SERIF
                ChatLook.FONT_SERIF -> Typeface.SERIF
                ChatLook.FONT_MONO -> Typeface.MONOSPACE
                else -> FontHelper.getTypeface(context)
            },
            chatPhoto = look.chatPhoto?.let { File(folder, it) }?.takeIf { it.exists() },
        )
    }

    /** The picture chosen for this chat, if any (used in the chat list and on notifications). */
    fun chatPhotoFor(threadId: Long): File? =
        lookFor(threadId).chatPhoto?.let { File(folder, it) }?.takeIf { it.exists() }

    /** Copies a picked picture into the app's own storage and returns its file name, or null if that failed. */
    fun importPicture(uri: Uri, prefix: String): String? = try {
        val name = "${prefix}_${System.currentTimeMillis()}.img"
        context.contentResolver.openInputStream(uri)?.use { input ->
            File(folder, name).outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        name
    } catch (_: Exception) {
        null
    }

    fun forgetThread(threadId: Long) {
        prefs.edit().remove(KEY_THREAD + threadId).apply()
        deleteUnusedPictures()
    }

    /** Removes picture files that no look points to any more. */
    fun deleteUnusedPictures() {
        try {
            val used = HashSet<String>()
            val looks = prefs.all.keys.filter { it == KEY_DEFAULT || it.startsWith(KEY_THREAD) }.map { read(it) } +
                savedLooks.map { it.look }
            looks.forEach { look ->
                look.backgroundPhoto?.let(used::add)
                look.chatPhoto?.let(used::add)
            }
            folder.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
        } catch (_: Exception) {
            // tidying up can wait until next time
        }
    }

    private fun read(key: String): ChatLook = try {
        ChatLook.fromJson(prefs.getString(key, null)?.let { JSONObject(it) })
    } catch (_: Exception) {
        ChatLook()
    }

    private fun write(key: String, look: ChatLook) {
        if (look.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, look.toJson().toString()).apply()
        }
        deleteUnusedPictures()
    }

    companion object {
        private const val PREFS = "chat_looks"
        private const val FOLDER = "chat_looks"
        private const val KEY_DEFAULT = "default"
        private const val KEY_THREAD = "thread_"
        private const val KEY_SAVED = "saved"
        private const val KEY_SCOOTER_SENT = "scooter_sent"
        private const val KEY_SCOOTER_RECEIVED = "scooter_received"
        private const val KEY_SCOOTER_BACKGROUND = "scooter_background"
        private const val KEY_SCOOTER_RESTORED = "scooter_restored"
        private const val KEY_SCOOTER_LOOK = "scooter_look"
        private const val KEY_LAST_THEME = "last_theme"
        private val OLD_SCOOTER_SENT = 0xFFF57C00.toInt()
        private val OLD_SCOOTER_RECEIVED = 0xFFFFE0B2.toInt()
        private val OLD_SCOOTER_BACKGROUND = 0xFFFFF8F0.toInt()
        private const val TAIL_CORNER_DP = 4
        private const val PERCENT = 100f
    }
}
