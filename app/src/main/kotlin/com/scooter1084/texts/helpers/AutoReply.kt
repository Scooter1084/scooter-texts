package com.scooter1084.texts.helpers

import android.content.Context
import android.telephony.PhoneNumberUtils
import org.fossify.commons.extensions.isNumberBlocked
import org.json.JSONArray
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.updateLastConversationMessage
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.messaging.sendMessageCompat
import java.util.Calendar

/** Someone who never gets the automatic reply. */
data class AutoReplyException(val name: String, val number: String)

/**
 * The "out of office" reply: when it is on, a text from someone gets one automatic answer a day.
 * It is off until the user switches it on. Kept on the phone only.
 */
class AutoReply(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var isOn: Boolean
        get() = prefs.getBoolean(KEY_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_ON, value).apply()

    var message: String
        get() = prefs.getString(KEY_MESSAGE, null)?.takeIf { it.isNotBlank() } ?: context.getString(R.string.auto_reply_default_message)
        set(value) = prefs.edit().putString(KEY_MESSAGE, value.trim()).apply()

    /** One of the WHEN_ values. */
    var whenMode: Int
        get() = prefs.getInt(KEY_WHEN, WHEN_ALWAYS)
        set(value) = prefs.edit().putInt(KEY_WHEN, value).apply()

    /** Daily hours, in minutes after midnight. The end may be earlier than the start, for overnight. */
    var startMinutes: Int
        get() = prefs.getInt(KEY_START_MINUTES, DEFAULT_START_MINUTES)
        set(value) = prefs.edit().putInt(KEY_START_MINUTES, value).apply()

    var endMinutes: Int
        get() = prefs.getInt(KEY_END_MINUTES, DEFAULT_END_MINUTES)
        set(value) = prefs.edit().putInt(KEY_END_MINUTES, value).apply()

    /** First and last day of a date range, each as the start of that day. 0 means not chosen yet. */
    var fromDay: Long
        get() = prefs.getLong(KEY_FROM_DAY, 0L)
        set(value) = prefs.edit().putLong(KEY_FROM_DAY, value).apply()

    var untilDay: Long
        get() = prefs.getLong(KEY_UNTIL_DAY, 0L)
        set(value) = prefs.edit().putLong(KEY_UNTIL_DAY, value).apply()

    /** When on (the usual), only people in the address book get the reply: no strangers, banks or shops. */
    var contactsOnly: Boolean
        get() = prefs.getBoolean(KEY_CONTACTS_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_CONTACTS_ONLY, value).apply()

    var exceptions: List<AutoReplyException>
        get() = try {
            val array = JSONArray(prefs.getString(KEY_EXCEPTIONS, "[]"))
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                AutoReplyException(item.optString("name"), item.optString("number"))
            }
        } catch (_: Exception) {
            emptyList()
        }
        set(value) {
            val array = JSONArray()
            value.distinctBy { digits(it.number) }.forEach {
                array.put(JSONObject().put("name", it.name).put("number", it.number))
            }
            prefs.edit().putString(KEY_EXCEPTIONS, array.toString()).apply()
        }

    /** True when the reply would go out right now: switched on and inside the chosen hours or dates. */
    fun isActiveAt(now: Long = System.currentTimeMillis()): Boolean {
        if (!isOn) return false
        return when (whenMode) {
            WHEN_HOURS -> {
                val calendar = Calendar.getInstance().apply { timeInMillis = now }
                val minute = calendar.get(Calendar.HOUR_OF_DAY) * MINUTES_IN_HOUR + calendar.get(Calendar.MINUTE)
                isWithinHours(minute, startMinutes, endMinutes)
            }

            WHEN_DATES -> isWithinDays(now, fromDay, untilDay)

            else -> true
        }
    }

    /** Whether [address] should get the reply now. Does not send anything. */
    fun shouldReplyTo(address: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!isActiveAt(now)) return false
        val number = digits(address)
        // short codes, company names and email senders cannot take a reply
        if (number.length < MIN_PHONE_DIGITS || address.any { it.isLetter() } || isShortCodeWithLetters(address)) return false
        if (context.isNumberBlocked(address)) return false
        if (contactsOnly && context.getNameFromAddress(address, null) == address) return false
        if (exceptions.any { sameNumber(it.number, address) }) return false
        return prefs.getString(KEY_LAST + number, null) != dayKey(now)
    }

    /**
     * Sends the reply to [address] if they should get one, and remembers it so they get no more today.
     * Call from a background thread. Returns true when a reply was sent.
     */
    fun replyIfNeeded(address: String, threadId: Long, subscriptionId: Int?): Boolean {
        val now = System.currentTimeMillis()
        // checked and remembered in one step (and written down at once): two texts from them arriving together
        // can't both get a reply. Remembered first: if sending fails half-way, a second attempt must not text
        // them twice.
        synchronized(REPLY_LOCK) {
            if (!shouldReplyTo(address, now)) return false
            prefs.edit().putString(KEY_LAST + digits(address), dayKey(now)).commit()
        }
        return try {
            context.sendMessageCompat(message, listOf(address), subscriptionId?.takeIf { it >= 0 }, emptyList())
            context.getMessages(threadId, includeScheduledMessages = false, limit = 1).lastOrNull()?.let {
                context.messagesDB.insertOrUpdate(it)
                context.updateLastConversationMessage(threadId)
            }
            refreshMessages()
            refreshConversations()
            true
        } catch (_: Exception) {
            false
        } catch (_: Error) {
            false
        }
    }

    private fun dayKey(now: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.DAY_OF_YEAR)}"
    }

    companion object {
        const val WHEN_ALWAYS = 0
        const val WHEN_HOURS = 1
        const val WHEN_DATES = 2

        private const val PREFS = "auto_reply"
        private const val KEY_CONTACTS_ONLY = "contacts_only"
        private const val KEY_ON = "on"
        private const val KEY_MESSAGE = "message"
        private const val KEY_WHEN = "when"
        private const val KEY_START_MINUTES = "start_minutes"
        private const val KEY_END_MINUTES = "end_minutes"
        private const val KEY_FROM_DAY = "from_day"
        private const val KEY_UNTIL_DAY = "until_day"
        private const val KEY_EXCEPTIONS = "exceptions"
        private const val KEY_LAST = "last_"
        private const val DEFAULT_START_MINUTES = 22 * 60
        private const val DEFAULT_END_MINUTES = 7 * 60
        private const val MINUTES_IN_HOUR = 60
        private const val MILLIS_IN_DAY = 24 * 60 * 60 * 1000L
        private const val MIN_PHONE_DIGITS = 7
        private const val COMPARE_DIGITS = 10

        /** One reply decision at a time, for the whole app. */
        private val REPLY_LOCK = Any()

        /** True when [minute] (after midnight) falls in the daily hours; an end before the start means overnight. */
        fun isWithinHours(minute: Int, start: Int, end: Int): Boolean =
            if (start <= end) minute in start until end else minute >= start || minute < end

        /** True when [now] falls on or between the first and last chosen days. */
        fun isWithinDays(now: Long, fromDay: Long, untilDay: Long): Boolean =
            fromDay > 0 && untilDay > 0 && now >= fromDay && now < untilDay + MILLIS_IN_DAY

        fun digits(number: String) = number.filter { it.isDigit() }.takeLast(COMPARE_DIGITS)

        fun sameNumber(first: String, second: String): Boolean =
            digits(first).isNotEmpty() && (digits(first) == digits(second) || PhoneNumberUtils.compare(first, second))
    }
}
