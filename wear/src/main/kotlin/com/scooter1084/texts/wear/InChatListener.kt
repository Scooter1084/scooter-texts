package com.scooter1084.texts.wear

import android.content.Context
import android.content.Intent
import android.os.Build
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
 * Listening right in the chat: the words show as they're heard and go on the end of the draft, while the texts above
 * can still be scrolled. It keeps listening sentence after sentence until Pause (or a while of quiet), and 🎤 goes on
 * again later. It only ever fills the draft: nothing is sent from here.
 */
class InChatListener(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    /** Listening now. */
    var listening by mutableStateOf(false)
        private set

    /** The words of the sentence being said, before they go into the draft. */
    var heard by mutableStateOf("")
        private set

    /** How loud the voice is, 0 to 1 (the 🎤 grows a little with it). */
    var level by mutableFloatStateOf(0f)
        private set

    /** It stopped by itself because something went wrong: say so under the draft. */
    var stoppedByItself by mutableStateOf(false)
        private set

    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    private var onDeviceFailed = false
    private var buzzed = false
    private var onWords: (String) -> Unit = {}
    private var demo = false

    // without these an engine that stops answering would leave it "listening" for good
    private val readyWatch = Runnable { engineStuck() }
    private val quietWatch = Runnable { pause() }
    private val finalWatch = Runnable { engineStuck() }

    /** True when the watch can listen this way (otherwise the full-screen listening screen does it). */
    val canListenHere: Boolean
        get() = try {
            SpeechRecognizer.isRecognitionAvailable(app)
        } catch (_: RuntimeException) {
            false
        }

    /** Starts listening; [words] gets each sentence heard. False when the watch can't listen here. */
    fun start(words: (String) -> Unit): Boolean {
        onWords = words
        if (listening) return true
        stoppedByItself = false
        if (demo) {
            listening = true
            heard = DEMO_WORDS
            return true
        }
        if (!canListenHere) return false
        return try {
            // on the watch itself when it can: quicker, and the words don't leave the watch
            onDevice = !onDeviceFailed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
            recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(app) else SpeechRecognizer.createSpeechRecognizer(app)
            recognizer?.setRecognitionListener(listener)
            listening = true
            buzzed = false
            main.postDelayed(quietWatch, QUIET_MS)
            hear()
            true
        } catch (_: RuntimeException) {
            release()
            false
        }
    }

    /** A test build's made-up chats: listening shows made-up words and never opens the microphone. */
    fun pretend() {
        demo = true
    }

    /** Pause: the words heard so far go into the draft, and the microphone is let go. */
    fun pause() {
        if (!listening) return
        val words = heard.trim()
        stopEngine()
        if (words.isNotEmpty()) onWords(words)
    }

    /** Leaving the chat: stop at once, keeping what was heard. */
    fun release() {
        if (listening) pause() else stopEngine()
    }

    private fun hear() {
        recognizer?.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
        )
        main.removeCallbacks(readyWatch)
        main.postDelayed(readyWatch, if (onDevice) READY_MS else READY_REGULAR_MS)
    }

    /** Nothing new for a while, or the engine stopped answering: keep what was heard and stop. */
    private fun engineStuck() {
        if (!listening) return
        pause()
        stoppedByItself = true
    }

    private fun stopEngine() {
        main.removeCallbacks(readyWatch)
        main.removeCallbacks(quietWatch)
        main.removeCallbacks(finalWatch)
        listening = false
        heard = ""
        level = 0f
        val engine = recognizer ?: return
        recognizer = null
        try {
            engine.cancel()
        } catch (_: RuntimeException) {
        }
        try {
            engine.destroy()
        } catch (_: RuntimeException) {
        }
    }

    /** Still saying things: it waits longer before pausing by itself. */
    private fun stillTalking() {
        main.removeCallbacks(quietWatch)
        main.postDelayed(quietWatch, QUIET_MS)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!listening) return
            main.removeCallbacks(readyWatch)
            // a short buzz the first time it's ready, so you know to start talking
            if (!buzzed) {
                buzzed = true
                buzz()
            }
        }

        override fun onBeginningOfSpeech() {
            if (listening) stillTalking()
        }

        override fun onRmsChanged(rmsdB: Float) {
            // roughly -2 (quiet) to 10 (loud)
            level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (!listening) return
            main.removeCallbacks(finalWatch)
            main.postDelayed(finalWatch, FINAL_MS)
        }

        override fun onError(error: Int) {
            if (!listening) return
            main.removeCallbacks(readyWatch)
            main.removeCallbacks(finalWatch)
            // the watch's own engine can't do it (language not downloaded, busy): the regular one, once
            if (onDevice && heard.isEmpty() && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                regularInstead()
                return
            }
            when (error) {
                // a quiet moment: keep listening (it pauses by itself after a longer quiet)
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    val words = heard.trim()
                    heard = ""
                    if (words.isNotEmpty()) onWords(words)
                    nextSentence()
                }
                else -> engineStuck()
            }
        }

        override fun onResults(results: Bundle?) {
            if (!listening) return
            main.removeCallbacks(finalWatch)
            val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            val words = said.ifEmpty { heard.trim() }
            heard = ""
            if (words.isNotEmpty()) onWords(words)
            nextSentence()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!listening) return
            val first = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (first.isNullOrEmpty()) return
            heard = first
            stillTalking()
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    /** The sentence is in the draft: listen for the next one. */
    private fun nextSentence() {
        try {
            hear()
        } catch (_: RuntimeException) {
            engineStuck()
        }
    }

    private fun regularInstead() {
        val words = heard
        stopEngine()
        onDeviceFailed = true
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(app)
            recognizer?.setRecognitionListener(listener)
            onDevice = false
            listening = true
            heard = words
            main.postDelayed(quietWatch, QUIET_MS)
            hear()
        } catch (_: RuntimeException) {
            stopEngine()
            stoppedByItself = true
        }
    }

    private fun buzz() {
        try {
            val vibrator = app.getSystemService(Vibrator::class.java)
            if (vibrator?.hasVibrator() == true) vibrator.vibrate(VibrationEffect.createOneShot(BUZZ_MS, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: RuntimeException) {
            // no buzz
        }
    }

    private companion object {
        const val READY_MS = 6000L
        const val READY_REGULAR_MS = 8000L
        // a long quiet pauses listening by itself, keeping what was heard
        const val QUIET_MS = 15000L
        const val FINAL_MS = 6000L
        const val SILENCE_MS = 2000L
        const val BUZZ_MS = 70L
        const val DEMO_WORDS = "See you soon"
    }
}
