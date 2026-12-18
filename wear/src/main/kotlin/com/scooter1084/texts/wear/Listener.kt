package com.scooter1084.texts.wear

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Scooter Texts' own listening, so the app decides when the mic is open: it closes about a
 * second after you stop talking, the moment any button is tapped, or (press and hold) the moment
 * your finger comes off the mic. The words themselves still come from the watch's speech engine.
 * Only used on the main thread.
 */
class Listener(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var recognizer: SpeechRecognizer? = null

    /** The words kept so far. */
    var said by mutableStateOf("")
        private set

    /** The words being heard right now, not settled yet. */
    var hearing by mutableStateOf("")
        private set

    /** True while the mic is open. */
    var listening by mutableStateOf(false)
        private set

    /** How loud it is right now, 0 to 1, for the mic button. */
    var level by mutableFloatStateOf(0f)
        private set

    /** The speech engine had a problem (not just "nothing was said"). */
    var trouble by mutableStateOf(false)
        private set

    /** True while a finger is held on the mic: it listens until it comes off. */
    var holding = false
        private set

    /** How it was used last time: press and hold, or tap. The screen opens the same way. */
    var holdToTalk: Boolean
        get() = prefs.getBoolean(KEY_HOLD, false)
        set(value) = prefs.edit().putBoolean(KEY_HOLD, value).apply()

    /** Runs once the last words are in, after [stop]. */
    private var afterStop: (() -> Unit)? = null
    private var stopping = false

    private val pauseOver = Runnable { if (listening && !holding) stop() }
    private val gaveUpWaiting = Runnable { settle() }

    fun start(hold: Boolean) {
        holding = hold
        trouble = false
        if (listening || stopping) return
        buzz()
        open()
        // nothing said at all for a while: stop rather than keep listening to the room
        waitForPause(NOTHING_SAID_MILLIS)
    }

    /** The finger came off the mic quickly: it was a tap, so keep listening until a pause. */
    fun letGo() {
        holding = false
        if (listening) waitForPause(if (hearing.isBlank()) NOTHING_SAID_MILLIS else PAUSE_MILLIS)
    }

    /**
     * Closes the mic now. The words heard so far come in a moment later (the engine's last,
     * best guess) and then [then] runs. If the engine is slow, what was on screen is kept.
     */
    fun stop(then: (() -> Unit)? = null) {
        holding = false
        main.removeCallbacks(pauseOver)
        if (!listening) {
            if (stopping) afterStop = combine(afterStop, then) else then?.invoke()
            return
        }
        afterStop = then
        stopping = true
        listening = false
        level = 0f
        buzz()
        try {
            recognizer?.stopListening()
        } catch (_: Exception) {
            settle()
            return
        }
        main.postDelayed(gaveUpWaiting, LAST_WORDS_MILLIS)
    }

    /** Closes the mic and throws away what was being heard. */
    fun cancel() {
        main.removeCallbacks(pauseOver)
        main.removeCallbacks(gaveUpWaiting)
        holding = false
        afterStop = null
        stopping = false
        if (listening) buzz()
        listening = false
        hearing = ""
        level = 0f
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    /** Takes off the last word. */
    fun removeLastWord() {
        said = said.trimEnd().let { words -> if (' ' in words) words.substringBeforeLast(' ') else "" }
    }

    /** Adds words typed on the keyboard after the spoken ones. */
    fun add(words: String) {
        keep(words)
    }

    fun release() {
        cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun open() {
        val engine = recognizer ?: SpeechRecognizer.createSpeechRecognizer(app).also {
            it.setRecognitionListener(callbacks)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
            // asks the engine to end soon after a pause too (some engines ignore this; the timer here doesn't)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MILLIS)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MILLIS)
        hearing = ""
        listening = true
        engine.startListening(intent)
    }

    private fun waitForPause(millis: Long) {
        main.removeCallbacks(pauseOver)
        main.postDelayed(pauseOver, millis)
    }

    private fun keep(words: String?) {
        val clean = words?.trim().orEmpty()
        if (clean.isNotEmpty()) said = "$said $clean".trim()
    }

    /** The engine finished (or gave up): keep its words, then go on listening if a finger is still held. */
    private fun finished(words: String?) {
        // already over (cancelled, or the wait for the last words ran out): nothing more to do
        if (!listening && !stopping) return
        main.removeCallbacks(gaveUpWaiting)
        keep(words ?: hearing)
        hearing = ""
        level = 0f
        if (stopping) {
            settle(keepHearing = false)
            return
        }
        listening = false
        if (holding) {
            // the engine ended on a pause while the mic is still held: carry on
            main.post { if (holding && !listening && !stopping) open() }
        } else {
            main.removeCallbacks(pauseOver)
            buzz()
        }
    }

    /** Ends a [stop]: keeps what was on screen if the engine's words didn't come, then runs what was waiting. */
    private fun settle(keepHearing: Boolean = true) {
        main.removeCallbacks(gaveUpWaiting)
        if (keepHearing) {
            keep(hearing)
            hearing = ""
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
            }
        }
        stopping = false
        listening = false
        val next = afterStop
        afterStop = null
        next?.invoke()
    }

    private fun buzz() {
        try {
            app.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        } catch (_: Exception) {
        }
    }

    private fun combine(first: (() -> Unit)?, second: (() -> Unit)?): (() -> Unit)? = when {
        first == null -> second
        second == null -> first
        else -> ({ first(); second() })
    }

    private val callbacks = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (listening) level = ((rmsdB - QUIET_DB) / (LOUD_DB - QUIET_DB)).coerceIn(0f, 1f)
        }

        override fun onEndOfSpeech() {
            level = 0f
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (words.isBlank()) return
            hearing = words
            // each new word pushes back the cut-off; a second or so of quiet ends it
            if (listening && !holding) waitForPause(PAUSE_MILLIS)
        }

        override fun onResults(results: Bundle?) {
            finished(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
        }

        override fun onError(error: Int) {
            val nothingHeard = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (!nothingHeard && error != SpeechRecognizer.ERROR_CLIENT) {
                trouble = true
                holding = false
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED) {
                    // start fresh next time
                    recognizer?.destroy()
                    recognizer = null
                }
            }
            finished(null)
        }
    }

    companion object {
        private const val PREFS = "listening"
        private const val KEY_HOLD = "hold_to_talk"

        /** Quiet this long after words ends the listening. */
        private const val PAUSE_MILLIS = 1100L

        /** Nothing said at all for this long ends it too. */
        private const val NOTHING_SAID_MILLIS = 6000L

        /** How long to wait for the engine's last words after the mic closes. */
        private const val LAST_WORDS_MILLIS = 1500L
        private const val QUIET_DB = -2f
        private const val LOUD_DB = 10f

        /** True when the watch has a speech engine Scooter Texts can use itself. */
        fun available(context: Context) = try {
            SpeechRecognizer.isRecognitionAvailable(context)
        } catch (_: Exception) {
            false
        }

        fun micAllowed(context: Context) =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}
