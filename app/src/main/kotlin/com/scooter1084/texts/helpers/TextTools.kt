package com.scooter1084.texts.helpers

import android.util.Patterns

/** Finds the sign-in code in a text such as "Your verification code is 482913". */
object VerificationCodes {
    private val hint = Regex(
        "code|passcode|password|otp|pin\\b|verif|sign[ -]?in|log[ -]?in|authenticat|security|one[ -]time",
        RegexOption.IGNORE_CASE
    )
    private val split = Regex("(?<![\\d-])(\\d{3})[- ](\\d{3})(?![\\d-])")
    private val plain = Regex("(?<![\\d.,/:\\$€£])(\\d{4,8})(?![\\d.,/:-]\\d|\\d)")

    /** Words just before a number that say it is not the code, as in "card ending in 4321". */
    private val notCode = Regex(
        "(ending( in| with)?|ends( in| with)?|last ?4( digits)?|acct\\.?|account|order|ref(erence)?|#|\\bx+)\\s*:?\\s*$",
        RegexOption.IGNORE_CASE
    )

    /** The number nearest to a word like "code", so "Card ending in 4321: your code is 839201" finds 839201. */
    fun find(body: String): String? {
        if (body.length > MAX_LENGTH) return null
        val hints = hint.findAll(body).map { it.range }.toList()
        if (hints.isEmpty()) return null
        val candidates = ArrayList<Pair<IntRange, String>>()
        plain.findAll(body).forEach { match ->
            val number = match.groups[1] ?: return@forEach
            if (dashAllowed(body, number.range.first)) candidates.add(number.range to number.value)
        }
        split.findAll(body).forEach { match -> candidates.add(match.range to match.groupValues[1] + match.groupValues[2]) }
        return candidates
            .filterNot { (range, _) -> notCode.containsMatchIn(body.substring(maxOf(0, range.first - LOOK_BACK), range.first)) }
            .minByOrNull { (range, _) -> hints.minOf { gap(it, range) } }
            ?.second
    }

    /** A dash right before the number is fine only after a short letter prefix, as in "G-582914" (not "555-0100"). */
    private fun dashAllowed(body: String, start: Int): Boolean {
        if (start == 0 || body[start - 1] != '-') return true
        var index = start - 2
        var letters = 0
        while (index >= 0 && body[index].isLetter()) {
            letters++
            index--
        }
        return letters in 1..MAX_PREFIX_LETTERS && (index < 0 || !body[index].isLetterOrDigit())
    }

    private fun gap(a: IntRange, b: IntRange) = when {
        a.last < b.first -> b.first - a.last
        b.last < a.first -> a.first - b.last
        else -> 0
    }

    private const val LOOK_BACK = 16
    private const val MAX_PREFIX_LETTERS = 3

    /** Stricter than [find]: the text has to say it is a sign-in code, not just mention a code. Used before deleting. */
    private val signInWords = Regex(
        "verification code|security code|sign[ -]?in code|log[ -]?in code|login code|one[ -]time|passcode|\\botp\\b|" +
            "authentication code|confirmation code|your code is|code is:?\\s*\\d|is your .{0,30}code|\\bcode:\\s*\\d|do not share|don't share",
        RegexOption.IGNORE_CASE
    )

    fun isSignInCodeText(body: String): Boolean = find(body) != null && signInWords.containsMatchIn(body)

    private const val MAX_LENGTH = 500
}

object Links {
    /** Web links in a text, in the order they appear. */
    fun find(body: String): List<String> {
        if (body.isEmpty()) return emptyList()
        val matcher = Patterns.WEB_URL.matcher(body)
        val links = ArrayList<String>()
        while (matcher.find()) {
            val link = matcher.group()
            // skip things like "ok.so" typed without a space; real links have a scheme, www or a path
            if (link.startsWith("http", ignoreCase = true) || link.startsWith("www.", ignoreCase = true) || link.contains('/')) {
                links.add(link)
            }
        }
        return links
    }

    fun withScheme(link: String) = if (link.contains("://")) link else "https://$link"
}
