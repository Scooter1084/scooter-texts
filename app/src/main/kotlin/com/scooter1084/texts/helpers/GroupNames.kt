package com.scooter1084.texts.helpers

/**
 * How the people in a group chat are named: by first name, without titles like Dr. or Mr.
 * ("Dr. Jane Smith" is "Jane", "Aunt Sue Miller" is "Aunt Sue"), and with the last name's first letter
 * when two people share a first name ("Sam J." and "Sam L."). A phone number stays as it is.
 * Used for a group's name in the chat list, at the top of the chat, in notifications and on the watch;
 * a chat with one person keeps their whole name.
 */
object GroupNames {

    /** Words left out at the start of a name. */
    private val TITLES = setOf(
        "dr", "doctor", "mr", "mister", "mrs", "ms", "miss", "mx", "prof", "professor",
        "rev", "reverend", "pastor", "fr", "sir", "dame", "hon", "judge", "capt", "captain",
        "coach", "officer", "sgt", "sergeant", "lt", "col", "gen", "det", "rabbi", "atty", "nurse",
    )

    /** Family words that belong with the name after them ("Aunt Sue", "Grandma Jo"). */
    private val FAMILY = setOf(
        "aunt", "auntie", "aunty", "uncle", "grandma", "grandpa", "granny", "gramma", "grampa",
        "nana", "nonna", "papa", "cousin", "sister", "brother",
    )

    /** Words at the end of a name that are not the last name. */
    private val ENDINGS = setOf("jr", "sr", "ii", "iii", "iv", "md", "phd", "dds", "esq")

    private const val TRIMMED = "\"'()[]{}.,;:"

    /** The first name to show for [name]. */
    fun firstName(name: String): String {
        val whole = name.trim()
        // a phone number or a shop's short code: no first name to pick out
        if (whole.isEmpty() || whole.none { it.isLetter() }) return whole
        val words = wordsAfterTitles(whole)
        if (words.isEmpty()) return whole
        // "Smith, Jane": the name after the comma
        if (words.size > 1 && words[0].endsWith(",")) return clean(words[1]).ifEmpty { clean(words[0]) }
        val first = clean(words[0])
        if (words.size > 1 && normalized(words[0]) in FAMILY) {
            val next = clean(words[1])
            if (next.isNotEmpty()) return "$first $next"
        }
        return first.ifEmpty { whole }
    }

    /** The first names for everyone in a group, in the same order as [names]. */
    fun firstNames(names: List<String>): List<String> {
        val firsts = names.map { firstName(it) }
        return firsts.mapIndexed { index, first ->
            val shared = firsts.count { it.equals(first, ignoreCase = true) } > 1
            val initial = if (shared) lastInitial(names[index]) else null
            if (initial != null) "$first $initial." else first
        }
    }

    /** A group's name made from its people: "Jane, Sam, Aunt Sue". */
    fun label(names: List<String>): String = firstNames(names.filter { it.isNotBlank() }).joinToString(", ")

    private fun lastInitial(name: String): Char? {
        val whole = name.trim()
        if (whole.none { it.isLetter() }) return null
        val words = wordsAfterTitles(whole)
        // "Smith, Jane": the last name comes first
        if (words.size > 1 && words[0].endsWith(",")) return clean(words[0]).firstOrNull { it.isLetter() }?.uppercaseChar()
        val rest = words.drop(if (words.isNotEmpty() && normalized(words[0]) in FAMILY) 2 else 1)
            .filter { normalized(it) !in ENDINGS }
        return rest.lastOrNull()?.let { clean(it) }?.firstOrNull { it.isLetter() }?.uppercaseChar()
    }

    private fun wordsAfterTitles(whole: String): List<String> {
        val words = whole.split(Regex("\\s+")).filter { it.isNotEmpty() }
        var start = 0
        // a title is left out only when a name follows it ("Coach" alone stays "Coach")
        while (start < words.size - 1 && normalized(words[start]) in TITLES) start++
        return words.drop(start)
    }

    private fun normalized(word: String) = clean(word).lowercase()

    private fun clean(word: String) = word.trim { it in TRIMMED }
}
