package com.scooter1084.texts.helpers

import com.scooter1084.texts.helpers.TextFinds.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TextFindsTest {
    // a Monday morning
    private val sent = LocalDateTime.of(2026, 12, 14, 10, 0)

    private fun only(text: String): TextFinds.Found {
        val found = TextFinds.find(text, sent)
        assertEquals("one thing in: $text -> $found", 1, found.size)
        return found.first()
    }

    @Test
    fun findsDaysWithTimes() {
        only("Can you do Tues at 4:30?").let {
            assertEquals(Kind.WHEN, it.kind)
            assertEquals("Tues at 4:30", it.text)
            assertEquals(LocalDateTime.of(2026, 12, 15, 16, 30), it.starts)
        }
        only("tomorrow at 5").let {
            assertEquals("tomorrow at 5", it.text)
            assertEquals(LocalDateTime.of(2026, 12, 15, 17, 0), it.starts)
        }
        only("Lesson moved to Dec 18 at 3pm").let {
            assertEquals("Dec 18 at 3pm", it.text)
            assertEquals(LocalDateTime.of(2026, 12, 18, 15, 0), it.starts)
        }
        only("See you 12/18 3:30pm").let {
            assertEquals("12/18 3:30pm", it.text)
            assertEquals(LocalDateTime.of(2026, 12, 18, 15, 30), it.starts)
        }
        assertEquals(LocalDateTime.of(2026, 12, 18, 16, 0), only("Friday 4pm").starts)
        assertEquals(LocalDateTime.of(2026, 12, 15, 17, 0), only("5pm tomorrow").starts)
        assertEquals(LocalDateTime.of(2026, 12, 14, 19, 0), only("tonight at 7").starts)
    }

    @Test
    fun findsTimeRangesAndWholeDays() {
        only("4-5pm works").let {
            assertEquals("4-5pm", it.text)
            assertEquals(LocalDateTime.of(2026, 12, 14, 16, 0), it.starts)
            assertEquals(LocalDateTime.of(2026, 12, 14, 17, 0), it.ends)
        }
        only("Recital is Dec 18!").let {
            assertTrue(it.allDay)
            assertEquals(LocalDateTime.of(2026, 12, 18, 0, 0), it.starts)
        }
        // said in December: next January
        assertEquals(LocalDateTime.of(2027, 1, 5, 0, 0), only("Jan 5").starts)
    }

    @Test
    fun leavesOrdinaryWordsAlone() {
        assertTrue(TextFinds.find("I have 1/2 cup", sent).isEmpty())
        assertTrue(TextFinds.find("look at 5 options", sent).isEmpty())
        assertTrue(TextFinds.find("3 kids at the Court", sent).isEmpty())
        assertTrue(TextFinds.find("I sat down at 5", sent).isEmpty())
        assertTrue(TextFinds.find("ok see you soon", sent).isEmpty())
    }

    @Test
    fun findsPhoneNumbersAndAddresses() {
        only("Call me at (555) 123-4567").let {
            assertEquals(Kind.PHONE, it.kind)
            assertEquals("(555) 123-4567", it.text)
        }
        assertEquals(Kind.PHONE, only("My number is 555-201-9999").kind)
        only("It's at 123 Main St, Springfield, IL 62701").let {
            assertEquals(Kind.ADDRESS, it.kind)
            assertEquals("123 Main St, Springfield, IL 62701", it.text)
        }
        only("Meet at 5 main st").let {
            assertEquals(Kind.ADDRESS, it.kind)
            assertEquals("5 main st", it.text)
        }
    }

    @Test
    fun countsTextsThatAreOnlyEmoji() {
        assertEquals(1, TextFinds.emojiOnlyCount("\u2764\uFE0F"))
        assertEquals(3, TextFinds.emojiOnlyCount("\uD83D\uDE02\uD83D\uDE02\uD83D\uDE02"))
        assertEquals(1, TextFinds.emojiOnlyCount("\uD83D\uDC4D\uD83C\uDFFD"))
        assertEquals(1, TextFinds.emojiOnlyCount("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"))
        assertEquals(1, TextFinds.emojiOnlyCount("\uD83C\uDDFA\uD83C\uDDF8"))
        assertEquals(2, TextFinds.emojiOnlyCount("\u2764\uFE0F \u2764\uFE0F"))
        assertEquals(1, TextFinds.emojiOnlyCount("1\uFE0F\u20E3"))
        assertEquals(0, TextFinds.emojiOnlyCount("hi \uD83D\uDE00"))
        assertEquals(0, TextFinds.emojiOnlyCount("123"))
        assertEquals(0, TextFinds.emojiOnlyCount(""))
    }
}
