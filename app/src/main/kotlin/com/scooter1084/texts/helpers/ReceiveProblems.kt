package com.scooter1084.texts.helpers

import android.content.Context
import android.util.Log

/**
 * A short note, kept on the phone only, each time something went wrong while a text was arriving: when, at
 * which step, and the error. Never the words or who it was from. It shows where a text that seemed not to
 * arrive got stuck (read with: adb shell run-as com.scooter1084.texts cat shared_prefs/receive_problems.xml).
 */
object ReceiveProblems {
    private const val PREFS = "receive_problems"
    private const val KEY = "notes"
    private const val MAX_NOTES = 40
    private const val TAG = "ScooterReceive"

    fun note(context: Context, step: String, error: Throwable? = null) {
        val line = "${System.currentTimeMillis()} $step" + (error?.let { " ${it.javaClass.simpleName}: ${it.message.orEmpty().take(200)}" } ?: "")
        Log.w(TAG, line, error)
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            synchronized(this) {
                val notes = prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }.takeLast(MAX_NOTES - 1) + line
                prefs.edit().putString(KEY, notes.joinToString("\n")).apply()
            }
        } catch (_: Exception) {
        }
    }
}
