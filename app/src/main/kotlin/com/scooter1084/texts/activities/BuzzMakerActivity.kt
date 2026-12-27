package com.scooter1084.texts.activities

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.dialogs.ChoicesDialog
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.helpers.MyBuzzes
import com.scooter1084.texts.helpers.PersonSounds
import com.scooter1084.texts.helpers.PillUi
import java.util.Locale

/**
 * Make your own buzz: press and hold the pad to buzz, let go to stop. The presses become the buzz, which can be
 * tried, then saved with a name. Saved, it's picked straight away for all texts, or for the one chat this was
 * opened from, and the watch app buzzes the same way.
 */
class BuzzMakerActivity : PillScreenActivity() {
    override val screenTitle = R.string.make_buzz_title
    private val presses = mutableListOf<Pair<Long, Long>>()
    private var firstDown = -1L
    private var downAt = -1L
    private var status: TextView? = null
    private val forThread by lazy { intent.getLongExtra(EXTRA_THREAD, 0L) }
    private val chatName by lazy { intent.getStringExtra(EXTRA_CHAT_NAME).orEmpty() }
    private val buzzes by lazy { MyBuzzes(applicationContext) }

    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    override fun onPause() {
        super.onPause()
        // a press still held when the screen goes away ends here
        if (downAt >= 0) release()
        vibrator?.cancel()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        val target = if (forThread > 0) getString(R.string.make_buzz_for_chat, chatName) else getString(R.string.make_buzz_for_all)
        ui.note(holder, getString(R.string.make_buzz_note) + "\n" + target)

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val margin = dp(MARGIN_DP)
        val primary = getProperPrimaryColor()
        val pad = TextView(this).apply {
            text = getString(R.string.make_buzz_pad)
            gravity = Gravity.CENTER
            textSize = PAD_TEXT_SP
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(primary.getContrastColor())
            background = GradientDrawable().apply {
                setColor(primary)
                cornerRadius = dp(PAD_RADIUS_DP).toFloat()
            }
            contentDescription = getString(R.string.make_buzz_pad)
        }
        pad.setOnTouchListener(padTouch)
        holder.addView(pad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(PAD_HEIGHT_DP)).apply {
            setMargins(margin, margin, margin, margin / 2)
        })
        status = ui.note(holder, statusText()) as TextView

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun addButton(label: String, filled: Boolean, onClick: () -> Unit) {
            val pill = ui.bigPill(label, filled)
            pill.setOnClickListener { onClick() }
            buttons.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = margin / 4
                marginEnd = margin / 4
            })
        }
        addButton(getString(R.string.make_buzz_play), false) { play() }
        addButton(getString(R.string.make_buzz_again), false) {
            presses.clear()
            firstDown = -1L
            showStatus()
        }
        holder.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(margin, margin / 2, margin, margin / 2)
        })
        val save = ui.bigPill(getString(R.string.make_buzz_save), filled = true)
        save.setOnClickListener { askName() }
        holder.addView(save, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(margin, margin / 2, margin, margin)
        })

        val mine = buzzes.all()
        if (mine.isNotEmpty()) {
            val card = ui.card(holder, getString(R.string.make_buzz_yours))
            mine.forEach { buzz ->
                ui.row(card, buzz.name, seconds(buzz.pattern), arrow = false) { offer(buzz) }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private val padTouch = android.view.View.OnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.alpha = PRESSED_ALPHA
                press()
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.alpha = 1f
                release()
                if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                true
            }
            else -> true
        }
    }

    private fun press() {
        val now = SystemClock.uptimeMillis()
        if (firstDown < 0) firstDown = now
        if (presses.size >= MyBuzzes.MOST_TAPS || now - firstDown >= MyBuzzes.LONGEST_MILLIS) {
            toast(R.string.make_buzz_full)
            return
        }
        downAt = now
        buzz(longArrayOf(0, HOLD_MILLIS))
    }

    private fun release() {
        if (downAt < 0) return
        val now = SystemClock.uptimeMillis()
        presses += (downAt - firstDown) to (now - firstDown)
        downAt = -1L
        vibrator?.cancel()
        showStatus()
    }

    private fun pattern() = MyBuzzes.patternFrom(presses)

    private fun statusText(): String {
        val pattern = pattern()
        if (pattern.isEmpty()) return getString(R.string.make_buzz_empty)
        return resources.getQuantityString(R.plurals.make_buzz_status, presses.size, presses.size, seconds(pattern))
    }

    private fun showStatus() {
        status?.text = statusText()
    }

    private fun seconds(pattern: LongArray) = String.format(Locale.US, "%.1f s", MyBuzzes.lengthOf(pattern) / 1000f)

    private fun play() {
        val pattern = pattern()
        if (pattern.isEmpty()) toast(R.string.make_buzz_tap_first) else buzz(pattern)
    }

    private fun buzz(timings: LongArray) {
        val engine = vibrator ?: return
        if (!engine.hasVibrator()) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        engine.cancel()
        @Suppress("DEPRECATION")
        engine.vibrate(VibrationEffect.createWaveform(timings, -1), attributes)
    }

    private fun askName() {
        val pattern = pattern()
        if (pattern.isEmpty()) {
            toast(R.string.make_buzz_tap_first)
            return
        }
        if (buzzes.all().size >= MyBuzzes.MOST) {
            toast(getString(R.string.make_buzz_too_many, MyBuzzes.MOST))
            return
        }
        val input = AppCompatEditText(this).apply {
            setText(getString(R.string.make_buzz_default_name, buzzes.all().size + 1))
            selectAll()
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val box = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(R.string.make_buzz_save) { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty().ifEmpty { getString(R.string.make_buzz_default_name, buzzes.all().size + 1) }
                save(name, pattern)
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply { setupDialogStuff(box, this, R.string.make_buzz_name_title) { dialog -> dialog.showKeyboard(input) } }
    }

    /** Saves the buzz and picks it: for the chat this was opened from, or for all texts. */
    private fun save(name: String, pattern: LongArray) {
        val id = buzzes.add(name, pattern)
        if (forThread > 0) {
            PersonSounds(applicationContext).setBuzz(forThread, id, chatName)
        } else {
            config.defaultBuzz = id
            PersonSounds.forgetOldDefaults(applicationContext)
        }
        toast(getString(R.string.buzz_set, name))
        finish()
    }

    /** One of your buzzes: feel it, or take it off the lists. */
    private fun offer(buzz: MyBuzzes.Buzz) {
        ChoicesDialog(this, buzz.name, null, listOf(getString(R.string.make_buzz_play), getString(R.string.make_buzz_delete))) { index ->
            if (index == 0) {
                buzz(buzz.pattern)
            } else {
                ChoicesDialog(
                    this,
                    getString(R.string.make_buzz_delete_title, buzz.name),
                    getString(R.string.make_buzz_delete_detail),
                    listOf(getString(R.string.make_buzz_delete)),
                ) {
                    buzzes.remove(buzz.id)
                    build()
                }
            }
        }
    }

    companion object {
        private const val EXTRA_THREAD = "thread"
        private const val EXTRA_CHAT_NAME = "chat_name"
        private const val HOLD_MILLIS = 8_000L
        private const val PAD_HEIGHT_DP = 220
        private const val PAD_RADIUS_DP = 28
        private const val PAD_TEXT_SP = 22f
        private const val MARGIN_DP = 16
        private const val PRESSED_ALPHA = 0.7f

        /** Makes a buzz for all texts. */
        fun forAllTexts(context: Context) = Intent(context, BuzzMakerActivity::class.java)

        /** Makes a buzz for one chat. */
        fun forChat(context: Context, threadId: Long, chatName: String) = Intent(context, BuzzMakerActivity::class.java)
            .putExtra(EXTRA_THREAD, threadId)
            .putExtra(EXTRA_CHAT_NAME, chatName)
    }
}
