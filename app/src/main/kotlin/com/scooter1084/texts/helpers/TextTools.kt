package com.scooter1084.texts.helpers

import android.util.Patterns

/** Finds the sign-in code in a text such as "Your verification code is 482913". */
object VerificationCodes {
    private val hint = Regex(
        "code|passcode|password|otp|pin\\b|verif|sign[ -]?in|log[ -]?in|authenticat|security|one[ -]time",
        RegexOption.IGNORE_CASE
    )
    private val split = Regex("(?<![\\d-])(\\d{3})[- ](\\d{3})(?![\\d-])")
    private val plain = Regex("(?<![\\d.,/:\\$€£-])(\\d{4,8})(?![\\d.,/:-]\\d|\\d)")

    fun find(body: String): String? {
        if (body.length > MAX_LENGTH || !hint.containsMatchIn(body)) return null
        plain.find(body)?.let { return it.groupValues[1] }
        split.find(body)?.let { return it.groupValues[1] + it.groupValues[2] }
        return null
    }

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
