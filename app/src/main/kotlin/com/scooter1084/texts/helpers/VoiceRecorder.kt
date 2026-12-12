package com.scooter1084.texts.helpers

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/**
 * Records a short voice note from the microphone into a small file that fits in a picture text (MMS).
 * Only records between [start] and [finish]/[cancel], and only while the user is holding the button.
 */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    /** How long the current recording has been running, in milliseconds. */
    val elapsedMillis: Long get() = if (isRecording) SystemClock.elapsedRealtime() - startedAt else 0L

    /** Starts recording into [target]. Returns false if the microphone could not be opened. */
    @Suppress("DEPRECATION")
    fun start(target: File): Boolean {
        cancel()
        var created: MediaRecorder? = null
        return try {
            created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
            created.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                // AMR is the voice format every phone and carrier accepts in a picture text, and it is tiny
                setOutputFormat(MediaRecorder.OutputFormat.AMR_NB)
                setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
                setMaxDuration(MAX_MILLIS)
                setOutputFile(target.absolutePath)
                prepare()
                start()
            }
            recorder = created
            file = target
            startedAt = SystemClock.elapsedRealtime()
            true
        } catch (_: Exception) {
            // give the microphone back even though recording never started
            try {
                created?.release()
            } catch (_: Exception) {
            }
            recorder = null
            file = null
            target.delete()
            false
        }
    }

    /** Stops and returns the finished file, or null if it was too short or failed. */
    fun finish(): File? {
        val length = elapsedMillis
        val target = file
        val stoppedCleanly = stop()
        if (target == null) return null
        if (!stoppedCleanly || length < MIN_MILLIS || target.length() == 0L) {
            target.delete()
            return null
        }
        return target
    }

    /** Stops and throws the recording away. */
    fun cancel() {
        val target = file
        stop()
        target?.delete()
    }

    private fun stop(): Boolean {
        val current = recorder ?: return false
        recorder = null
        file = null
        return try {
            current.stop()
            true
        } catch (_: Exception) {
            false
        } finally {
            current.release()
        }
    }

    companion object {
        const val MAX_MILLIS = 60_000
        const val MIN_MILLIS = 700L
    }
}
