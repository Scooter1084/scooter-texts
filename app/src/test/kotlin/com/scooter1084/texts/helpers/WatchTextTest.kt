package com.scooter1084.texts.helpers

import com.scooter1084.texts.watch.WatchText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchTextTest {
    private val newMessage = "New message"

    @Test
    fun lockedOrHiddenChatsNeverSendTheirWords() {
        assertEquals(newMessage, WatchText.shownWords("See you at 5", hideText = true, wordsAllowed = true, newMessage = newMessage, mediaWord = null))
        assertEquals(newMessage, WatchText.shownWords("See you at 5", hideText = false, wordsAllowed = false, newMessage = newMessage, mediaWord = "Photo"))
    }

    @Test
    fun anOrdinaryTextSendsItsWords() {
        assertEquals("See you at 5", WatchText.shownWords("See you at 5", hideText = false, wordsAllowed = true, newMessage = newMessage, mediaWord = "Photo"))
    }

    @Test
    fun aPictureWithNoWordsSaysWhatCame() {
        assertEquals("Photo", WatchText.shownWords("  ", hideText = false, wordsAllowed = true, newMessage = newMessage, mediaWord = "Photo"))
        assertEquals(newMessage, WatchText.shownWords("", hideText = false, wordsAllowed = true, newMessage = newMessage, mediaWord = null))
    }

    @Test
    fun replyIsOnlyOfferedWhereItCanGo() {
        assertTrue(WatchText.canReplyOnWatch(noReplySender = false, locked = false, hidden = false))
        assertFalse(WatchText.canReplyOnWatch(noReplySender = true, locked = false, hidden = false))
        assertFalse(WatchText.canReplyOnWatch(noReplySender = false, locked = true, hidden = false))
        assertFalse(WatchText.canReplyOnWatch(noReplySender = false, locked = false, hidden = true))
    }
}
