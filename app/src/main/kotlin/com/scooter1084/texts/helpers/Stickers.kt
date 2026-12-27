package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import java.util.concurrent.Executors

/**
 * Scooter's own stickers, the same ones as in Scooter Keyboard (assets/stickers: Scooter, the Klown and a few extras),
 * used as reactions.
 *
 * A sticker reaction goes out as the sticker itself, a small picture, so everyone sees the real sticker (never a
 * plain emoji standing in for it). Here it is shown under the text it is about, not as a picture of its own.
 * Each sticker also has its own emoji, used only as this app's inside name for it under the bubble.
 */
object Stickers {
    class Sticker(val file: String, val emoji: String) {
        /** "01_me_laughing.png" is read out as "Scooter laughing" by screen readers. */
        val name: String
            get() = file.substringAfter('_').removeSuffix(".png").replace('_', ' ').replace(Regex("^me\\b"), "Scooter")
    }

    val all = listOf(
        Sticker("00_me_happy.png", "😀"),
        Sticker("01_me_laughing.png", "😂"),
        Sticker("02_me_wink.png", "😉"),
        Sticker("03_me_cool.png", "😎"),
        Sticker("04_me_love.png", "😍"),
        Sticker("05_me_sad.png", "😢"),
        Sticker("06_me_surprised.png", "😮"),
        Sticker("07_me_golf_cap.png", "😁"),
        Sticker("08_me_sleepy.png", "😴"),
        Sticker("09_me_worried.png", "😟"),
        Sticker("10_klown_happy.png", "🤡"),
        Sticker("11_klown_laughing.png", "🤣"),
        Sticker("12_klown_wink.png", "😜"),
        Sticker("13_klown_love.png", "🥰"),
        Sticker("14_klown_sad.png", "😭"),
        Sticker("15_klown_surprised.png", "😲"),
        Sticker("16_golf_ball.png", "⛳"),
        Sticker("17_thumbs_up.png", "👍"),
        Sticker("18_orange_heart.png", "🧡"),
        Sticker("19_thank_you.png", "🙏"),
        Sticker("20_on_my_way.png", "🚗"),
        Sticker("21_lol.png", "😆"),
        Sticker("22_ok.png", "👌"),
    )

    private const val VARIATION_SELECTOR = "\uFE0F"
    private val byEmoji = all.associateBy { it.emoji }

    private val byFile = all.associateBy { it.file }

    fun forFile(file: String): Sticker? = byFile[file]

    /** How big a sent sticker is, in pixels: the same as Scooter Keyboard sends, about a big emoji in a chat. */
    private const val SEND_PX = 160

    /** Writes [sticker] at sending size into the app's attachments folder, ready to go out as a picture. */
    fun fileForSending(context: Context, sticker: Sticker): java.io.File {
        val dir = java.io.File(context.cacheDir, "attachments").apply { mkdirs() }
        val file = java.io.File(dir, "sticker_${sticker.file}")
        val full = context.assets.open("stickers/${sticker.file}").use { BitmapFactory.decodeStream(it) }
        val small = Bitmap.createScaledBitmap(full, SEND_PX, SEND_PX, true)
        file.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    /** The sticker whose inside name is [emoji], if any. */
    fun forEmoji(emoji: String): Sticker? = byEmoji[emoji] ?: byEmoji[emoji.removeSuffix(VARIATION_SELECTOR)]

    private const val COLUMNS = 5
    private const val CELL_DP = 60
    private const val PAD_DP = 4

    /** The pictures are 300px; half size is plenty for a picker cell or a reaction and keeps memory small. */
    private const val SAMPLE_SIZE = 2
    private val bitmaps = HashMap<String, Bitmap>()
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun bitmap(context: Context, sticker: Sticker): Bitmap? = synchronized(bitmaps) {
        bitmaps[sticker.file] ?: try {
            val options = BitmapFactory.Options().apply { inSampleSize = SAMPLE_SIZE }
            context.assets.open("stickers/${sticker.file}").use { BitmapFactory.decodeStream(it, null, options) }
                ?.also { bitmaps[sticker.file] = it }
        } catch (e: Exception) {
            null
        }
    }

    /** The sticker as a picture [sizePx] across, for showing inside a line of text. */
    fun drawable(context: Context, sticker: Sticker, sizePx: Int): Drawable? =
        bitmap(context, sticker)?.let { BitmapDrawable(context.resources, it).apply { setBounds(0, 0, sizePx, sizePx) } }

    /** A grid of every sticker; tapping one calls [onPick]. */
    fun grid(context: Context, onPick: (Sticker) -> Unit): View {
        val density = context.resources.displayMetrics.density
        val ripple = TypedValue().also {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        }.resourceId
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        all.chunked(COLUMNS).forEach { stickers ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            stickers.forEach { sticker ->
                val image = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    val pad = (PAD_DP * density).toInt()
                    setPadding(pad, pad, pad, pad)
                    contentDescription = sticker.name
                    if (ripple != 0) setBackgroundResource(ripple)
                    setOnClickListener { onPick(sticker) }
                }
                pool.execute {
                    val picture = bitmap(context, sticker)
                    main.post { image.setImageBitmap(picture) }
                }
                row.addView(image, LinearLayout.LayoutParams(0, (CELL_DP * density).toInt(), 1f))
            }
            // a short last row keeps the same cell size as the full rows above it
            repeat(COLUMNS - stickers.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            row.gravity = Gravity.CENTER
            column.addView(row)
        }
        return column
    }
}
