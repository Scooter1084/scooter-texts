package com.scooter1084.texts.watch

import android.content.Context
import org.json.JSONArray
import com.scooter1084.texts.R

/** Watch settings live on the phone: the quick replies offered on the watch. */
class WatchSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var phrases: List<String>
        get() {
            val saved = prefs.getString(KEY_PHRASES, null)
                ?: return context.resources.getStringArray(R.array.watch_default_phrases).toList()
            return try {
                val array = JSONArray(saved)
                (0 until array.length()).map { array.getString(it) }
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(value) {
            val cleaned = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_PHRASES)
            prefs.edit().putString(KEY_PHRASES, JSONArray(cleaned).toString()).apply()
        }

    companion object {
        const val MAX_PHRASES = 20
        private const val PREFS = "watch_settings"
        private const val KEY_PHRASES = "phrases"
    }
}
