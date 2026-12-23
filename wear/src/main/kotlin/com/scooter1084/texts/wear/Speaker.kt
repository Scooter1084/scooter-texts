package com.scooter1084.texts.wear

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Reads one text out loud on the watch, and only when "Read it" is tapped. */
class Speaker(context: Context) {
    private val app = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null

    /** The text being read right now, or null. */
    var speaking by mutableStateOf<String?>(null)
        private set

    /** True when the watch turned out to have no reading voice. */
    var noVoice by mutableStateOf(false)
        private set

    fun toggle(text: String) {
        if (speaking == text) {
            stop()
            return
        }
        stop()
        speaking = text
        val engine = tts
        if (engine != null && ready) {
            say(engine, text)
            return
        }
        waiting = text
        if (engine == null) {
            tts = TextToSpeech(app) { status ->
                ready = status == TextToSpeech.SUCCESS
                val pending = waiting
                waiting = null
                val created = tts
                if (ready && created != null) {
                    created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            speaking = null
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            speaking = null
                        }
                    })
                    if (pending != null) say(created, pending)
                } else {
                    noVoice = true
                    speaking = null
                }
            }
        }
    }

    private fun say(engine: TextToSpeech, text: String) {
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "read-it") != TextToSpeech.SUCCESS) {
            speaking = null
        }
    }

    fun stop() {
        waiting = null
        speaking = null
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ready = false
    }
}
