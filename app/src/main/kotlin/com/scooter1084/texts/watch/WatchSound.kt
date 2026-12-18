package com.scooter1084.texts.watch

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import java.io.ByteArrayOutputStream

/**
 * Read it's voice for the watch. The voice built into the app can't run on a watch, so the phone makes the sound and
 * the watch plays it. It goes as AAC (small, so it gets there quickly over Bluetooth), or as a plain WAV file if this
 * phone can't make AAC.
 */
object WatchSound {
    private const val BIT_RATE = 48_000
    private const val WAIT_MICROS = 10_000L
    private const val LIMIT_MILLIS = 10_000L

    const val AAC_MIME = "audio/aac"
    const val WAV_MIME = "audio/wav"

    /** The sound for the watch: AAC when it can be made, otherwise WAV. */
    fun pack(samples: FloatArray, rate: Int): WatchMedia.Prepared = try {
        WatchMedia.Prepared(AAC_MIME, aac(samples, rate))
    } catch (_: Throwable) {
        WatchMedia.Prepared(WAV_MIME, wav(samples, rate))
    }

    /** The sound as AAC frames, each with its own small header (ADTS), which a watch plays as an .aac file. */
    fun aac(samples: FloatArray, rate: Int): ByteArray {
        // fails early for a rate AAC files can't say
        adtsHeader(0, rate)
        val pcm = pcm16(samples)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val out = ByteArrayOutputStream()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var fed = 0
            var inputDone = false
            val limit = SystemClock.elapsedRealtime() + LIMIT_MILLIS
            while (true) {
                if (SystemClock.elapsedRealtime() > limit) error("AAC took too long")
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(WAIT_MICROS)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index) ?: error("no input buffer")
                        buffer.clear()
                        // whole samples only (two bytes each)
                        val size = minOf(buffer.remaining(), pcm.size - fed) and 1.inv()
                        val time = fed / 2 * 1_000_000L / rate
                        if (size <= 0) {
                            codec.queueInputBuffer(index, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buffer.put(pcm, fed, size)
                            codec.queueInputBuffer(index, 0, size, time, 0)
                            fed += size
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, WAIT_MICROS)
                if (index >= 0) {
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && info.size > 0) {
                        val buffer = codec.getOutputBuffer(index) ?: error("no output buffer")
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val frame = ByteArray(info.size)
                        buffer.get(frame)
                        out.write(adtsHeader(frame.size, rate))
                        out.write(frame)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
        }
        if (out.size() == 0) error("no sound came out")
        return out.toByteArray()
    }

    /** The 7-byte header in front of each AAC frame (AAC-LC, one channel, no checksum). */
    fun adtsHeader(frameSize: Int, rate: Int): ByteArray {
        val rateIndex = RATES.indexOf(rate)
        require(rateIndex >= 0) { "AAC can't be made at $rate a second" }
        val profile = 2 // AAC-LC
        val channels = 1
        val length = frameSize + 7
        return byteArrayOf(
            0xFF.toByte(),
            0xF1.toByte(),
            (((profile - 1) shl 6) or (rateIndex shl 2) or (channels shr 2)).toByte(),
            (((channels and 3) shl 6) or (length shr 11)).toByte(),
            ((length and 0x7FF) shr 3).toByte(),
            (((length and 7) shl 5) or 0x1F).toByte(),
            0xFC.toByte(),
        )
    }

    /** The sound as a plain WAV file (16-bit, one channel). */
    fun wav(samples: FloatArray, rate: Int): ByteArray {
        val pcm = pcm16(samples)
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun text(value: String) = out.write(value.toByteArray(Charsets.US_ASCII))
        fun int(value: Int) = out.write(byteArrayOf(value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte()))
        fun short(value: Int) = out.write(byteArrayOf(value.toByte(), (value shr 8).toByte()))
        text("RIFF")
        int(36 + pcm.size)
        text("WAVE")
        text("fmt ")
        int(16)
        short(1) // plain PCM
        short(1) // one channel
        int(rate)
        int(rate * 2)
        short(2)
        short(16)
        text("data")
        int(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }

    /** -1 to 1 sound as 16-bit numbers, low byte first. */
    fun pcm16(samples: FloatArray): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        samples.forEachIndexed { i, sample ->
            val value = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
            bytes[i * 2] = value.toByte()
            bytes[i * 2 + 1] = (value shr 8).toByte()
        }
        return bytes
    }

    /** The sample rates an AAC header can name, in its order. */
    private val RATES = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
}
