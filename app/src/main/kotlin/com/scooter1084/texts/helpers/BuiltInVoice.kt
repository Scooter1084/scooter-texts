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
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The voices built into the app for "Read it". They run entirely on the phone: the voice files
 * are inside the app and nothing is sent anywhere. There are two voice packs: the small quick
 * one (Kitten, voices 0 to 7) and the bigger, more natural one (Kokoro, voices [NATURAL_FIRST]
 * and up). A pack is loaded the first time it is needed and then kept ready, because loading
 * takes a moment; only one pack is kept in memory at a time.
 */
object BuiltInVoice {
    private const val TAG = "ScooterReadIt"
    private const val DIR = "tts"
    private const val NATURAL_DIR = "tts-natural"
    private const val THREADS = 4
    private const val DRAIN_POLL_MILLIS = 40L
    private const val DRAIN_LIMIT_MILLIS = 60_000L
    private const val STILL_MILLIS = 400L
    /** How long making the watch's sound may take. */
    private const val MAKE_LIMIT_SECONDS = 30L

    /** How many voices the small built-in voice pack has. */
    const val VOICE_COUNT = 8

    /** The natural voices are saved as this number plus the voice's place in the pack. */
    const val NATURAL_FIRST = 100

    /** The English natural voices: American women, American men, British women, British men. */
    const val NATURAL_COUNT = 28
    private const val FIRST_BRITISH = 20

    fun isNatural(voice: Int) = voice >= NATURAL_FIRST && voice < NATURAL_FIRST + NATURAL_COUNT

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val turn = AtomicInteger(0)
    private var engine: OfflineTts? = null
    private var engineIsNatural = false

    @Volatile
    private var broken = false

    @Volatile
    private var naturalBroken = false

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

    /**
     * Gets voice number [voice] ready in the background (a text's choices are showing, so Read it may be next), so
     * reading starts sooner. Loading happens once; after that it stays ready.
     */
    fun warmUp(context: Context, voice: Int) {
        if (broken || voice < 0) return
        val natural = isNatural(voice)
        if (natural && naturalBroken) return
        if (engine != null && engineIsNatural == natural) return
        val app = context.applicationContext
        worker.execute {
            try {
                load(app, natural)
            } catch (_: Throwable) {
                // Read it finds out for itself, and the phone's own voice reads instead
            }
        }
    }

    /**
     * Makes the sound of [text] with voice number [voice] at [speed] without playing it, for the watch to play (the
     * voice can't run on a watch). Gives the sound and how many samples a second it has, or null when the voice
     * can't run here. Waits for a text being read on the phone to finish. Not on the main thread.
     */
    fun makeSound(context: Context, text: String, voice: Int, speed: Float): Pair<FloatArray, Int>? {
        if (broken) return null
        if (isNatural(voice) && naturalBroken) return null
        val app = context.applicationContext
        return try {
            worker.submit<Pair<FloatArray, Int>?> { sound(app, text, voice, speed) }.get(MAKE_LIMIT_SECONDS, TimeUnit.SECONDS)
        } catch (e: Throwable) {
            Log.w(TAG, "built-in voice could not make the watch's sound", e)
            null
        }
    }

    private fun sound(app: Context, text: String, voice: Int, speed: Float): Pair<FloatArray, Int>? {
        val natural = isNatural(voice)
        val tts = load(app, natural)
        val speaker = if (natural) voice - NATURAL_FIRST else voice.coerceIn(0, VOICE_COUNT - 1)
        val language = when {
            natural && speaker >= FIRST_BRITISH -> "en-gb"
            natural -> "en-us"
            else -> tts.lang().ifEmpty { "en-us" }
        }
        val phonemes = phonemize(text, language) ?: return null
        val sounds = try {
            Array(phonemes.numSentences) { phonemes.getPhonemes(it) }
        } finally {
            phonemes.close()
        }
        if (sounds.isEmpty()) return null
        val config = GenerationConfig(sid = speaker, speed = speed)
        config.phonemeCodepoints = sounds
        val pieces = ArrayList<FloatArray>()
        tts.generateWithConfigAndCallback(text = "", config = config) { samples ->
            pieces.add(samples.copyOf())
            1
        }
        val all = FloatArray(pieces.sumOf { it.size })
        var at = 0
        pieces.forEach {
            System.arraycopy(it, 0, all, at, it.size)
            at += it.size
        }
        if (all.isEmpty()) return null
        return all to tts.sampleRate()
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

    private var phonemizerReady = false

    private fun load(app: Context, natural: Boolean): OfflineTts {
        engine?.let { if (engineIsNatural == natural) return it }
        if (natural && naturalBroken) error("the natural voices cannot run on this phone")
        val started = SystemClock.elapsedRealtime()
        if (!phonemizerReady) {
            try {
                piperPhonemizeInitialize(app)
                phonemizerReady = true
            } catch (e: Throwable) {
                // a phone this voice cannot run on: remember that, so the phone's own voice is used from now on
                broken = true
                throw e
            }
        }
        // only one voice pack is kept in memory
        engine?.let {
            engine = null
            try {
                it.release()
            } catch (_: Throwable) {
            }
        }
        val model = if (natural) {
            OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = "$NATURAL_DIR/model.onnx",
                    voices = "$NATURAL_DIR/voices.bin",
                    tokens = "$NATURAL_DIR/tokens.txt",
                ),
                numThreads = THREADS,
            )
        } else {
            OfflineTtsModelConfig(
                kitten = OfflineTtsKittenModelConfig(
                    model = "$DIR/model.onnx",
                    voices = "$DIR/voices.bin",
                    tokens = "$DIR/tokens.txt",
                ),
                numThreads = THREADS,
            )
        }
        val loaded = try {
            OfflineTts(assetManager = app.assets, config = OfflineTtsConfig(model = model))
        } catch (e: Throwable) {
            if (natural) naturalBroken = true else broken = true
            throw e
        }
        engine = loaded
        engineIsNatural = natural
        Log.i(TAG, "built-in voice loaded in ${SystemClock.elapsedRealtime() - started} ms (natural: $natural)")
        return loaded
    }

    /** British voices say words the British way; everything else is American English. */
    private fun phonemize(text: String, language: String) = try {
        piperPhonemizeText(text, language)
    } catch (_: Throwable) {
        null
    } ?: piperPhonemizeText(text, "en-us")

    private fun read(app: Context, text: String, voice: Int, speed: Float, mine: Int) {
        val natural = isNatural(voice)
        val tts = load(app, natural)
        val started = SystemClock.elapsedRealtime()
        val speaker = if (natural) voice - NATURAL_FIRST else voice.coerceIn(0, VOICE_COUNT - 1)

        // turn the words into sounds; this handles names, numbers and words it has never seen
        val language = when {
            natural && speaker >= FIRST_BRITISH -> "en-gb"
            natural -> "en-us"
            else -> tts.lang().ifEmpty { "en-us" }
        }
        val phonemes = phonemize(text, language) ?: error("could not work out how to say the text")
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
                    // follows the phone's AI assistant volume, like a voice assistant talking
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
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
            val config = GenerationConfig(sid = speaker, speed = speed)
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
                // some phones never report the very end (or reset the count once it's played), so
                // reading also counts as done once the sound has stopped moving for a moment
                var lastHead = -1
                var stillSince = SystemClock.elapsedRealtime()
                while (mine == turn.get() && SystemClock.elapsedRealtime() < limit) {
                    val head = player.playbackHeadPosition
                    if (head >= written) break
                    val now = SystemClock.elapsedRealtime()
                    if (head != lastHead) {
                        lastHead = head
                        stillSince = now
                    } else if (head > 0 && now - stillSince >= STILL_MILLIS) {
                        // only once playing has begun (over Bluetooth a short clip can start late)
                        break
                    }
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
