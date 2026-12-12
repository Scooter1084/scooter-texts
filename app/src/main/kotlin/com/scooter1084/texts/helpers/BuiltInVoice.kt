package com.scooter1084.texts.helpers

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * The voice built into the app for "Read it". It runs entirely on the phone: the voice files
 * are inside the app and nothing is sent anywhere. It is loaded the first time it is needed
 * and then kept ready, because loading takes a moment.
 */
object BuiltInVoice {
    private const val TAG = "ScooterReadIt"
    private const val DIR = "tts"
    private const val THREADS = 4
    private const val DRAIN_POLL_MILLIS = 40L
    private const val DRAIN_LIMIT_MILLIS = 60_000L

    /** How many voices the built-in voice pack has. */
    const val VOICE_COUNT = 8

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val turn = AtomicInteger(0)
    private var engine: OfflineTts? = null

    @Volatile
    private var broken = false

    @Volatile
    private var track: AudioTrack? = null

    /** False once the voice failed to load on this phone, so the phone's own voice is used instead. */
    val usable get() = !broken

    /**
     * Reads [text] out loud with voice number [voice] at [speed] (1.0 is normal).
     * [done] is always told on the main thread when it ends (also after Stop); false means the
     * built-in voice cannot run here, so use the phone's voice.
     */
    fun speak(context: Context, text: String, voice: Int, speed: Float, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        val mine = turn.incrementAndGet()
        stopSound()
        worker.execute {
            val ok = try {
                if (mine == turn.get()) read(app, text, voice, speed, mine)
                true
            } catch (e: Throwable) {
                // this one text could not be read: the phone's voice takes over for it
                Log.w(TAG, "built-in voice failed", e)
                false
            }
            main.post { done(ok) }
        }
    }

    /** Stops reading right away. */
    fun stop() {
        turn.incrementAndGet()
        stopSound()
    }

    private fun stopSound() {
        try {
            track?.apply {
                pause()
                flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun load(app: Context): OfflineTts {
        engine?.let { return it }
        val started = SystemClock.elapsedRealtime()
        try {
            piperPhonemizeInitialize(app)
        } catch (e: Throwable) {
            // a phone this voice cannot run on: remember that, so the phone's own voice is used from now on
            broken = true
            throw e
        }
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kitten = OfflineTtsKittenModelConfig(
                    model = "$DIR/model.onnx",
                    voices = "$DIR/voices.bin",
                    tokens = "$DIR/tokens.txt",
                ),
                numThreads = THREADS,
            ),
        )
        val loaded = try {
            OfflineTts(assetManager = app.assets, config = config)
        } catch (e: Throwable) {
            broken = true
            throw e
        }
        engine = loaded
        Log.i(TAG, "built-in voice loaded in ${SystemClock.elapsedRealtime() - started} ms")
        return loaded
    }

    private fun read(app: Context, text: String, voice: Int, speed: Float, mine: Int) {
        val tts = load(app)
        val started = SystemClock.elapsedRealtime()

        // turn the words into sounds; this handles names, numbers and words it has never seen
        val language = tts.lang().ifEmpty { "en-us" }
        val phonemes = piperPhonemizeText(text, language) ?: error("could not work out how to say the text")
        val sounds = try {
            Array(phonemes.numSentences) { phonemes.getPhonemes(it) }
        } finally {
            phonemes.close()
        }
        if (sounds.isEmpty()) return

        val rate = tts.sampleRate()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val player = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(format)
            .setBufferSizeInBytes(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = player
        var written = 0L
        var firstSound = -1L
        try {
            player.play()
            val config = GenerationConfig(sid = voice.coerceIn(0, VOICE_COUNT - 1), speed = speed)
            config.phonemeCodepoints = sounds
            // each sentence is played as soon as it is ready, so reading starts quickly
            tts.generateWithConfigAndCallback(text = "", config = config) { samples ->
                if (mine != turn.get()) {
                    0
                } else {
                    if (firstSound < 0) firstSound = SystemClock.elapsedRealtime() - started
                    val count = player.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    if (count > 0) written += count
                    if (mine == turn.get()) 1 else 0
                }
            }
            Log.i(TAG, "built-in voice: voice $voice, first sound after $firstSound ms, $written samples at $rate Hz")
            // let the last of the sound play out, unless Stop was tapped
            if (mine == turn.get() && written > 0) {
                player.stop()
                val limit = SystemClock.elapsedRealtime() + DRAIN_LIMIT_MILLIS
                while (mine == turn.get() && player.playbackHeadPosition < written && SystemClock.elapsedRealtime() < limit) {
                    Thread.sleep(DRAIN_POLL_MILLIS)
                }
            }
        } finally {
            if (track === player) track = null
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
    }
}
