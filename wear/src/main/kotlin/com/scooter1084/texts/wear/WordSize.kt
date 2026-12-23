package com.scooter1084.texts.wear

import android.content.Context

/** How big the words in a chat are on this watch (pinch, or Aa in a chat). 1 is the usual size. */
object WordSize {
    const val SMALLEST = 0.8f
    const val BIGGEST = 2f
    const val STEP = 0.15f
    const val USUAL = 1f
    private const val PREFS = "word_size"
    private const val KEY = "scale"

    fun get(context: Context): Float =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY, USUAL).coerceIn(SMALLEST, BIGGEST)

    fun set(context: Context, scale: Float) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY, scale).apply()
    }
}
