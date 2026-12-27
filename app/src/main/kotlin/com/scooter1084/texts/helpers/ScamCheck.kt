package com.scooter1084.texts.helpers

import android.content.Context
import android.net.Uri
import com.scooter1084.texts.R

/**
 * Spots texts and links that look like common scams. Everything is checked on the phone with fixed rules:
 * nothing is looked up online and nothing is sent anywhere.
 *
 * It is deliberately cautious, because a warning on a real text is annoying: a text is only flagged when it has
 * a link (or asks you to reply to switch a link on) and either one strong sign or two weaker ones.
 */
object ScamCheck {
    /** Why a link or text looks risky, in plain words for the warning. */
    enum class Reason(val text: Int, val strong: Boolean) {
        SHORT_LINK(R.string.scam_reason_short_link, false),
        NUMBER_LINK(R.string.scam_reason_number_link, true),
        LOOK_ALIKE_LETTERS(R.string.scam_reason_look_alike_letters, true),
        FAKE_COMPANY(R.string.scam_reason_fake_company, true),
        ODD_ENDING(R.string.scam_reason_odd_ending, false),
        NOT_SECURE(R.string.scam_reason_not_secure, false),
        PACKAGE(R.string.scam_reason_package, false),
        ACCOUNT(R.string.scam_reason_account, false),
        TOLL(R.string.scam_reason_toll, false),
        PRIZE(R.string.scam_reason_prize, false),
        URGENT(R.string.scam_reason_urgent, false),
        MONEY(R.string.scam_reason_money, false),
        REPLY_TO_ACTIVATE(R.string.scam_reason_reply_to_activate, true),
    }

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "ow.ly", "rb.gy", "cutt.ly", "shorturl.at",
        "tiny.cc", "rebrand.ly", "s.id", "t.ly", "buff.ly", "bl.ink", "short.io", "v.gd", "qrco.de", "tr.ee",
    )

    // web address endings that are cheap and very common in scam texts
    private val oddEndings = setOf(
        "top", "xyz", "click", "icu", "live", "vip", "cyou", "sbs", "buzz", "rest", "cfd", "lol", "mom", "win",
        "bond", "life", "online", "site", "store", "fun", "monster", "work", "quest", "today", "info",
    )

    // companies scam texts often pretend to be, with the web addresses they really use
    private val companies = mapOf(
        "usps" to setOf("usps.com"),
        "fedex" to setOf("fedex.com"),
        "dhl" to setOf("dhl.com"),
        "ups" to setOf("ups.com"),
        "amazon" to setOf("amazon.com", "amzn.to", "a.co"),
        "paypal" to setOf("paypal.com", "paypal.me"),
        "apple" to setOf("apple.com", "apple.co"),
        "icloud" to setOf("icloud.com"),
        "netflix" to setOf("netflix.com"),
        "chase" to setOf("chase.com"),
        "wellsfargo" to setOf("wellsfargo.com"),
        "bankofamerica" to setOf("bankofamerica.com", "bofa.com"),
        "citi" to setOf("citi.com", "citibank.com"),
        "capitalone" to setOf("capitalone.com"),
        "irs" to setOf("irs.gov"),
        "ezpass" to setOf("e-zpassny.com", "ezpassnj.com", "ezpassva.com", "e-zpassiag.com", "ezpassmd.com"),
        "sunpass" to setOf("sunpass.com"),
        "fastrak" to setOf("bayareafastrak.org", "thetollroads.com"),
        "venmo" to setOf("venmo.com"),
        "zelle" to setOf("zellepay.com"),
        "coinbase" to setOf("coinbase.com"),
        "walmart" to setOf("walmart.com"),
        "costco" to setOf("costco.com"),
        "microsoft" to setOf("microsoft.com"),
        "google" to setOf("google.com", "goo.gle", "g.co"),
        "samsung" to setOf("samsung.com"),
        "verizon" to setOf("verizon.com", "vzw.com"),
        "tmobile" to setOf("t-mobile.com", "t-mo.co"),
        "att" to setOf("att.com", "att.net"),
    )

    private val packageWords = Regex(
        "(package|parcel|shipment|delivery|usps|fedex|\\bups\\b|dhl).{0,80}(held|on hold|failed|unable|undeliver|reschedul|address|fee|pending|returned)|" +
            "(redelivery|delivery fee|incomplete address)",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val accountWords = Regex(
        "(account|card|apple id|password|login|sign[ -]?in|payment).{0,60}(locked|suspended|disabled|on hold|unusual|unauthori[sz]ed|verify|confirm|expired|restricted)|" +
            "(unusual|suspicious) (activity|sign[ -]?in|login)",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val tollWords = Regex("(toll|e-?z ?pass|sunpass|fastrak|turnpike).{0,60}(unpaid|balance|due|overdue|owe|fine|penalt)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val prizeWords = Regex("you('ve| have)? won|winner|prize|gift card|free gift|reward|claim (your|now|it)|congratulations", RegexOption.IGNORE_CASE)
    private val urgentWords = Regex(
        "act now|immediately|urgent|final notice|last (chance|warning|notice)|within (24|48) hours|today only|expires? (today|soon)|avoid (a )?(fine|penalt|suspension)",
        RegexOption.IGNORE_CASE
    )
    private val moneyWords = Regex(
        "crypto|bitcoin|usdt|investment|guaranteed (profit|return)|double your|wire (the )?money|send (a )?gift card|refund of \\$|tax refund",
        RegexOption.IGNORE_CASE
    )
    // "reply Y and reopen this text to activate the link" switches off the phone's own link protection
    private val replyToActivate = Regex(
        "reply (with )?[\"']?(y|yes|1)[\"']?\\b.{0,80}(link|activate|re-?open|click|open)",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    /** Reasons a received text looks like a scam, or an empty list when it doesn't. */
    fun check(body: String): List<Reason> {
        if (body.isBlank() || body.length > MAX_LENGTH) return emptyList()
        val links = Links.find(body)
        val replyTrick = replyToActivate.containsMatchIn(body)
        if (links.isEmpty() && !replyTrick) return emptyList()
        // a sign-in code from a company is not a scam, even with a link to its site
        if (VerificationCodes.find(body) != null && links.all { linkReasons(it).isEmpty() }) return emptyList()

        val reasons = LinkedHashSet<Reason>()
        links.forEach { reasons += linkReasons(it) }
        if (replyTrick) reasons += Reason.REPLY_TO_ACTIVATE
        if (packageWords.containsMatchIn(body)) reasons += Reason.PACKAGE
        if (accountWords.containsMatchIn(body)) reasons += Reason.ACCOUNT
        if (tollWords.containsMatchIn(body)) reasons += Reason.TOLL
        if (prizeWords.containsMatchIn(body)) reasons += Reason.PRIZE
        if (urgentWords.containsMatchIn(body)) reasons += Reason.URGENT
        if (moneyWords.containsMatchIn(body)) reasons += Reason.MONEY
        // an http link on its own is common and harmless, so it only counts together with other signs
        val counted = reasons.filter { it != Reason.NOT_SECURE }
        val flagged = counted.any { it.strong } || counted.size >= 2
        return if (flagged) reasons.toList() else emptyList()
    }

    private val numberHost = Regex("[0-9.]+")

    /** Things worth knowing about one link before opening it. */
    fun linkReasons(link: String): List<Reason> {
        val host = hostOf(link) ?: return emptyList()
        val reasons = ArrayList<Reason>()
        if (host in shorteners || shorteners.any { host.endsWith(".$it") }) reasons += Reason.SHORT_LINK
        if (host.matches(numberHost) || host.contains(':')) reasons += Reason.NUMBER_LINK
        if (host.split('.').any { it.startsWith("xn--") }) reasons += Reason.LOOK_ALIKE_LETTERS
        if (host.substringAfterLast('.') in oddEndings) reasons += Reason.ODD_ENDING
        if (pretendsToBeCompany(host)) reasons += Reason.FAKE_COMPANY
        if (link.startsWith("http://", ignoreCase = true)) reasons += Reason.NOT_SECURE
        return reasons
    }

    /** The web address's name, like "usps.com", in lower case; null for something that isn't a web link. */
    fun hostOf(link: String): String? {
        val withScheme = if (link.contains("://")) link else "https://$link"
        return try {
            Uri.parse(withScheme).host?.lowercase()?.trimEnd('.')?.removePrefix("www.")?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** True when a link's name uses a company's name (or a look-alike such as "paypa1") but isn't that company's site. */
    private fun pretendsToBeCompany(host: String): Boolean {
        // only whole pieces of the address count, so "pineapple.com" or "applebees.com" are not mistaken for Apple
        val pieces = host.split('.', '-').map { piece ->
            piece.replace('0', 'o').replace('1', 'l').replace('3', 'e').replace('5', 's')
        }
        return companies.any { (name, realSites) ->
            val official = realSites.any { host == it || host.endsWith(".$it") } || isCountrySite(host, name)
            !official && pieces.any { it == name }
        }
    }

    /** The company's own site in another country, such as amazon.co.uk or dhl.de. */
    private fun isCountrySite(host: String, name: String): Boolean {
        val ending = countryEndings.firstOrNull { host.endsWith(".$it") } ?: return false
        val rest = host.removeSuffix(".$ending")
        return rest == name || rest.endsWith(".$name")
    }

    private val countryEndings = listOf(
        "co.uk", "com.au", "com.br", "com.mx", "co.jp", "co.nz", "co.in", "com.tr", "co.za",
        "com", "net", "org", "us", "ca", "uk", "de", "fr", "it", "es", "nl", "be", "at", "ch", "se", "no", "dk",
        "fi", "ie", "pl", "pt", "jp", "in", "au", "mx", "br", "sg", "ae"
    )

    fun reasonsText(context: Context, reasons: List<Reason>): String =
        reasons.joinToString("\n") { "• " + context.getString(it.text) }

    private const val MAX_LENGTH = 2000
}

/** Texts the user said are fine, so their scam warning stays away. Kept on the phone only. */
class ScamNotes(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isDismissed(key: String) = prefs.contains(key)

    fun dismiss(key: String) = prefs.edit().putLong(key, System.currentTimeMillis()).apply()

    companion object {
        private const val PREFS = "scam_notes"
    }
}
