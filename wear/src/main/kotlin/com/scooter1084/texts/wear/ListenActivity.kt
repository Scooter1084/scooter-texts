package com.scooter1084.texts.wear

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scooter's own listening screen, the same as Scooter Household's: an orange mic that pulses with your voice, the
 * words as they're heard, Done (keep what's heard) and ✕ (cancel). It uses the watch's speech engine directly (on the
 * watch itself when it can) and answers like Google's voice pop-up did (RESULT_OK with RecognizerIntent.EXTRA_RESULTS).
 * When the watch can't listen this way it falls back to that pop-up. What's heard is never sent from here: it goes
 * back to the screen with the Send button.
 */
class ListenActivity : Activity() {
    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    private var onDeviceFailed = false
    private var heardAnything = false
    private var finished = false
    private var prompt = ""
    private var words = ""
    /** What earlier listening rounds caught, when a sentence stopped on "to", "and"… and it kept listening. */
    private var kept = ""
    private var rounds = 0
    private var doneTapped = false
    private var buzzed = false
    /** In front right now. It only ever listens while it is. */
    private var resumed = false
    /** Should be listening (as soon as it's in front): not while the pop-up is up or after "I didn't catch that". */
    private var wanted = false
    /** The engine has been asked for its final words (Done, or it went quiet). */
    private var wrapping = false
    /** Showing "I didn't catch that" with Try again. */
    private var caughtNothing = false
    /** A finger is held on the mic: it listens until it comes off, through any pause. */
    private var holding = false
    /** Stopped by ⌫ (or the keyboard): the words stay, and a tap on the mic listens again. */
    private var paused = false
    private var demo = false
    private lateinit var mic: View
    private lateinit var halo: View
    private lateinit var heard: TextView
    private lateinit var hint: TextView
    private lateinit var done: TextView
    private val main = Handler(Looper.getMainLooper())
    // The watchdogs: without them an engine that stops answering would leave this screen "listening" for good.
    private val readyWatch = Runnable { notReady() }
    private val quietWatch = Runnable { wentQuiet() }
    private val finalWatch = Runnable { noAnswer() }
    private val closeMissed = Runnable { giveUp() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prompt = intent.getStringExtra(EXTRA_PROMPT).orEmpty().ifEmpty { getString(R.string.listening) }
        val isTestBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        demo = isTestBuild && intent.getBooleanExtra("demo", false)
        val metrics = resources.displayMetrics
        val size = min(metrics.widthPixels, metrics.heightPixels)
        fun part(share: Float) = (size * share).roundToInt()

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(part(0.12f), part(0.05f), part(0.12f), part(0.05f))
        }

        // ✕ and Done are at least a fingertip; what they grow by comes off the mic's box, so the page stays the same height
        val cancelSize = RoundFit.tapAtLeast(this, part(0.13f))
        val doneHeight = RoundFit.tapAtLeast(this, part(0.13f))
        val grown = (cancelSize - part(0.13f)) + (doneHeight - part(0.13f))

        // ✕ cancel, ⌫ take off the last word, ⌨ carry on with the keyboard: each one stops the listening at once
        fun roundButton(symbol: String, description: Int, onTap: () -> Unit) = TextView(this).apply {
            text = symbol
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.06f)
            background = circle(0x1FFFFFFF)
            contentDescription = getString(description)
            setOnClickListener { onTap() }
        }
        val cancel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val gap = part(0.025f)
            addView(roundButton("✕", R.string.cancel) { giveUp() }, LinearLayout.LayoutParams(cancelSize, cancelSize))
            addView(roundButton("⌫", R.string.remove_word) { removeLastWord() }, LinearLayout.LayoutParams(cancelSize, cancelSize).apply { marginStart = gap })
            addView(roundButton("⌨", R.string.keyboard) { openKeyboard() }, LinearLayout.LayoutParams(cancelSize, cancelSize).apply { marginStart = gap })
        }
        page.addView(cancel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, cancelSize).apply { bottomMargin = part(0.03f) })

        // the mic: an orange circle with a soft orange halo; both grow a little with your voice
        val micBox = FrameLayout(this)
        val micBoxHeight = max(part(0.2f), part(0.32f) - grown)
        val haloSize = min(part(0.27f), micBoxHeight)
        val micSize = (haloSize * 0.74f).roundToInt()
        halo = View(this).apply { background = circle(HALO) }
        micBox.addView(halo, FrameLayout.LayoutParams(haloSize, haloSize, Gravity.CENTER))
        mic = TextView(this).apply {
            text = "🎙"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, micSize * 0.425f)
            background = circle(ORANGE)
            // a tap: after "I didn't catch that" (or ⌫) it listens again. Held down: it listens only while your finger
            // is on it, the best way to keep other people's voices out.
            setOnTouchListener(micTouch)
        }
        micBox.addView(mic, FrameLayout.LayoutParams(micSize, micSize, Gravity.CENTER))
        page.addView(micBox, LinearLayout.LayoutParams(part(0.36f), micBoxHeight))

        heard = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.058f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            // a box of a set height: a longer sentence gets smaller letters, and past that only its newest words show
            try {
                setAutoSizeTextTypeUniformWithConfiguration((size * 0.04f).roundToInt(), (size * 0.058f).roundToInt(), 1, TypedValue.COMPLEX_UNIT_PX)
            } catch (_: RuntimeException) {
                // a screen too small for those sizes: the full size stays, cut to the box
            }
            text = getString(R.string.getting_ready)
        }
        page.addView(heard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, part(0.16f)))

        hint = TextView(this).apply {
            setTextColor(0xFFC9B8AC.toInt())
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, RoundFit.textAtLeast(this@ListenActivity, size * 0.042f))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        page.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        done = TextView(this).apply {
            text = getString(R.string.done)
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.055f)
            background = GradientDrawable().apply {
                setColor(ORANGE)
                cornerRadius = doneHeight / 2f
            }
            setOnClickListener { stop() }
        }
        page.addView(done, LinearLayout.LayoutParams(part(0.42f), doneHeight).apply { topMargin = part(0.04f) })

        // the dark background stays edge to edge on its own layer, even if the page shrinks a little to keep a button whole
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        RoundFit.keepInside(page, cancel, done)

        // a test build can show the screen without listening, to check how it looks
        if (demo) {
            heard.text = prompt
            return
        }
        // it starts listening when this screen is in front (onResume), never before
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            wanted = true
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != ASK_MIC) return
        // no microphone for Scooter Texts: Google's pop-up still listens with its own
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            wanted = true
            if (resumed && recognizer == null) start()
        } else {
            popup()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (!wanted || finished || recognizer != null) return
        // back in front after being covered: it listens again, keeping the words heard before
        if (words.isEmpty()) heard.text = getString(R.string.getting_ready) else showWords(words, getString(R.string.keep_going))
        start()
    }

    private fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            popup()
            return
        }
        try {
            // on the watch itself when it can: quicker, and the words don't leave the watch
            onDevice = !onDeviceFailed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
            recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(this) else SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(listener)
            hear()
        } catch (_: RuntimeException) {
            popup()
        }
    }

    /** One round of listening, with a watch on it: an engine that never says it's ready can't leave this screen waiting. */
    private fun hear() {
        wrapping = false
        recognizer?.startListening(listening())
        watchFor(readyWatch, if (onDevice) READY_MS else READY_REGULAR_MS)
    }

    private fun watchFor(watchdog: Runnable, millis: Long) {
        stopWatching()
        main.postDelayed(watchdog, millis)
    }

    private fun stopWatching() {
        main.removeCallbacks(readyWatch)
        main.removeCallbacks(quietWatch)
        main.removeCallbacks(finalWatch)
    }

    /** The engine never said it was ready. */
    private fun notReady() {
        if (finished || recognizer == null) return
        if (words.isNotEmpty()) {
            deliver(words)
            return
        }
        if (onDevice && regularInstead()) return
        missed()
    }

    /** The watch's own engine didn't work: the regular one, once. False when that can't start either. */
    private fun regularInstead(): Boolean {
        destroyRecognizer()
        onDevice = false
        onDeviceFailed = true
        return try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(listener)
            hear()
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    /** Nothing new for a while: ask the engine for what it has, as Done does. */
    private fun wentQuiet() {
        if (finished || recognizer == null) return
        wrapping = true
        if (heardAnything) showWords(words, getString(R.string.one_moment))
        watchFor(finalWatch, FINAL_MS)
        try {
            recognizer?.stopListening()
        } catch (_: RuntimeException) {
            noAnswer()
        }
    }

    /** The final words never came: what was heard so far is the text; with nothing heard, it says so. */
    private fun noAnswer() {
        if (finished) return
        if (words.isNotEmpty()) deliver(words) else missed()
    }

    /** Nothing was caught: the microphone is let go, and one tap tries again. */
    private fun missed() {
        if (finished) return
        stopWatching()
        destroyRecognizer()
        wanted = false
        caughtNothing = true
        listOf(mic, halo).forEach {
            it.scaleX = 1f
            it.scaleY = 1f
        }
        showWords(getString(R.string.didnt_catch), "")
        done.text = getString(R.string.try_again)
        // the screen is kept on here, so it doesn't wait forever: it closes by itself, the same as ✕
        main.removeCallbacks(closeMissed)
        main.postDelayed(closeMissed, MISSED_MS)
    }

    /** Try again (or the mic) after "I didn't catch that": a fresh start. */
    private fun tryAgain() {
        main.removeCallbacks(closeMissed)
        caughtNothing = false
        doneTapped = false
        heardAnything = false
        buzzed = false
        rounds = 0
        kept = ""
        words = ""
        done.text = getString(R.string.done)
        showWords(getString(R.string.getting_ready), "")
        wanted = true
        if (resumed && recognizer == null) start()
    }

    /** Free speech, words as they come, a few guesses, and room for a short pause mid-sentence. */
    private fun listening(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, GUESSES)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (finished || recognizer == null) return
            if (!heardAnything && words.isEmpty()) heard.text = prompt
            // a short buzz the first time it's ready, so you know to start talking
            if (!buzzed) {
                buzzed = true
                buzz()
            }
            if (!wrapping) waitForQuiet()
        }

        override fun onBeginningOfSpeech() {
            if (!finished && recognizer != null && !wrapping) waitForQuiet()
        }

        override fun onRmsChanged(rmsdB: Float) {
            // roughly -2 (quiet) to 10 (loud): the mic grows up to 45% with your voice
            val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            mic.scaleX = 1f + level * 0.45f
            mic.scaleY = 1f + level * 0.45f
            halo.scaleX = 1f + level * 0.3f
            halo.scaleY = 1f + level * 0.3f
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (finished || recognizer == null) return
            if (heardAnything && !unfinished(words)) showWords(words, getString(R.string.one_moment))
            watchFor(finalWatch, FINAL_MS)
        }

        override fun onError(error: Int) {
            if (finished || recognizer == null) return
            stopWatching()
            // the watch's own engine can't do it (language not downloaded, busy): the regular one, once
            if (onDevice && !heardAnything && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                if (!regularInstead()) popup()
                return
            }
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                popup()
                return
            }
            // whatever was heard so far still counts; otherwise nothing was caught
            if (words.isNotEmpty()) deliver(words) else missed()
        }

        override fun onResults(results: Bundle?) {
            if (finished || recognizer == null) return
            stopWatching()
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val segment = list.firstOrNull()?.trim().orEmpty()
            val total = if (segment.isEmpty()) words else join(kept, segment)
            if (total.isBlank()) {
                missed()
                return
            }
            // stopped on "to", "and"…: a pause, not the end. Keep listening (twice at most) and add what comes next.
            // With the mic held down it always goes on, until the finger comes off.
            if (!doneTapped && (holding || (rounds < 2 && unfinished(total)))) {
                kept = total
                words = total
                rounds++
                showWords(total, getString(R.string.keep_going))
                try {
                    hear()
                    return
                } catch (_: RuntimeException) {
                    // what was heard is the text
                }
            }
            deliver(total.trim())
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (finished || recognizer == null) return
            val first = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (first.isNullOrEmpty()) return
            heardAnything = true
            words = join(kept, first)
            showWords(words, prompt)
            if (!wrapping) waitForQuiet()
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun showWords(text: String, under: String) {
        heard.text = newest(text)
        hint.text = under
        hint.visibility = if (under.isNotEmpty() && under != getString(R.string.listening)) View.VISIBLE else View.GONE
    }

    private fun buzz() {
        try {
            val vibrator = getSystemService(Vibrator::class.java)
            if (vibrator?.hasVibrator() == true) vibrator.vibrate(VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: RuntimeException) {
            // no buzz
        }
    }

    /** Done: stop listening and keep what was heard (the final words arrive in onResults). */
    private fun stop() {
        if (caughtNothing) {
            tryAgain()
            return
        }
        doneTapped = true
        if (recognizer == null && words.isNotBlank()) {
            // paused by ⌫: the words on screen are the text
            deliver(words.trim())
            return
        }
        if (recognizer == null || (words.isEmpty() && !heardAnything)) {
            giveUp()
            return
        }
        showWords(words, getString(R.string.one_moment))
        wrapping = true
        watchFor(finalWatch, FINAL_MS)
        try {
            recognizer?.stopListening()
        } catch (_: RuntimeException) {
            deliver(words)
        }
    }

    /** The quiet that ends it: a moment after words (longer after "to", "and"…), longer before anything is said. */
    private fun waitForQuiet() {
        if (holding) {
            main.removeCallbacks(quietWatch)
            return
        }
        watchFor(quietWatch, if (!heardAnything) NOTHING_SAID_MS else if (unfinished(words)) UNFINISHED_PAUSE_MS else PAUSE_MS)
    }

    private val micTouch = View.OnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                holding = true
                main.removeCallbacks(quietWatch)
                // not listening (after ⌫, or "I didn't catch that"): the press starts it
                if (caughtNothing) tryAgain() else if (paused) listenAgain()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val long = event.eventTime - event.downTime >= HOLD_MILLIS
                holding = false
                if (long && event.actionMasked == MotionEvent.ACTION_UP) {
                    stop()
                } else if (!finished && recognizer != null && !wrapping) {
                    waitForQuiet()
                }
                if (event.actionMasked == MotionEvent.ACTION_UP && !long) view.performClick()
            }
        }
        true
    }

    /** Stops listening now, keeping the words on screen (minus nothing): the mic or Done carries on from here. */
    private fun pauseHere(): Boolean {
        if (finished) return false
        stopWatching()
        destroyRecognizer()
        wanted = false
        paused = true
        wrapping = false
        kept = words
        listOf(mic, halo).forEach {
            it.scaleX = 1f
            it.scaleY = 1f
        }
        return true
    }

    /** ⌫: stop listening and take off the last word. A tap on the mic listens again and adds on. */
    private fun removeLastWord() {
        if (caughtNothing || !pauseHere()) return
        words = words.trimEnd().let { if (' ' in it) it.substringBeforeLast(' ') else "" }
        kept = words
        showWords(words.ifEmpty { prompt }, getString(R.string.tap_mic_to_go_on))
    }

    /** ⌨: stop listening and open the keyboard; what's typed goes after what was said. */
    private fun openKeyboard() {
        if (caughtNothing) {
            main.removeCallbacks(closeMissed)
            caughtNothing = false
            words = ""
            done.text = getString(R.string.done)
        }
        if (!pauseHere()) return
        showWords(words.ifEmpty { prompt }, getString(R.string.tap_mic_to_go_on))
        try {
            val input = android.app.RemoteInput.Builder(KEY_TYPED).build()
            val intent = androidx.wear.input.RemoteInputIntentHelper.createActionRemoteInputIntent()
            androidx.wear.input.RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
            if (words.isNotBlank()) androidx.wear.input.RemoteInputIntentHelper.putTitleExtra(intent, words)
            startActivityForResult(intent, KEYBOARD)
        } catch (_: ActivityNotFoundException) {
            // no keyboard on this watch: the words stay, with the mic and Done
        }
    }

    /** After ⌫ or the keyboard: listen again, adding to the words on screen. */
    private fun listenAgain() {
        paused = false
        doneTapped = false
        // nothing new heard yet: it waits for you to start talking before a pause can end it
        heardAnything = false
        buzzed = false
        rounds = 0
        wanted = true
        showWords(words.ifEmpty { getString(R.string.getting_ready) }, "")
        if (resumed && recognizer == null) start()
    }

    /** Hands the words back to the reply screen, which shows them with Send. Nothing is sent from here. */
    private fun deliver(text: String) {
        if (finished) return
        finished = true
        main.removeCallbacksAndMessages(null)
        setResult(RESULT_OK, Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text)))
        finish()
    }

    private fun giveUp() {
        if (finished) return
        finished = true
        main.removeCallbacksAndMessages(null)
        setResult(RESULT_CANCELED)
        finish()
    }

    /** The watch can't listen this way: Google's voice pop-up, its answer passed straight back. */
    private fun popup() {
        wanted = false
        stopWatching()
        destroyRecognizer()
        try {
            startActivityForResult(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt),
                POPUP,
            )
        } catch (_: ActivityNotFoundException) {
            giveUp()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == KEYBOARD) {
            val typed = data?.let { android.app.RemoteInput.getResultsFromIntent(it)?.getCharSequence(KEY_TYPED)?.toString() }?.trim()
            // typed words go after the spoken ones, and that's the text (it goes to the screen with Send)
            if (!typed.isNullOrEmpty()) deliver(join(words.trim(), typed))
            return
        }
        if (requestCode != POPUP) return
        finished = true
        setResult(resultCode, data)
        finish()
    }

    override fun onPause() {
        // leaving the screen, or covered by something else: the microphone is let go at once
        resumed = false
        stopWatching()
        if (recognizer != null) {
            destroyRecognizer()
            if (!finished) {
                if (doneTapped && words.isNotEmpty()) {
                    deliver(words)
                } else {
                    // it listens again when it's back in front and adds to what was heard
                    kept = words
                    wrapping = false
                    buzzed = false
                }
            }
        }
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        destroyRecognizer()
        super.onDestroy()
    }

    private fun destroyRecognizer() {
        val engine = recognizer ?: return
        try {
            engine.cancel()
        } catch (_: RuntimeException) {
        }
        try {
            engine.destroy()
        } catch (_: RuntimeException) {
        }
        recognizer = null
    }

    companion object {
        const val EXTRA_PROMPT = "prompt"
        private const val ORANGE = 0xFFFF7B1C.toInt()
        private const val HALO = 0x38FF7B1C
        private const val ASK_MIC = 61
        private const val POPUP = 62
        private const val READY_MS = 6000L
        private const val READY_REGULAR_MS = 8000L
        /** Nothing said at all: it stops after this. */
        private const val NOTHING_SAID_MS = 6000L
        /** Quiet this long after words ends it (it used to be 12 seconds, long enough to catch people nearby). */
        private const val PAUSE_MS = 1300L
        /** After a sentence that stopped on "to", "and"…, a little longer. */
        private const val UNFINISHED_PAUSE_MS = 3000L
        /** A press on the mic this long or longer is "hold to talk". */
        private const val HOLD_MILLIS = 400L
        private const val KEYBOARD = 63
        private const val KEY_TYPED = "typed"
        private const val FINAL_MS = 6000L
        private const val GUESSES = 5
        private const val MISSED_MS = 8000L

        /**
         * A text that stopped mid-way ("I'll be there at", "can you pick up the"): a pause wasn't the end, so it keeps
         * listening a little longer. If nothing more is said, what was heard is the text.
         */
        fun unfinished(text: String): Boolean {
            val t = text.lowercase(Locale.US).replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()
            if (t.isEmpty()) return false
            return Regex(".*\\b(for|to|at|a|an|the|and|or|but|with|about|my|your|of|from|because)$").matches(t)
        }

        private fun newest(text: String): String {
            if (text.length <= 80) return text
            val tail = text.substring(text.length - 78)
            val space = tail.indexOf(' ')
            return "…" + if (space in 0 until 24) tail.substring(space + 1) else tail
        }

        private fun join(first: String, second: String): String = when {
            first.isEmpty() -> second
            second.isEmpty() -> first
            else -> "$first $second"
        }

        private fun circle(color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }
}
