package com.scooter1084.texts.helpers

import com.scooter1084.texts.models.Message

/**
 * Emoji reactions over plain texts.
 *
 * A reaction travels as an ordinary text in the wording phones already use (Loved “see you at 6”), so anyone can
 * read it whatever app they have. Here those texts are recognised, hidden, and shown as an emoji under the text
 * they are about.
 *
 * A picture or video has no words to quote, so a reaction to one names the kind instead (Loved an image), the way
 * iPhones and Android phones already write it. It is shown under the newest picture or video of that kind before
 * it; your own go under the one you really picked (see [collect]'s ownTarget).
 */
object Reactions {
    /** What a reaction to a text with no words is about. */
    enum class Media(val word: String) {
        IMAGE("an image"),
        VIDEO("a video"),
        AUDIO("an audio message"),
        OTHER("an attachment");

        fun matches(mimeType: String) = when (this) {
            IMAGE -> mimeType.startsWith("image/")
            VIDEO -> mimeType.startsWith("video/")
            AUDIO -> mimeType.startsWith("audio/")
            OTHER -> true
        }

        companion object {
            fun of(mimeType: String): Media = entries.firstOrNull { it != OTHER && it.matches(mimeType) } ?: OTHER

            /** The words other phones use, each with the kind it means. */
            val words = linkedMapOf(
                "an image" to IMAGE, "a photo" to IMAGE, "a picture" to IMAGE, "a sticker" to IMAGE,
                "a GIF" to IMAGE, "an animated image" to IMAGE,
                "a video" to VIDEO, "a movie" to VIDEO,
                "an audio message" to AUDIO, "a voice message" to AUDIO, "an audio" to AUDIO,
                "an attachment" to OTHER, "a contact" to OTHER, "a file" to OTHER, "a document" to OTHER,
            )
        }
    }

    const val DEFAULT_QUICK_SET = "❤️ 👍 👎 😂 ‼️ ❓"
    private const val MAX_QUOTE_LENGTH = 100
    private const val ELLIPSIS = "…"
    private const val ME = "me"

    private val words = linkedMapOf(
        "❤️" to "Loved",
        "👍" to "Liked",
        "👎" to "Disliked",
        "😂" to "Laughed at",
        "‼️" to "Emphasized",
        "❓" to "Questioned",
    )
    private val removalWords = mapOf(
        "a heart" to "❤️",
        "a like" to "👍",
        "a dislike" to "👎",
        "a laugh" to "😂",
        "an exclamation" to "‼️",
        "a question mark" to "❓",
    )

    private const val OPEN = "[“\"]"
    private const val CLOSE = "[”\"]"
    private val options = setOf(RegexOption.DOT_MATCHES_ALL)
    private val wordPattern = Regex("^(${words.values.joinToString("|")}) $OPEN(.+)$CLOSE$", options)
    private val reactedPattern = Regex("^Reacted (\\S{1,16}) to $OPEN(.+)$CLOSE$", options)
    private val emojiPattern = Regex("^(\\S{1,16}) to $OPEN(.+)$CLOSE$", options)
    private val removedPattern = Regex("^Removed (.+?) from $OPEN(.+)$CLOSE$", options)

    private val mediaWords = Media.words.keys.joinToString("|") { Regex.escape(it) }
    private val mediaOptions = setOf(RegexOption.IGNORE_CASE)
    private val wordMediaPattern = Regex("^(${words.values.joinToString("|")}) ($mediaWords)\\.?$", mediaOptions)
    private val reactedMediaPattern = Regex("^Reacted (\\S{1,16}) to ($mediaWords)\\.?$", mediaOptions)
    private val removedMediaPattern = Regex("^Removed (.+?) from ($mediaWords)\\.?$", mediaOptions)

    /** [media] is set for a reaction to a picture, video or other attachment; then [quote] is empty. */
    class Parsed(val emoji: String, val quote: String, val isRemoval: Boolean, val media: Media? = null)

    class Result(
        /** Stable ids of the texts that are reactions and should not be shown as bubbles. */
        val hidden: Set<Long>,
        /** Stable id of a text to the emoji shown under it. */
        val badges: Map<Long, String>,
        /** Stable id of a text to the emoji you reacted with yourself (shown as your sticker, if it is one). */
        val mine: Map<Long, String> = emptyMap(),
    )

    /**
     * The text to send so that [emoji] shows up as a reaction to [body] on the other phone. A text with no words is
     * a picture, video or other attachment: then [media] says which, as in Loved an image.
     */
    fun textFor(emoji: String, body: String, media: Media? = null): String {
        // a comment is quoted by its own words, not the line on top that quotes something else
        val clean = Comments.wordsOf(body).trim()
        if (clean.isEmpty() && media != null) {
            val word = words[emoji] ?: words[emoji + VARIATION_SELECTOR]
            return if (word != null) "$word ${media.word}" else "Reacted $emoji to ${media.word}"
        }
        val quote = if (clean.length > MAX_QUOTE_LENGTH) clean.take(MAX_QUOTE_LENGTH).trimEnd() + ELLIPSIS else clean
        val word = words[emoji] ?: words[emoji + VARIATION_SELECTOR]
        return if (word != null) "$word “$quote”" else "Reacted $emoji to “$quote”"
    }

    fun parse(body: String): Parsed? {
        val text = body.trim()
        parseMedia(text)?.let { return it }
        wordPattern.find(text)?.let { match ->
            val emoji = words.entries.first { it.value == match.groupValues[1] }.key
            return Parsed(emoji, match.groupValues[2], isRemoval = false)
        }
        reactedPattern.find(text)?.let { return Parsed(it.groupValues[1], it.groupValues[2], isRemoval = false) }
        removedPattern.find(text)?.let { match ->
            val what = match.groupValues[1]
            return Parsed(removalWords[what] ?: what.removeSuffix(" reaction"), match.groupValues[2], isRemoval = true)
        }
        emojiPattern.find(text)?.let { match ->
            val emoji = match.groupValues[1]
            if (emoji.none { it.isLetterOrDigit() }) return Parsed(emoji, match.groupValues[2], isRemoval = false)
        }
        return null
    }

    private fun mediaOf(word: String): Media? = Media.words.entries.firstOrNull { it.key.equals(word, ignoreCase = true) }?.value

    private fun parseMedia(text: String): Parsed? {
        wordMediaPattern.find(text)?.let { match ->
            val emoji = words.entries.firstOrNull { it.value.equals(match.groupValues[1], ignoreCase = true) }?.key ?: return null
            return Parsed(emoji, "", isRemoval = false, media = mediaOf(match.groupValues[2]) ?: return null)
        }
        reactedMediaPattern.find(text)?.let { match ->
            return Parsed(match.groupValues[1], "", isRemoval = false, media = mediaOf(match.groupValues[2]) ?: return null)
        }
        removedMediaPattern.find(text)?.let { match ->
            val what = match.groupValues[1]
            val emoji = removalWords[what] ?: what.removeSuffix(" reaction")
            return Parsed(emoji, "", isRemoval = true, media = mediaOf(match.groupValues[2]) ?: return null)
        }
        return null
    }

    /**
     * Works out which of [messages] (oldest first) are reactions, and what each reacted-to text should show.
     * [ownTarget] gives the stable id of the picture or video you really reacted to with one of your own reactions,
     * when that was noted on sending, since the words "Loved an image" can't say which image it was.
     */
    fun collect(
        messages: List<Message>,
        ownTarget: (Message) -> Long? = { null },
        /** Your sticker reactions, sent as small pictures: picture's stable id -> (what it reacts to, sticker emoji). */
        stickerReactions: Map<Long, Pair<Long, String>> = emptyMap(),
    ): Result {
        val hidden = HashSet<Long>()
        // text's stable id -> (who reacted -> emoji), newest reaction from each person wins
        val perMessage = HashMap<Long, LinkedHashMap<String, String>>()
        messages.forEachIndexed { index, message ->
            stickerReactions[message.getStableId()]?.let { (targetId, emoji) ->
                if (messages.none { it.getStableId() == targetId }) return@let
                hidden.add(message.getStableId())
                perMessage.getOrPut(targetId) { LinkedHashMap() }[ME] = emoji
                return@forEachIndexed
            }
            if (message.isScheduled || message.body.isEmpty()) return@forEachIndexed
            val parsed = parse(message.body) ?: return@forEachIndexed
            val media = parsed.media
            val target = if (media != null) {
                val own = if (message.isReceivedMessage()) null else ownTarget(message)
                own?.let { id -> messages.firstOrNull { it.getStableId() == id } } ?: findMediaTarget(messages, index, media, hidden)
            } else {
                findTarget(messages, index, parsed.quote, hidden)
            } ?: return@forEachIndexed
            hidden.add(message.getStableId())
            val who = if (message.isReceivedMessage()) message.senderPhoneNumber else ME
            val reactions = perMessage.getOrPut(target.getStableId()) { LinkedHashMap() }
            if (parsed.isRemoval) reactions.remove(who) else reactions[who] = parsed.emoji
        }

        val badges = HashMap<Long, String>()
        val mine = HashMap<Long, String>()
        perMessage.forEach { (id, reactions) ->
            if (reactions.isNotEmpty()) badges[id] = reactions.values.distinct().joinToString(" ")
            reactions[ME]?.let { mine[id] = it }
        }
        return Result(hidden, badges, mine)
    }

    /** The newest picture, video or other attachment of that [media] kind before the reaction. */
    private fun findMediaTarget(messages: List<Message>, before: Int, media: Media, hidden: Set<Long>): Message? {
        for (index in before - 1 downTo 0) {
            val candidate = messages[index]
            if (candidate.getStableId() in hidden || candidate.isScheduled) continue
            val attachments = candidate.attachment?.attachments.orEmpty()
            if (attachments.any { media.matches(it.mimetype) }) return candidate
        }
        return null
    }

    /** The kind of picture or video a text with no words is, for [textFor]; null when it has words or nothing attached. */
    fun mediaOf(message: Message): Media? {
        if (message.body.isNotBlank()) return null
        val first = message.attachment?.attachments?.firstOrNull() ?: return null
        return Media.of(first.mimetype)
    }

    private fun findTarget(messages: List<Message>, before: Int, quote: String, hidden: Set<Long>): Message? {
        val isCut = quote.endsWith(ELLIPSIS) || quote.endsWith("...")
        val start = quote.removeSuffix(ELLIPSIS).removeSuffix("...").trimEnd()
        if (start.isEmpty()) return null
        for (index in before - 1 downTo 0) {
            val candidate = messages[index]
            if (candidate.getStableId() in hidden) continue
            val body = candidate.body.trim()
            val words = Comments.wordsOf(candidate.body).trim()
            if (body == quote.trim() || (isCut && body.startsWith(start))) return candidate
            if (words != body && (words == quote.trim() || (isCut && words.startsWith(start)))) return candidate
        }
        return null
    }

    /** The emoji a user typed into the quick-reaction setting, one per word. */
    fun quickSet(setting: String): List<String> =
        setting.split(Regex("\\s+")).filter { it.isNotBlank() }.distinct().ifEmpty {
            DEFAULT_QUICK_SET.split(" ")
        }

    private const val VARIATION_SELECTOR = "️"
}
