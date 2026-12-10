package com.scooter1084.texts.helpers

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Reads one text aloud with the phone's own voice engine (no internet needed).
 * It only ever speaks when the user taps "Read it": nothing is read automatically.
 */
class ReadAloud(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var isReady = false
    private var waiting: Pair<String, (Boolean) -> Unit>? = null
    private var onDone: ((Boolean) -> Unit)? = null

    /** True while a text is being read out loud. */
    var isSpeaking = false
        private set

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            main.post {
                isReady = status == TextToSpeech.SUCCESS
                val pending = waiting
                waiting = null
                if (pending != null) {
                    if (isReady) speak(pending.first, pending.second) else pending.second(false)
                }
            }
        }.apply {
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    main.post { this@ReadAloud.isSpeaking = true }
                }

                override fun onDone(utteranceId: String?) = finished(true)

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finished(false)

                override fun onError(utteranceId: String?, errorCode: Int) = finished(false)

                override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(true)
            })
        }
    }

    /** Reads [text] out loud. [done] is told whether it was read (false if the phone has no voice). */
    fun speak(text: String, done: (Boolean) -> Unit) {
        val tts = engine ?: return done(false)
        if (!isReady) {
            waiting = text to done
            return
        }
        stop()
        onDone = done
        val locale = Locale.getDefault()
        if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) tts.language = locale
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), UTTERANCE_ID)
        if (result != TextToSpeech.SUCCESS) finished(false)
    }

    fun stop() {
        waiting = null
        if (isSpeaking) engine?.stop()
        isSpeaking = false
    }

    fun shutdown() {
        stop()
        onDone = null
        engine?.shutdown()
        engine = null
    }

    private fun finished(ok: Boolean) {
        main.post {
            isSpeaking = false
            val callback = onDone
            onDone = null
            callback?.invoke(ok)
        }
    }

    companion object {
        private const val UTTERANCE_ID = "scooter_read_it"
    }
}
