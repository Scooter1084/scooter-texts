package com.scooter1084.texts.wear

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/** Plays one sound file at a time on the watch (its speaker, or earbuds connected to it): a voice note or Read it. */
class SoundPlayer(context: Context) {
    private val app = context.applicationContext
    private var player: MediaPlayer? = null

    /** What is playing right now (a name the caller picked), or null. */
    var playing by mutableStateOf<String?>(null)
        private set

    /** Plays [file] as [name]. False if it can't be played. */
    fun play(name: String, file: File): Boolean {
        stop()
        val created = MediaPlayer()
        return try {
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            created.setDataSource(file.path)
            created.setOnCompletionListener { done(it) }
            created.setOnErrorListener { mp, _, _ ->
                done(mp)
                true
            }
            created.prepare()
            created.start()
            player = created
            playing = name
            true
        } catch (_: Exception) {
            created.release()
            false
        }
    }

    private fun done(finished: MediaPlayer) {
        if (player === finished) {
            player = null
            playing = null
        }
        try {
            finished.release()
        } catch (_: Exception) {
        }
    }

    fun stop() {
        val current = player
        player = null
        playing = null
        try {
            current?.stop()
        } catch (_: Exception) {
        }
        try {
            current?.release()
        } catch (_: Exception) {
        }
    }
}

/**
 * "Read it" on the watch, in the voice picked on the phone (the phone makes the sound and the watch plays it). When the
 * phone can't be reached, or the phone's own voice is picked there, the watch's own voice reads instead. It only ever
 * reads when Read it is tapped.
 */
class Reader(context: Context, private val scope: CoroutineScope, private val sound: SoundPlayer, private val demo: Boolean = false) {
    private val app = context.applicationContext
    private val watchVoice = Speaker(app)
    private var job: Job? = null

    /** The words being made ready on the phone right now, or null. */
    var preparing by mutableStateOf<String?>(null)
        private set

    /** The words being read (or made ready) right now, or null. */
    val speaking: String?
        get() = preparing ?: sound.playing?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX) ?: watchVoice.speaking

    /** True when the phone couldn't make the voice and the watch has no reading voice either. */
    val noVoice get() = watchVoice.noVoice

    fun toggle(text: String) {
        if (speaking == text) {
            stop()
            return
        }
        stop()
        preparing = text
        job = scope.launch {
            val file = if (demo) {
                null
            } else {
                try {
                    PhoneMedia.say(app, text)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // no phone nearby, or it didn't answer: the watch's own voice reads it
                    null
                }
            }
            if (preparing != text) return@launch
            preparing = null
            if (file != null && sound.play(PREFIX + text, file)) return@launch
            watchVoice.toggle(text)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        preparing = null
        if (sound.playing?.startsWith(PREFIX) == true) sound.stop()
        watchVoice.stop()
    }

    fun shutdown() {
        stop()
        watchVoice.shutdown()
    }

    private companion object {
        const val PREFIX = "say:"
    }
}
