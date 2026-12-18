package com.scooter1084.texts.helpers

import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.models.MessageAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {
    private val received = 1 // Telephony.Sms.MESSAGE_TYPE_INBOX
    private val sent = 2

    private fun message(id: Long, body: String, type: Int, mime: String? = null) = Message(
        id = id, body = body, type = type, status = 0, participants = arrayListOf(), date = id.toInt(), read = true,
        threadId = 1, isMMS = mime != null,
        attachment = mime?.let { MessageAttachment(id, "", arrayListOf(Attachment(null, id, "content://x/$id", it, 0, 0, ""))) },
        senderPhoneNumber = if (type == received) "+15550100" else "", senderName = "", senderPhotoUri = "", subscriptionId = 0,
    )

    @Test
    fun textsForPicturesAndVideosNameTheKind() {
        assertEquals("Loved an image", Reactions.textFor("❤️", "", Reactions.Media.IMAGE))
        assertEquals("Reacted 🤡 to a video", Reactions.textFor("🤡", "", Reactions.Media.VIDEO))
        // a picture with words quotes the words, like any text
        assertEquals("Liked “look at this”", Reactions.textFor("👍", "look at this", Reactions.Media.IMAGE))
    }

    @Test
    fun readsWhatOtherPhonesSendForPictures() {
        assertEquals(Reactions.Media.IMAGE, Reactions.parse("Loved an image")?.media)
        assertEquals(Reactions.Media.VIDEO, Reactions.parse("Laughed at a movie")?.media)
        assertEquals("👍", Reactions.parse("Reacted 👍 to a photo")?.emoji)
        assertTrue(Reactions.parse("Removed a heart from an image")?.isRemoval == true)
        assertNull(Reactions.parse("Loved an image of you guys at the beach"))
    }

    @Test
    fun aPictureReactionGoesUnderTheNewestPictureBeforeIt() {
        val oldPhoto = message(1, "", received, "image/jpeg")
        val video = message(2, "", received, "video/mp4")
        val newPhoto = message(3, "", received, "image/png")
        val reaction = message(4, "Reacted 🤡 to an image", sent)
        val result = Reactions.collect(listOf(oldPhoto, video, newPhoto, reaction))
        assertEquals("🤡", result.badges[newPhoto.getStableId()])
        assertEquals("🤡", result.mine[newPhoto.getStableId()])
        assertTrue(reaction.getStableId() in result.hidden)
    }

    @Test
    fun yourOwnReactionGoesUnderThePictureYouPicked() {
        val oldPhoto = message(1, "", received, "image/jpeg")
        val newPhoto = message(2, "", received, "image/png")
        val reaction = message(3, "Loved an image", sent)
        val result = Reactions.collect(listOf(oldPhoto, newPhoto, reaction), ownTarget = { oldPhoto.getStableId() })
        assertEquals("❤️", result.badges[oldPhoto.getStableId()])
        assertNull(result.badges[newPhoto.getStableId()])
    }

    @Test
    fun aStickerPictureYouSentAsAReactionShowsUnderItsText() {
        val text = message(1, "see you at 6", received)
        val sticker = message(2, "", sent, "image/png")
        val result = Reactions.collect(listOf(text, sticker), stickerReactions = mapOf(sticker.getStableId() to (text.getStableId() to "🤡")))
        assertEquals("🤡", result.mine[text.getStableId()])
        assertTrue(sticker.getStableId() in result.hidden)
    }

    @Test
    fun aVideoReactionSkipsPictures() {
        val video = message(1, "", received, "video/mp4")
        val photo = message(2, "", received, "image/jpeg")
        val reaction = message(3, "Liked a video", received)
        val result = Reactions.collect(listOf(video, photo, reaction))
        assertEquals("👍", result.badges[video.getStableId()])
    }
}
