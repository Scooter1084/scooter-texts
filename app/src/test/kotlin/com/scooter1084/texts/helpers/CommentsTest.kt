package com.scooter1084.texts.helpers

import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.models.MessageAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CommentsTest {
    private val received = 1 // Telephony.Sms.MESSAGE_TYPE_INBOX
    private val sent = 2
    private val today = LocalDate.of(2026, 12, 20) // a Sunday

    private fun secondsOn(day: LocalDate) = (day.atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()).toInt()

    private fun message(
        id: Long, body: String, type: Int, mime: String? = null, from: String = "+15550100", date: Int = id.toInt(),
    ) = Message(
        id = id, body = body, type = type, status = 0, participants = arrayListOf(), date = date, read = true,
        threadId = 1, isMMS = mime != null,
        attachment = mime?.let { MessageAttachment(id, "", arrayListOf(Attachment(null, id, "content://x/$id", it, 0, 0, ""))) },
        senderPhoneNumber = if (type == received) from else "", senderName = "", senderPhotoUri = "", subscriptionId = 0,
    )

    @Test
    fun aTextIsQuotedByItsWords() {
        val target = message(1, "Are you coming\ntonight?", received)
        assertEquals("↪ “Are you coming tonight?”", Comments.quoteLine(target, isGroup = false, writerFirstName = null, today = today))
        assertEquals("↪ “Are you coming tonight?”\nYes, by 7", Comments.textFor("↪ “Are you coming tonight?”", "Yes, by 7"))
    }

    @Test
    fun aLongTextIsCutOnAWholeWord() {
        val long = "This is a pretty long text that goes on and on about the plans for the weekend at the lake"
        val line = Comments.quoteLine(message(1, long, received), isGroup = false, writerFirstName = null, today = today)
        assertTrue(line, line.endsWith("…”"))
        assertTrue(line, line.length < 70)
        assertTrue(line, long.startsWith(line.removePrefix("↪ “").removeSuffix("…”")))
    }

    @Test
    fun aPictureIsNamedByWhoseAndWhen() {
        val theirs = message(1, "", received, "image/jpeg", date = secondsOn(today.minusDays(5)))
        assertEquals("↪ your picture from Tuesday", Comments.quoteLine(theirs, isGroup = false, writerFirstName = "Bailee", today = today))
        assertEquals("↪ Bailee's picture from Tuesday", Comments.quoteLine(theirs, isGroup = true, writerFirstName = "Bailee", today = today))
        val mine = message(2, "", sent, "video/mp4", date = secondsOn(today))
        assertEquals("↪ my video", Comments.quoteLine(mine, isGroup = true, writerFirstName = null, today = today))
        val yesterday = message(3, "", received, "image/png", date = secondsOn(today.minusDays(1)))
        assertEquals("↪ their picture from yesterday", Comments.quoteLine(yesterday, isGroup = true, writerFirstName = "+15550100", today = today))
        val old = message(4, "", received, "image/png", date = secondsOn(LocalDate.of(2026, 12, 3)))
        assertEquals("↪ your picture from Dec 3", Comments.quoteLine(old, isGroup = false, writerFirstName = null, today = today))
    }

    @Test
    fun readsCommentsBack() {
        val parsed = Comments.parse("↪ “Are you coming tonight?”\nYes, by 7")!!
        assertEquals("Are you coming tonight?", parsed.quote)
        assertEquals("Yes, by 7", parsed.words)
        assertEquals(Reactions.Media.IMAGE, Comments.parse("↪ Evan (Skidmark)'s picture from Tuesday\nlol")?.media)
        assertNull(Comments.parse("Are you coming tonight?"))
        assertNull(Comments.parse("↪ just an arrow I typed"))
        assertEquals("Yes, by 7", Comments.wordsOf("↪ “Are you coming tonight?”\nYes, by 7"))
        assertEquals("plain", Comments.wordsOf("plain"))
    }

    @Test
    fun findsTheTextItQuotes() {
        val older = message(1, "Are you coming tonight?", received)
        val other = message(2, "ok", sent)
        val newer = message(3, "Are you coming tonight?", received)
        val comment = message(4, "↪ “Are you coming tonight?”\nYes", sent)
        assertEquals(newer, Comments.findTarget(listOf(older, other, newer, comment), comment))
        // a cut quote still finds the long text it came from
        val long = message(5, "This is a pretty long text that goes on and on about the plans for the weekend", received)
        val line = Comments.quoteLine(long, isGroup = false, writerFirstName = null, today = today)
        val reply = message(6, Comments.textFor(line, "sounds good"), sent)
        assertEquals(long, Comments.findTarget(listOf(long, reply), reply))
    }

    @Test
    fun findsThePictureByWhoseItIs() {
        val myPhoto = message(1, "", sent, "image/jpeg")
        val theirPhoto = message(2, "", received, "image/jpeg")
        // they answer "my picture": theirs, though mine is not older
        val theirComment = message(3, "↪ my picture\nlook at this", received)
        assertEquals(theirPhoto, Comments.findTarget(listOf(myPhoto, theirPhoto, theirComment), theirComment))
        // they answer "your picture": mine
        val aboutMine = message(4, "↪ your picture from Tuesday\nnice", received)
        assertEquals(myPhoto, Comments.findTarget(listOf(myPhoto, theirPhoto, aboutMine), aboutMine))
    }

    @Test
    fun aReactionToACommentQuotesOnlyItsWords() {
        assertEquals("Loved “Yes, by 7”", Reactions.textFor("❤️", "↪ “Are you coming tonight?”\nYes, by 7"))
        val comment = message(1, "↪ “Are you coming tonight?”\nYes, by 7", received)
        val reaction = message(2, "Loved “Yes, by 7”", sent)
        val result = Reactions.collect(listOf(comment, reaction))
        assertEquals("❤️", result.badges[comment.getStableId()])
    }
}
