package com.scooter1084.texts.helpers

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * The things in a text worth tapping: phone numbers, street addresses, and days with times ("Tues at 4:30",
 * "tomorrow at 5pm", "Dec 18 at 3", "4-5pm"). Plain Kotlin, so it's tested off the phone. Days and times are read
 * from when the text was sent, so "tomorrow" in yesterday's text is today. Also tells a text that's only emoji.
 */
object TextFinds {
    enum class Kind { PHONE, ADDRESS, WHEN }

    /** One thing found: where it is in the text and, for a day or time, when it starts (and ends, if it says). */
    data class Found(
        val start: Int,
        val end: Int,
        val kind: Kind,
        val text: String,
        val starts: LocalDateTime? = null,
        val ends: LocalDateTime? = null,
        val allDay: Boolean = false,
    )

    /** Everything worth tapping in [text], in order, none overlapping. */
    fun find(text: String, sent: LocalDateTime): List<Found> {
        if (text.isBlank() || text.length > MAX_TEXT) return emptyList()
        val found = ArrayList<Found>()
        fun free(start: Int, end: Int) = found.none { start < it.end && it.start < end }
        phones(text).forEach { if (free(it.start, it.end)) found.add(it) }
        addresses(text).forEach { if (free(it.start, it.end)) found.add(it) }
        whens(text, sent).forEach { if (free(it.start, it.end)) found.add(it) }
        return found.sortedBy { it.start }
    }

    // ------------------------------------------------------------------ phone numbers (US, 10 digits)

    private val PHONE = Regex("""(?<![\w@/.+-])(?:\+?1[\s.-]?)?(?:\(\d{3}\)\s?|\d{3}[\s.-]?)\d{3}[\s.-]?\d{4}(?![\w@/-])""")

    private fun phones(text: String) = PHONE.findAll(text).map {
        Found(it.range.first, it.range.last + 1, Kind.PHONE, it.value)
    }.toList()

    // ------------------------------------------------------------------ street addresses (US)

    private const val SUFFIX = "street|st|avenue|ave|road|rd|boulevard|blvd|drive|dr|lane|ln|court|ct|way|place|pl|" +
        "parkway|pkwy|highway|hwy|circle|cir|terrace|ter|trail|trl|loop|square|sq|pike|crossing|xing"

    private val ADDRESS = Regex(
        """(?<![\w$#/.,:-])\d{1,6}[A-Za-z]?\s+((?:[A-Za-z0-9][A-Za-z0-9'-]*\.?\s+){1,3}?)(?i:$SUFFIX)\b\.?""" +
            """(?:,?\s+(?i:apt|apartment|suite|ste|unit)\.?\s*#?[\w-]+|,?\s+#\s?[\w-]+)?""" +
            """(?:,\s*[A-Z][a-zA-Z]+(?:\s[A-Z][a-zA-Z]+){0,2})?(?:,?\s*[A-Z]{2}(?![a-zA-Z]))?(?:\s+\d{5}(?:-\d{4})?)?"""
    )

    // words that make "3 kids at the Court" not an address
    private val NOT_STREET_WORDS = setOf(
        "at", "to", "in", "on", "for", "and", "or", "is", "are", "was", "the", "a", "an", "my", "your", "our", "his",
        "her", "their", "of", "with", "by", "from", "me", "you", "we", "they", "it", "i", "be", "will", "can",
    )

    private fun addresses(text: String) = ADDRESS.findAll(text).mapNotNull { match ->
        if ('\n' in match.value) return@mapNotNull null
        val words = match.groupValues[1].trim().split(Regex("\\s+"))
        val plain = words.all { word ->
            val bare = word.trimEnd('.')
            bare.lowercase() !in NOT_STREET_WORDS && (!word.endsWith('.') || bare.length == 1)
        }
        if (!plain) return@mapNotNull null
        val value = match.value.trimEnd(',', ' ')
        Found(match.range.first, match.range.first + value.length, Kind.ADDRESS, value)
    }.toList()

    // ------------------------------------------------------------------ days and times

    private const val WEEKDAYS = "mon(?:day)?|tue(?:s(?:day)?)?|wed(?:s|nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?"
    private const val MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private const val MERIDIEM = """(?:\s*(am|pm|a\.m\.|p\.m\.)|(a|p)(?![a-z]))"""

    private val MONTH_DAY = Regex("""(?i)\b(?:on\s+)?(?:(?:$WEEKDAYS)\.?,?\s+)?($MONTHS)\.?\s+(\d{1,2})(?:st|nd|rd|th)?\b(?:,?\s+(\d{4})\b)?""")
    private val NUM_DAY = Regex("""(?i)(?<![\w/.$])(on\s+|(?:$WEEKDAYS)\.?,?\s+)?(\d{1,2})/(\d{1,2})(?:/(\d{4}|\d{2}))?(?![\w/])""")
    private val REL_DAY = Regex("""(?i)\b(today|tonight|tomorrow|tmrw|tmr)\b""")
    private val WEEKDAY = Regex("""(?i)\b(?:on\s+)?(?:(this|next)\s+)?($WEEKDAYS)\b\.?""")

    private val RANGE = Regex(
        """(?i)(?<![\w:$.,/])(?:(?:from|between)\s+)?(\d{1,2})(?::([0-5]\d))?\s*(am|pm|a\.m\.|p\.m\.)?\s*(?:-|–|to|and)\s*(\d{1,2})(?::([0-5]\d))?\s*(am|pm|a\.m\.|p\.m\.)(?![\w])"""
    )
    private val TIME = Regex("""(?i)(?<![\w:$.,/])(?:(at|@|by|around|from)\s+)?(\d{1,2})(?::([0-5]\d))?$MERIDIEM?(?![\w:/%])""")
    private val NOON = Regex("""(?i)\b(?:(at|@|by|around)\s+)?(noon|midnight)\b""")

    // what may sit between a day and its time: "Tues at 4:30", "Dec 18, 3pm", "5pm on Friday"
    private val DAY_THEN_TIME = Regex("""(?i)^\s*(?:,|at|@|from|by|around|on)?\s*$""")
    private val TIME_THEN_DAY = Regex("""(?i)^\s*(?:,|on|this|next)?\s*$""")

    private class Day(val start: Int, val end: Int, val date: LocalDate, val strong: Boolean, val evening: Boolean)

    private class Time(
        val start: Int,
        val valueStart: Int,
        val end: Int,
        val hour: Int,
        val minute: Int,
        val meridiem: Char?,
        val endTime: LocalTime?,
        val strong: Boolean,
    ) {
        /** The time of day, reading a bare "at 7" as the evening and "at 9" as the morning (the calendar shows it first). */
        fun at(evening: Boolean): LocalTime {
            val h = when {
                meridiem == 'a' -> if (hour == 12) 0 else hour
                meridiem == 'p' -> if (hour == 12) 12 else hour + 12
                hour >= 13 || hour == 0 -> hour
                evening -> if (hour == 12) 12 else hour + 12
                hour in 1..7 -> hour + 12
                else -> hour
            }
            return LocalTime.of(h, minute)
        }
    }

    private fun whens(text: String, sent: LocalDateTime): List<Found> {
        val days = days(text, sent)
        val times = times(text)
        val used = HashSet<Any>()
        val found = ArrayList<Found>()
        for (time in times) {
            val before = days.lastOrNull { it.end <= time.start && it !in used && DAY_THEN_TIME.matches(text.substring(it.end, time.start)) }
            val after = days.firstOrNull { it.start >= time.end && it !in used && TIME_THEN_DAY.matches(text.substring(time.end, it.start)) }
            val day = before ?: after ?: continue
            used.add(day)
            used.add(time)
            val start = minOf(day.start, time.valueStart)
            val end = maxOf(day.end, time.end)
            val starts = day.date.atTime(time.at(day.evening))
            found.add(Found(start, end, Kind.WHEN, text.substring(start, end), starts, endOf(starts, time)))
        }
        // a time on its own: "at 4:30" is today (tomorrow if it was well past when the text came)
        times.filter { it !in used && it.strong }.forEach { time ->
            var starts = sent.toLocalDate().atTime(time.at(evening = false))
            if (starts.isBefore(sent.minusHours(1))) starts = starts.plusDays(1)
            found.add(Found(time.valueStart, time.end, Kind.WHEN, text.substring(time.valueStart, time.end), starts, endOf(starts, time)))
        }
        // a date on its own ("Dec 18", "on 12/18"): the whole day
        days.filter { it !in used && it.strong }.forEach { day ->
            found.add(Found(day.start, day.end, Kind.WHEN, text.substring(day.start, day.end), day.date.atStartOfDay(), null, allDay = true))
        }
        return found.sortedBy { it.start }
    }

    private fun endOf(starts: LocalDateTime, time: Time): LocalDateTime? {
        val endTime = time.endTime ?: return null
        var ends = starts.toLocalDate().atTime(endTime)
        if (!ends.isAfter(starts)) ends = ends.plusDays(1)
        return ends.takeIf { java.time.Duration.between(starts, it).toHours() < MAX_EVENT_HOURS }
    }

    private fun days(text: String, sent: LocalDateTime): List<Day> {
        val today = sent.toLocalDate()
        val days = ArrayList<Day>()
        fun add(day: Day?) {
            if (day != null && days.none { day.start < it.end && it.start < day.end }) days.add(day)
        }
        MONTH_DAY.findAll(text).forEach { m ->
            // "I may 2..." is not a date: only "May" with a capital M
            if (m.groupValues[1] == "may") return@forEach
            val month = monthOf(m.groupValues[1]) ?: return@forEach
            add(dateOf(today, month, m.groupValues[2].toInt(), m.groupValues[3])?.let { Day(m.range.first, m.range.last + 1, it, true, false) })
        }
        NUM_DAY.findAll(text).forEach { m ->
            val month = m.groupValues[2].toInt()
            if (month !in 1..12) return@forEach
            // "1/2 cup" is not a date; "on 1/2" or "Fri 1/2" is
            add(dateOf(today, month, m.groupValues[3].toInt(), m.groupValues[4])?.let { Day(m.range.first, m.range.last + 1, it, m.groupValues[1].isNotEmpty(), false) })
        }
        REL_DAY.findAll(text).forEach { m ->
            val word = m.groupValues[1].lowercase()
            val date = if (word == "today" || word == "tonight") today else today.plusDays(1)
            add(Day(m.range.first, m.range.last + 1, date, false, word == "tonight"))
        }
        WEEKDAY.findAll(text).forEach { m ->
            val token = m.groupValues[2]
            // "I sat down", "the sun": the short ones only count with a capital letter
            if (token in AMBIGUOUS_DAYS) return@forEach
            val dow = weekdayOf(token) ?: return@forEach
            val date = when {
                today.dayOfWeek != dow -> today.with(TemporalAdjusters.next(dow))
                m.groupValues[1].equals("this", ignoreCase = true) -> today
                else -> today.plusWeeks(1)
            }
            add(Day(m.range.first, m.range.last + 1, date, false, false))
        }
        return days.sortedBy { it.start }
    }

    private fun times(text: String): List<Time> {
        val times = ArrayList<Time>()
        fun add(time: Time?) {
            if (time != null && times.none { time.start < it.end && it.start < time.end }) times.add(time)
        }
        RANGE.findAll(text).forEach { m ->
            val endMeridiem = m.groupValues[6].first().lowercaseChar()
            val startMeridiem = m.groupValues[3].firstOrNull()?.lowercaseChar()
            val endHour = m.groupValues[4].toInt()
            val endMinute = m.groupValues[5].ifEmpty { "0" }.toInt()
            if (endHour !in 1..12) return@forEach
            val endTime = Time(0, 0, 0, endHour, endMinute, endMeridiem, null, true).at(false)
            val startHour = m.groupValues[1].toInt()
            if (startHour !in 1..12) return@forEach
            // "4-5pm": the start shares the end's am/pm, unless that would put it after the end ("11-1pm")
            var meridiem = startMeridiem ?: endMeridiem
            if (startMeridiem == null) {
                val sameHalf = Time(0, 0, 0, startHour, m.groupValues[2].ifEmpty { "0" }.toInt(), meridiem, null, true).at(false)
                if (sameHalf.isAfter(endTime)) meridiem = if (endMeridiem == 'p') 'a' else 'p'
            }
            val valueStart = m.groups[1]!!.range.first
            add(Time(m.range.first, valueStart, m.range.last + 1, startHour, m.groupValues[2].ifEmpty { "0" }.toInt(), meridiem, endTime, true))
        }
        NOON.findAll(text).forEach { m ->
            val hour = if (m.groupValues[2].equals("noon", ignoreCase = true)) 12 else 0
            add(Time(m.range.first, m.groups[2]!!.range.first, m.range.last + 1, hour, 0, null, null, true))
        }
        TIME.findAll(text).forEach { m ->
            val hour = m.groupValues[2].toInt()
            val hasMinutes = m.groupValues[3].isNotEmpty()
            val meridiem = (m.groupValues[4].ifEmpty { m.groupValues[5] }).firstOrNull()?.lowercaseChar()
            val valid = when {
                meridiem != null -> hour in 1..12
                hasMinutes -> hour in 0..23
                else -> hour in 1..12
            }
            if (!valid) return@forEach
            // a bare "at 5" only counts next to a day ("tomorrow at 5"); "4:30" and "5pm" count on their own
            val strong = meridiem != null || hasMinutes
            if (!strong && m.groupValues[1].isEmpty()) return@forEach
            add(Time(m.range.first, m.groups[2]!!.range.first, m.range.last + 1, hour, m.groupValues[3].ifEmpty { "0" }.toInt(), meridiem, null, strong))
        }
        return times.sortedBy { it.start }
    }

    private fun dateOf(today: LocalDate, month: Int, day: Int, year: String): LocalDate? {
        val y = when (year.length) {
            4 -> year.toInt()
            2 -> 2000 + year.toInt()
            else -> today.year
        }
        val date = try {
            LocalDate.of(y, month, day)
        } catch (_: Exception) {
            return null
        }
        // no year and well past: it's next year's ("Jan 5" said in December)
        return if (year.isEmpty() && date.isBefore(today.minusDays(PAST_DAYS))) date.plusYears(1) else date
    }

    private fun monthOf(token: String) = MONTH_NAMES.indexOf(token.take(3).lowercase()).takeIf { it >= 0 }?.plus(1)

    private fun weekdayOf(token: String): DayOfWeek? = when (token.take(3).lowercase()) {
        "mon" -> DayOfWeek.MONDAY
        "tue" -> DayOfWeek.TUESDAY
        "wed" -> DayOfWeek.WEDNESDAY
        "thu" -> DayOfWeek.THURSDAY
        "fri" -> DayOfWeek.FRIDAY
        "sat" -> DayOfWeek.SATURDAY
        "sun" -> DayOfWeek.SUNDAY
        else -> null
    }

    private val MONTH_NAMES = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val AMBIGUOUS_DAYS = setOf("sat", "sun", "wed", "mon")
    private const val PAST_DAYS = 30L
    private const val MAX_EVENT_HOURS = 12L
    private const val MAX_TEXT = 2000

    // ------------------------------------------------------------------ emoji

    /** How many emoji the text is, if it's nothing but emoji (and spaces); 0 if there's anything else. */
    fun emojiOnlyCount(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_EMOJI_TEXT) return 0
        var count = 0
        var joinNext = false
        var flagOpen = false
        var i = 0
        while (i < trimmed.length) {
            val cp = trimmed.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == ZWJ -> {
                    if (count == 0) return 0
                    joinNext = true
                }
                cp == VS16 || cp == VS15 || cp == KEYCAP || cp in SKIN_TONES || cp in TAGS -> if (count == 0) return 0
                Character.isWhitespace(cp) -> {
                    joinNext = false
                    flagOpen = false
                }
                cp in REGIONAL_LETTERS -> {
                    // a flag is two of these letters
                    if (flagOpen) {
                        flagOpen = false
                    } else {
                        flagOpen = true
                        count++
                    }
                }
                isEmojiBase(cp) -> {
                    if (joinNext) joinNext = false else count++
                    flagOpen = false
                }
                cp in '0'.code..'9'.code || cp == '#'.code || cp == '*'.code -> {
                    // a keycap: 1️⃣
                    val next = if (i < trimmed.length) trimmed.codePointAt(i) else -1
                    if (next != VS16 && next != KEYCAP) return 0
                    count++
                }
                else -> return 0
            }
        }
        return count
    }

    private fun isEmojiBase(cp: Int) = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF ||
        cp in 0x2B00..0x2BFF || cp in 0x2190..0x21FF || cp in 0x25A0..0x25FF || cp in OTHER_EMOJI

    private const val ZWJ = 0x200D
    private const val VS16 = 0xFE0F
    private const val VS15 = 0xFE0E
    private const val KEYCAP = 0x20E3
    private val SKIN_TONES = 0x1F3FB..0x1F3FF
    private val TAGS = 0xE0020..0xE007F
    private val REGIONAL_LETTERS = 0x1F1E6..0x1F1FF
    private val OTHER_EMOJI = setOf(0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139, 0x24C2, 0x2934, 0x2935, 0x3030, 0x303D, 0x3297, 0x3299)
    private const val MAX_EMOJI_TEXT = 60
}
