package com.scooter1084.texts.helpers

import android.provider.Telephony
import com.scooter1084.texts.watch.WatchMedia
import com.scooter1084.texts.watch.WatchSound
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardTextsTest {
    private data class Text(val words: String, val mine: Boolean, val read: Boolean)

    private fun pick(vararg texts: Text) = CardTexts.pick(texts.toList(), { it.mine }, { it.read }).map { it.words }

    @Test
    fun textsAlreadyReadNeverShow() {
        val shown = pick(
            Text("old one", mine = false, read = true),
            Text("my old answer", mine = true, read = true),
            Text("new one", mine = false, read = false),
            Text("newest", mine = false, read = false),
        )
        assertEquals(listOf("new one", "newest"), shown)
    }

    @Test
    fun myRepliesBetweenUnreadTextsShowInTheirPlace() {
        val shown = pick(
            Text("are you there", mine = false, read = false),
            Text("yes", mine = true, read = true),
            Text("great, see you soon", mine = false, read = false),
        )
        assertEquals(listOf("are you there", "yes", "great, see you soon"), shown)
    }

    @Test
    fun nothingUnreadMeansNothingEarlier() {
        assertTrue(pick(Text("read", mine = false, read = true), Text("mine", mine = true, read = true)).isEmpty())
    }

    @Test
    fun onlyTheNewestFewShow() {
        val texts = (1..20).map { Text("text $it", mine = false, read = false) }.toTypedArray()
        val shown = pick(*texts)
        assertEquals(CardTexts.MOST, shown.size)
        assertEquals("text 20", shown.last())
        assertEquals("text ${20 - CardTexts.MOST + 1}", shown.first())
    }

    @Test
    fun draftsAndReceivedTextsAreNotMine() {
        assertFalse(CardTexts.isMine(Telephony.Sms.MESSAGE_TYPE_INBOX))
        assertFalse(CardTexts.isMine(Telephony.Sms.MESSAGE_TYPE_DRAFT))
        assertTrue(CardTexts.isMine(Telephony.Sms.MESSAGE_TYPE_SENT))
        assertTrue(CardTexts.isMine(Telephony.Sms.MESSAGE_TYPE_OUTBOX))
        assertTrue(CardTexts.isMine(Telephony.Sms.MESSAGE_TYPE_FAILED))
    }

    @Test
    fun mediaKindsByType() {
        assertEquals(CardTexts.PHOTO, CardTexts.mediaKind("image/jpeg"))
        assertEquals(CardTexts.VIDEO, CardTexts.mediaKind("video/mp4"))
        assertEquals(CardTexts.VOICE, CardTexts.mediaKind("audio/amr"))
        assertEquals(CardTexts.FILE, CardTexts.mediaKind("text/x-vcard"))
    }

    @Test
    fun picturesGoToTheWatchInPiecesThatFitTheLink() {
        val size = WatchMedia.Parts.SIZE
        assertEquals(1, WatchMedia.Parts.count(0))
        assertEquals(1, WatchMedia.Parts.count(size))
        assertEquals(2, WatchMedia.Parts.count(size + 1))
        assertEquals(0 until size, WatchMedia.Parts.range(size + 10, 0))
        assertEquals(size until size + 10, WatchMedia.Parts.range(size + 10, 1))
        assertTrue(WatchMedia.Parts.range(size, 1).isEmpty())
        // a piece goes as text (a third bigger), and the link takes about 100 KB at once
        assertTrue(size * 4 / 3 < 90 * 1024)
    }

    @Test
    fun aacHeaderSaysTheFrameSizeAndRate() {
        val header = WatchSound.adtsHeader(frameSize = 100, rate = 24000)
        assertEquals(7, header.size)
        assertEquals(0xFF.toByte(), header[0])
        assertEquals(0xF1.toByte(), header[1])
        // AAC-LC (1), rate 24000 (6), one channel
        assertEquals(((1 shl 6) or (6 shl 2)).toByte(), header[2])
        val length = ((header[3].toInt() and 3) shl 11) or ((header[4].toInt() and 0xFF) shl 3) or ((header[5].toInt() and 0xFF) shr 5)
        assertEquals(107, length)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aacHeaderRefusesAnOddRate() {
        WatchSound.adtsHeader(frameSize = 10, rate = 12345)
    }

    @Test
    fun wavHasItsHeaderAndSamples() {
        val wav = WatchSound.wav(floatArrayOf(0f, 1f, -1f), 22050)
        assertEquals(44 + 6, wav.size)
        assertArrayEquals("RIFF".toByteArray(), wav.copyOfRange(0, 4))
        assertArrayEquals("WAVE".toByteArray(), wav.copyOfRange(8, 12))
        assertArrayEquals(byteArrayOf(0, 0, 0xFF.toByte(), 0x7F, 1, 0x80.toByte()), wav.copyOfRange(44, 50))
    }
}
