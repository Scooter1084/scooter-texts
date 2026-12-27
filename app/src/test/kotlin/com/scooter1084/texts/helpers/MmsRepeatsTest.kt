package com.scooter1084.texts.helpers

import com.scooter1084.texts.helpers.MmsRepeats.Stored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MmsRepeatsTest {
    private val now = 1_800_000_000L
    private val day = 24 * 60 * 60L

    private fun text(id: Long, thread: Long = 7, messageId: String? = "m$id", at: String? = "https://mms/$id", date: Long = now) =
        Stored(id = id, threadId = thread, messageId = messageId, location = at, dateSeconds = date)

    @Test
    fun keepsTheFirstOfEachAndRemovesTheCopies() {
        val texts = listOf(
            text(10, messageId = "a", date = now - 3 * day),
            text(11, messageId = "b", date = now - 2 * day),
            text(20, messageId = "a"),
            text(21, messageId = "b"),
            text(30, messageId = "a"),
        )
        assertEquals(listOf(20L, 21L, 30L), MmsRepeats.repeatsToRemove(texts, now - 21 * day))
    }

    @Test
    fun differentTextsAllStay() {
        val texts = listOf(text(1), text(2), text(3))
        assertEquals(emptyList<Long>(), MmsRepeats.repeatsToRemove(texts, 0))
    }

    @Test
    fun theSameTextInAnotherChatStays() {
        val texts = listOf(text(1, thread = 1, messageId = "x"), text(2, thread = 2, messageId = "x"))
        assertEquals(emptyList<Long>(), MmsRepeats.repeatsToRemove(texts, 0))
    }

    @Test
    fun withoutItsIdTheDownloadAddressTellsCopiesApart() {
        val texts = listOf(
            text(1, messageId = null, at = "https://mms/same"),
            text(2, messageId = "", at = "https://mms/same"),
            text(3, messageId = null, at = "https://mms/other"),
        )
        assertEquals(listOf(2L), MmsRepeats.repeatsToRemove(texts, 0))
    }

    @Test
    fun aTextWithNothingToGoByIsLeftAlone() {
        val texts = listOf(text(1, messageId = null, at = null), text(2, messageId = null, at = ""))
        assertEquals(emptyList<Long>(), MmsRepeats.repeatsToRemove(texts, 0))
        assertNull(MmsRepeats.sameTextKey(texts[0]))
    }

    @Test
    fun oldCopiesAreLeftAsTheyAre() {
        val texts = listOf(
            text(1, messageId = "a", date = now - 60 * day),
            text(2, messageId = "a", date = now - 40 * day),
            text(3, messageId = "a", date = now),
        )
        assertEquals(listOf(3L), MmsRepeats.repeatsToRemove(texts, now - 21 * day))
    }

    @Test
    fun theOrderTheyAreReadInDoesNotMatter() {
        val texts = listOf(text(9, messageId = "a"), text(4, messageId = "a"), text(6, messageId = "a"))
        assertEquals(listOf(6L, 9L), MmsRepeats.repeatsToRemove(texts, 0))
    }

    @Test
    fun theCompanysCouldNotGetItAnswerIsNeverATextOrACopy() {
        val texts = listOf(
            text(1, messageId = "a").copy(retrieved = false),
            text(2, messageId = "a"),
            text(3, messageId = "a").copy(retrieved = false),
            text(4, messageId = "a"),
        )
        // the first real download stays; only the second real one is a copy
        assertEquals(listOf(4L), MmsRepeats.repeatsToRemove(texts, 0))
        assertEquals(false, MmsRepeats.isSameText(texts[0], texts[1]))
    }

    @Test
    fun theSameIdSentAtDifferentTimesIsTwoTexts() {
        val texts = listOf(
            text(1, messageId = "a").copy(dateSentSeconds = 100),
            text(2, messageId = "a").copy(dateSentSeconds = 200),
            text(3, messageId = "a").copy(dateSentSeconds = 100),
            text(4, messageId = "a").copy(dateSentSeconds = 0),
        )
        // 2 is another text; 3 is a copy of 1; 4 doesn't say when, so it is a copy of the first
        assertEquals(listOf(3L, 4L), MmsRepeats.repeatsToRemove(texts, 0))
    }
}
