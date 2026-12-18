package com.scooter1084.texts.helpers

import android.content.Context

/** Which voice "Read it" uses, and how fast it talks. */
class ReadItVoice(context: Context) {
    private val prefs = context.getSharedPreferences("read_it_voice", Context.MODE_PRIVATE)

    /** 0 to 7 is one of the small built-in voices, 100 and up a natural voice; [PHONE] means the phone's own voice. */
    var voice: Int
        get() = prefs.getInt("voice", DEFAULT_VOICE)
        set(value) = prefs.edit().putInt("voice", value).apply()

    /** Index into [SPEEDS]: relaxed, normal, quick. */
    var speed: Int
        get() = prefs.getInt("speed", DEFAULT_SPEED).coerceIn(0, SPEEDS.lastIndex)
        set(value) = prefs.edit().putInt("speed", value).apply()

    /** The speed for the voices built into the app. */
    val speedValue get() = SPEEDS[speed]

    /** The same choice for the phone's own voice, which talks faster at the same number. */
    val phoneSpeedValue get() = PHONE_SPEEDS[speed]

    companion object {
        const val PHONE = -1
        const val DEFAULT_VOICE = 1
        const val DEFAULT_SPEED = 1
        // The built-in voices talk slowly at 1.0 (December 2026: "slow is like slow mo, normal is super slow, fast is
        // slower than a normal person talking"). The slow choice is gone; Relaxed is now a little quicker than the
        // old Faster, Normal is about how a person talks, and Quick is a bit faster than that.
        val SPEEDS = listOf(1.3f, 1.5f, 1.75f)
        val PHONE_SPEEDS = listOf(0.95f, 1.1f, 1.3f)
    }
}
