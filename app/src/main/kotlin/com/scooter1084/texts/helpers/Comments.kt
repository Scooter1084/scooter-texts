package com.scooter1084.texts.helpers

import com.scooter1084.texts.models.Message
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Comments: an answer to one text, picture or video in the chat.
 *
 * Texts have no way to point at an earlier text, so a comment goes out as an ordinary text whose first line quotes
 * what it's about:
 *
 *     ↪ “Are you coming tonight?”
 *     Yes, I'll be there by 7
 *
 * A picture or video has no words to quote, so the first line names it instead (↪ your picture from Tuesday).
 * Anyone, whatever app they have, reads that and knows what the answer is about. Here the first line is drawn as a
 * small box at the top of the bubble, and tapping it goes to the text it quotes.
 */
object Comments {
    const val MARK = "↪"
    private const val MAX_QUOTE_LENGTH = 60
    private const val ELLIPSIS = "…"
    private const val WEEK_DAYS = 6L

    private const val OPEN = "[“\"]"
    private const val CLOSE = "[”\"]"
    private val kinds = linkedMapOf(
        "picture" to Reactions.Media.IMAGE,
        "video" to Reactions.Media.VIDEO,
        "voice message" to Reactions.Media.AUDIO,
        "file" to Reactions.Media.OTHER,
    )
    private val wordsQuote = Regex("^$MARK $OPEN(.+)$CLOSE$")
    private val mediaQuote = Regex("^$MARK (my|your|their|\\S.{0,40}?'s) (${kinds.keys.joinToString("|")})( from .{1,30})?$")

    /** Whose picture it is, as the one who wrote the comment sees it. */
    enum class Whose { WRITER, NOT_WRITER }

    class Parsed(
        /** The first line, as sent. */
        val quoteLine: String,
        /** The words it quotes (without the quote marks); empty for a picture or video. */
        val quote: String,
        /** Set when it names a picture, video, voice message or file instead of quoting words. */
        val media: Reactions.Media?,
        val whose: Whose?,
        /** What was written about it. */
        val words: String,
    )

    /**
     * The first line of a comment on [target]. [isGroup] and [writerFirstName] say how to name someone else's picture
     * in a group (Bailee's picture), where "your" would not say whose; [today] is for "from Tuesday".
     */
    fun quoteLine(target: Message, isGroup: Boolean, writerFirstName: String?, today: LocalDate = LocalDate.now()): String {
        val words = wordsOf(target.body).replace(Regex("\\s+"), " ").trim()
        if (words.isNotEmpty()) return "$MARK “${shorten(words)}”"
        val media = Reactions.mediaOf(target) ?: Reactions.Media.OTHER
        val kind = kinds.entries.first { it.value == media }.key
        val whose = when {
            !target.isReceivedMessage() -> "my"
            !isGroup -> "your"
            !writerFirstName.isNullOrBlank() && writerFirstName.none { it.isDigit() } -> "$writerFirstName's"
            else -> "their"
        }
        return "$MARK $whose $kind${dayWords(target.millis(), today)}"
    }

    /** What goes out: the quote line, then what was typed under it. */
    fun textFor(quoteLine: String, typed: String): String = if (typed.isEmpty()) quoteLine else "$quoteLine\n$typed"

    fun parse(body: String): Parsed? {
        if (!body.startsWith(MARK)) return null
        val quoteLine = body.substringBefore('\n').trimEnd()
        val words = if (body.contains('\n')) body.substringAfter('\n') else ""
        wordsQuote.find(quoteLine)?.let { return Parsed(quoteLine, it.groupValues[1], null, null, words) }
        mediaQuote.find(quoteLine)?.let { match ->
            val whose = if (match.groupValues[1] == "my") Whose.WRITER else Whose.NOT_WRITER
            return Parsed(quoteLine, "", kinds[match.groupValues[2]], whose, words)
        }
        return null
    }

    /** The words of a text without a comment's quote line on top (for quoting it again, or reacting to it). */
    fun wordsOf(body: String): String {
        val parsed = parse(body) ?: return body
        return parsed.words.ifBlank { body }
    }

    /**
     * The text [comment] is about, among [messages] (oldest first): the newest one before it that its quote fits.
     * A picture or video is matched by its kind, and by who sent it when the comment says.
     */
    fun findTarget(messages: List<Message>, comment: Message): Message? {
        val parsed = parse(comment.body) ?: return null
        val before = messages.indexOfFirst { it.getStableId() == comment.getStableId() }.let { if (it < 0) messages.size else it }
        val media = parsed.media
        if (media != null) {
            for (index in before - 1 downTo 0) {
                val candidate = messages[index]
                if (candidate.isScheduled) continue
                val attachments = candidate.attachment?.attachments.orEmpty()
                if (attachments.none { media.matches(it.mimetype) }) continue
                if (parsed.whose != null && sameWriter(candidate, comment) != (parsed.whose == Whose.WRITER)) continue
                return candidate
            }
            return null
        }
        val isCut = parsed.quote.endsWith(ELLIPSIS) || parsed.quote.endsWith("...")
        val start = parsed.quote.removeSuffix(ELLIPSIS).removeSuffix("...").trimEnd()
        if (start.isEmpty()) return null
        for (index in before - 1 downTo 0) {
            val candidate = messages[index]
            val words = wordsOf(candidate.body).replace(Regex("\\s+"), " ").trim()
            if (words == parsed.quote.trim() || (isCut && words.startsWith(start))) return candidate
        }
        return null
    }

    private fun sameWriter(a: Message, b: Message): Boolean = when {
        a.isReceivedMessage() != b.isReceivedMessage() -> false
        !a.isReceivedMessage() -> true
        else -> a.senderPhoneNumber.filter { it.isDigit() }.takeLast(10) == b.senderPhoneNumber.filter { it.isDigit() }.takeLast(10)
    }

    /** Cut at a space, so the quote ends on a whole word. */
    private fun shorten(words: String): String {
        if (words.length <= MAX_QUOTE_LENGTH) return words
        val cut = words.take(MAX_QUOTE_LENGTH)
        val space = cut.lastIndexOf(' ')
        return (if (space > MAX_QUOTE_LENGTH / 2) cut.take(space) else cut).trimEnd() + ELLIPSIS
    }

    /** Nothing for today; then "from yesterday", "from Tuesday", "from Dec 3". */
    private fun dayWords(millis: Long, today: LocalDate): String {
        val day = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        val daysAgo = java.time.temporal.ChronoUnit.DAYS.between(day, today)
        return when {
            daysAgo <= 0 -> ""
            daysAgo == 1L -> " from yesterday"
            daysAgo <= WEEK_DAYS -> " from " + day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
            else -> " from " + day.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        }
    }
}
