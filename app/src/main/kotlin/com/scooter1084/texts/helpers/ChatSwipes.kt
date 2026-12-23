package com.scooter1084.texts.helpers

import android.content.Context
import com.scooter1084.texts.R

/** What swiping a chat sideways on the main list does. One action for each direction. */
class ChatSwipes(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var leftToRight: Int
        get() = valid(prefs.getInt(KEY_LEFT_TO_RIGHT, READ))
        set(value) = prefs.edit().putInt(KEY_LEFT_TO_RIGHT, value).apply()

    var rightToLeft: Int
        get() = valid(prefs.getInt(KEY_RIGHT_TO_LEFT, CALL))
        set(value) = prefs.edit().putInt(KEY_RIGHT_TO_LEFT, value).apply()

    companion object {
        const val NONE = 0
        const val READ = 1
        const val CALL = 2
        const val PIN = 3
        const val QUIET = 4

        /** The order the choices are shown in. */
        val ALL = listOf(READ, CALL, PIN, QUIET, NONE)

        fun valid(action: Int) = if (action in ALL) action else NONE

        fun nameOf(action: Int) = when (action) {
            READ -> R.string.swipe_action_read
            CALL -> R.string.swipe_action_call
            PIN -> R.string.swipe_action_pin
            QUIET -> R.string.swipe_action_quiet
            else -> R.string.swipe_action_nothing
        }

        private const val PREFS = "chat_swipes"
        private const val KEY_LEFT_TO_RIGHT = "left_to_right"
        private const val KEY_RIGHT_TO_LEFT = "right_to_left"
    }
}
