package com.scooter1084.texts.helpers

import com.scooter1084.texts.models.Message

/**
 * Emoji reactions over plain texts.
 *
 * A reaction travels as an ordinary text in the wording phones already use (Loved “see you at 6”), so anyone can
 * read it whatever app they have. Here those texts are recognised, hidden, and shown as an emoji under the text
 * they are about.
 */
object Reactions {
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

    class Parsed(val emoji: String, val quote: String, val isRemoval: Boolean)

    class Result(
        /** Stable ids of the texts that are reactions and should not be shown as bubbles. */
        val hidden: Set<Long>,
        /** Stable id of a text to the emoji shown under it. */
        val badges: Map<Long, String>,
    )

    /** The text to send so that [emoji] shows up as a reaction to [body] on the other phone. */
    fun textFor(emoji: String, body: String): String {
        val clean = body.trim()
        val quote = if (clean.length > MAX_QUOTE_LENGTH) clean.take(MAX_QUOTE_LENGTH).trimEnd() + ELLIPSIS else clean
        val word = words[emoji] ?: words[emoji + VARIATION_SELECTOR]
        return if (word != null) "$word “$quote”" else "Reacted $emoji to “$quote”"
    }

    fun parse(body: String): Parsed? {
        val text = body.trim()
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

    /** Works out which of [messages] (oldest first) are reactions, and what each reacted-to text should show. */
    fun collect(messages: List<Message>): Result {
        val hidden = HashSet<Long>()
        // text's stable id -> (who reacted -> emoji), newest reaction from each person wins
        val perMessage = HashMap<Long, LinkedHashMap<String, String>>()
        messages.forEachIndexed { index, message ->
            if (message.isScheduled || message.body.isEmpty()) return@forEachIndexed
            val parsed = parse(message.body) ?: return@forEachIndexed
            val target = findTarget(messages, index, parsed.quote, hidden) ?: return@forEachIndexed
            hidden.add(message.getStableId())
            val who = if (message.isReceivedMessage()) message.senderPhoneNumber else ME
            val reactions = perMessage.getOrPut(target.getStableId()) { LinkedHashMap() }
            if (parsed.isRemoval) reactions.remove(who) else reactions[who] = parsed.emoji
        }

        val badges = HashMap<Long, String>()
        perMessage.forEach { (id, reactions) ->
            if (reactions.isNotEmpty()) badges[id] = reactions.values.distinct().joinToString(" ")
        }
        return Result(hidden, badges)
    }

    private fun findTarget(messages: List<Message>, before: Int, quote: String, hidden: Set<Long>): Message? {
        val isCut = quote.endsWith(ELLIPSIS) || quote.endsWith("...")
        val start = quote.removeSuffix(ELLIPSIS).removeSuffix("...").trimEnd()
        if (start.isEmpty()) return null
        for (index in before - 1 downTo 0) {
            val candidate = messages[index]
            if (candidate.getStableId() in hidden) continue
            val body = candidate.body.trim()
            if (body == quote.trim() || (isCut && body.startsWith(start))) return candidate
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
