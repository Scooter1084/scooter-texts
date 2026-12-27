package com.scooter1084.texts.helpers

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Reads one text aloud, with the voice built into the app or, if that is switched off or cannot
 * run on this phone, the phone's own voice engine. Neither needs the internet.
 * It only ever speaks when the user taps "Read it": nothing is read automatically.
 */
class ReadAloud(context: Context) {
    private val app = context.applicationContext
    private val choice = ReadItVoice(app)
    private var builtInSpeaking = false
    private var builtInTurn = 0
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var isReady = false
    private var waiting: Pair<String, (Boolean) -> Unit>? = null
    private var onDone: ((Boolean) -> Unit)? = null
    private var currentId: String? = null
    private var readings = 0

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
            // the phone's own voice follows the AI assistant volume too, same as the built-in voices
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    main.post { this@ReadAloud.isSpeaking = true }
                }

                override fun onDone(utteranceId: String?) = finished(utteranceId, true)

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finished(utteranceId, false)

                override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId, false)

                override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId, true)
            })
        }
    }

    /** Reads [text] out loud. [done] is told whether it was read (false if the phone has no voice). */
    fun speak(text: String, done: (Boolean) -> Unit) {
        val voice = choice.voice
        if (voice != ReadItVoice.PHONE && BuiltInVoice.usable) {
            stop()
            isSpeaking = true
            builtInSpeaking = true
            val mine = ++builtInTurn
            BuiltInVoice.speak(app, text, voice, choice.speedValue) { ok ->
                val current = mine == builtInTurn
                if (current) {
                    builtInSpeaking = false
                    isSpeaking = false
                }
                // if the built-in voice cannot run on this phone, the phone's own voice reads instead
                if (!ok && current) speakWithPhoneVoice(text, done) else done(true)
            }
            return
        }
        speakWithPhoneVoice(text, done)
    }

    private fun speakWithPhoneVoice(text: String, done: (Boolean) -> Unit) {
        val tts = engine ?: return done(false)
        if (!isReady) {
            waiting = text to done
            return
        }
        stopPhoneVoice()
        onDone = done
        // every reading has its own name, so a late signal from an earlier one is ignored
        val id = UTTERANCE_ID + (++readings)
        currentId = id
        val locale = Locale.getDefault()
        if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) tts.language = locale
        // the speed picked in Read it voice counts for the phone's own voice too
        tts.setSpeechRate(choice.phoneSpeedValue)
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        if (result != TextToSpeech.SUCCESS) finished(id, false)
    }

    fun stop() {
        if (builtInSpeaking) {
            builtInSpeaking = false
            builtInTurn++
            BuiltInVoice.stop()
        }
        stopPhoneVoice()
    }

    private fun stopPhoneVoice() {
        waiting = null
        // the reading being stopped is told so now; its late "stopped" signal must not reach the next one
        val stopped = onDone
        onDone = null
        currentId = null
        if (isSpeaking) engine?.stop()
        isSpeaking = false
        stopped?.invoke(true)
    }

    fun shutdown() {
        // the screen is going away: nobody is told
        onDone = null
        stop()
        engine?.shutdown()
        engine = null
    }

    private fun finished(id: String?, ok: Boolean) {
        main.post {
            if (id == null || id != currentId) return@post
            currentId = null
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
