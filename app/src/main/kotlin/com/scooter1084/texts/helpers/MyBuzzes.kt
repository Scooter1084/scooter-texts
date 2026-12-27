package com.scooter1084.texts.helpers

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/**
 * The buzzes made on the Make your own buzz screen. Each keeps its number for good, and a number is never used twice:
 * Android keeps a notification channel's buzz forever, so a new buzz must never get an old one's channel.
 */
class MyBuzzes(context: Context) {
    class Buzz(val id: Int, val name: String, val pattern: LongArray, val deleted: Boolean = false)

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The buzzes shown in the lists. */
    fun all(): List<Buzz> = saved().filterNot { it.deleted }

    /** A buzz by its number, a deleted one too, so chats still using it keep buzzing the same on the watch. */
    fun find(id: Int): Buzz? = saved().firstOrNull { it.id == id }

    private fun saved(): List<Buzz> = try {
        val list = JSONArray(prefs.getString(KEY_LIST, "[]"))
        (0 until list.length()).mapNotNull { index ->
            val item = list.optJSONObject(index) ?: return@mapNotNull null
            val times = item.optJSONArray("pattern") ?: return@mapNotNull null
            Buzz(item.optInt("id"), item.optString("name"), LongArray(times.length()) { times.optLong(it) }, item.optBoolean("deleted"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Saves a new buzz and gives back its number. */
    fun add(name: String, pattern: LongArray): Int {
        val id = max(prefs.getInt(KEY_NEXT, FIRST_ID), FIRST_ID)
        val list = saved() + Buzz(id, name, pattern)
        prefs.edit().putString(KEY_LIST, toJson(list)).putInt(KEY_NEXT, id + 1).commit()
        return id
    }

    /** Takes a buzz off the lists. Chats already using it keep it until another is picked. */
    fun remove(id: Int) {
        val list = saved().map { if (it.id == id) Buzz(it.id, it.name, it.pattern, deleted = true) else it }
        prefs.edit().putString(KEY_LIST, toJson(list)).commit()
    }

    private fun toJson(list: List<Buzz>): String {
        val array = JSONArray()
        list.forEach { buzz ->
            array.put(
                JSONObject().put("id", buzz.id).put("name", buzz.name).put("pattern", JSONArray(buzz.pattern.toList()))
                    .put("deleted", buzz.deleted)
            )
        }
        return array.toString()
    }

    companion object {
        private const val PREFS = "my_buzzes"
        private const val KEY_LIST = "list"
        private const val KEY_NEXT = "next"
        /** Made buzzes are saved as this number and up; the built-in ones are below it. */
        const val FIRST_ID = 100
        /** How many made buzzes can be kept. */
        const val MOST = 20
        /** The longest a made buzz can be, and how many taps it can have. */
        const val LONGEST_MILLIS = 8_000L
        const val MOST_TAPS = 30
        /** A tap shorter than this can hardly be felt, so it's made this long. */
        const val SHORTEST_BUZZ = 40L
        /** Two taps closer than this would blur into one, so the gap is made at least this long. */
        const val SHORTEST_GAP = 40L

        fun isMine(buzz: Int) = buzz >= FIRST_ID

        /**
         * Turns the taps (when each press started and ended, in milliseconds from the first press) into a buzz:
         * wait 0, buzz, pause, buzz, pause… It never runs past [LONGEST_MILLIS].
         */
        fun patternFrom(presses: List<Pair<Long, Long>>): LongArray {
            val out = mutableListOf(0L)
            var total = 0L
            val sorted = presses.sortedBy { it.first }.take(MOST_TAPS)
            sorted.forEachIndexed { index, (start, end) ->
                if (total >= LONGEST_MILLIS) return@forEachIndexed
                if (index > 0) {
                    val gap = max(SHORTEST_GAP, start - sorted[index - 1].second)
                    out += gap
                    total += gap
                }
                val on = min(max(SHORTEST_BUZZ, end - start), max(SHORTEST_BUZZ, LONGEST_MILLIS - total))
                out += on
                total += on
            }
            // a pause with no buzz after it means nothing
            if (out.size % 2 == 1 && out.size > 1) out.removeAt(out.lastIndex)
            return if (out.size < 2) LongArray(0) else out.toLongArray()
        }

        /** How long a buzz lasts, in milliseconds. */
        fun lengthOf(pattern: LongArray) = pattern.sum()
    }
}
