package com.scooter1084.texts.helpers

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Turns a voice note into words using the phone's own on-device speech recognizer.
 * Nothing leaves the phone. Needs Android 13 or newer and an on-device recognizer;
 * when the phone has none, [transcribe] reports [Result.NotAvailable] instead of sending audio anywhere.
 */
class VoiceTranscriber(private val context: Context) {
    sealed class Result {
        class Words(val text: String) : Result()
        object NoSpeech : Result()
        object NotAvailable : Result()
        object NeedsPermission : Result()
        object Failed : Result()
    }

    private val main = Handler(Looper.getMainLooper())
    private val running = mutableListOf<() -> Unit>()

    fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** Must be called on the main thread. [done] is called once, on the main thread. */
    fun transcribe(audio: Uri, done: (Result) -> Unit) {
        if (!isAvailable()) {
            done(Result.NotAvailable)
            return
        }

        val pipe = try {
            ParcelFileDescriptor.createPipe()
        } catch (_: Exception) {
            done(Result.Failed)
            return
        }
        val readEnd = pipe[0]
        val writeEnd = pipe[1]

        // decode the voice note to plain 16-bit sound on a side thread and feed it to the recognizer
        val format = try {
            openAudio(audio)
        } catch (_: Exception) {
            null
        }
        if (format == null) {
            readEnd.close()
            writeEnd.close()
            done(Result.Failed)
            return
        }
        val (extractor, trackFormat) = format
        val sampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        thread(name = "voice-note-decoder") { decodeTo(extractor, trackFormat, writeEnd) }

        val parts = mutableListOf<String>()
        var finished = false
        var recognizer: SpeechRecognizer? = null
        var timeout: Runnable? = null
        var cancelThis: (() -> Unit)? = null
        fun release() {
            recognizer?.destroy()
            recognizer = null
            try {
                readEnd.close()
            } catch (_: Exception) {
            }
            timeout?.let { main.removeCallbacks(it) }
            cancelThis?.let { running.remove(it) }
        }

        fun finish(result: Result) {
            if (finished) return
            finished = true
            release()
            done(result)
        }
        // cancelling stops quietly: the screen that asked is gone, so it is not called back
        val cancel = {
            if (!finished) {
                finished = true
                release()
            }
        }
        cancelThis = cancel
        running.add(cancel)

        val listener = object : RecognitionListener {
            override fun onResults(results: Bundle) {
                bestOf(results)?.let(parts::add)
                finish(if (parts.isEmpty()) Result.NoSpeech else Result.Words(parts.joinToString(" ")))
            }

            override fun onSegmentResults(segmentResults: Bundle) {
                bestOf(segmentResults)?.let(parts::add)
            }

            override fun onEndOfSegmentedSession() {
                finish(if (parts.isEmpty()) Result.NoSpeech else Result.Words(parts.joinToString(" ")))
            }

            override fun onError(error: Int) {
                finish(
                    when {
                        parts.isNotEmpty() -> Result.Words(parts.joinToString(" "))
                        error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Result.NeedsPermission
                        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Result.NoSpeech
                        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Result.NotAvailable
                        else -> Result.Failed
                    }
                )
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
                setRecognitionListener(listener)
                startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, channels)
                    // keep listening through pauses until the whole note has been heard
                    putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                })
            }
            val giveUp = Runnable { finish(if (parts.isEmpty()) Result.Failed else Result.Words(parts.joinToString(" "))) }
            timeout = giveUp
            main.postDelayed(giveUp, TIMEOUT_MILLIS)
        } catch (_: Exception) {
            finish(Result.Failed)
        }
    }

    fun cancel() {
        running.toList().forEach { it() }
        running.clear()
    }

    private fun bestOf(results: Bundle): String? =
        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun openAudio(audio: Uri): Pair<MediaExtractor, MediaFormat>? {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, audio, null)
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                extractor.selectTrack(index)
                return extractor to format
            }
        }
        extractor.release()
        return null
    }

    private fun decodeTo(extractor: MediaExtractor, format: MediaFormat, target: ParcelFileDescriptor) {
        var codec: MediaCodec? = null
        try {
            FileOutputStream(target.fileDescriptor).use { out ->
                codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply {
                    configure(format, null, null, 0)
                    start()
                }
                val decoder = codec!!
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val inIndex = decoder.dequeueInputBuffer(CODEC_WAIT_MICROS)
                        if (inIndex >= 0) {
                            val buffer = decoder.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIndex = decoder.dequeueOutputBuffer(info, CODEC_WAIT_MICROS)
                    if (outIndex >= 0) {
                        val buffer = decoder.getOutputBuffer(outIndex)!!.order(ByteOrder.LITTLE_ENDIAN)
                        val bytes = ByteArray(info.size)
                        buffer.position(info.offset)
                        buffer.get(bytes)
                        out.write(bytes)
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                out.flush()
            }
        } catch (_: Exception) {
            // the recognizer sees the end of the sound and reports whatever it heard
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
            try {
                target.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val CODEC_WAIT_MICROS = 10_000L
        private const val TIMEOUT_MILLIS = 90_000L
    }
}

/** Remembers the words of voice notes that were already turned into text, so it is done only once. */
class Transcripts(context: Context) {
    private val prefs = context.getSharedPreferences("voice_transcripts", Context.MODE_PRIVATE)
    fun get(uri: Uri): String? = prefs.getString(uri.toString(), null)
    fun put(uri: Uri, text: String) = prefs.edit().putString(uri.toString(), text).apply()
}
