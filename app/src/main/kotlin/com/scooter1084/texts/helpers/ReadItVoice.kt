package com.scooter1084.texts.helpers

import android.content.Context

/** Which voice "Read it" uses, and how fast it talks. */
class ReadItVoice(context: Context) {
    private val prefs = context.getSharedPreferences("read_it_voice", Context.MODE_PRIVATE)

    /** 0 to 7 is one of the small built-in voices, 100 and up a natural voice; [PHONE] means the phone's own voice. */
    var voice: Int
        get() = prefs.getInt("voice", DEFAULT_VOICE)
        set(value) = prefs.edit().putInt("voice", value).apply()

    /** Index into [SPEEDS]. */
    var speed: Int
        get() = prefs.getInt("speed", DEFAULT_SPEED).coerceIn(0, SPEEDS.lastIndex)
        set(value) = prefs.edit().putInt("speed", value).apply()

    val speedValue get() = SPEEDS[speed]

    companion object {
        const val PHONE = -1
        const val DEFAULT_VOICE = 1
        const val DEFAULT_SPEED = 1
        val SPEEDS = listOf(0.85f, 1.0f, 1.2f)
    }
}
