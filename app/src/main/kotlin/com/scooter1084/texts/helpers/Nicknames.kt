package com.scooter1084.texts.helpers

import android.content.Context

/**
 * Names the user gave phone numbers inside Scooter Texts, like "Plumber", without adding them to contacts.
 * Kept on the phone only and never sent to anyone. A nickname is shown instead of the number (or contact name).
 */
class Nicknames(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(number: String): String? = keyOf(number)?.let { prefs.getString(it, null) }?.takeIf { it.isNotBlank() }

    fun set(number: String, name: String?) {
        val key = keyOf(number) ?: return
        val cleaned = name?.trim()?.take(MAX_LENGTH)
        if (cleaned.isNullOrEmpty()) prefs.edit().remove(key).apply() else prefs.edit().putString(key, cleaned).apply()
        MessagingCache.participantsCache.evictAll()
    }

    /** Every nickname, keyed the way [keyOf] makes keys, for backups. */
    fun all(): Map<String, String> = prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    /** Adds nicknames from a backup, keeping any the user already has. */
    fun restore(saved: Map<String, String>) {
        val editor = prefs.edit()
        saved.forEach { (key, value) -> if (!prefs.contains(key) && value.isNotBlank()) editor.putString(key, value) }
        editor.apply()
        MessagingCache.participantsCache.evictAll()
    }

    companion object {
        private const val PREFS = "nicknames"
        private const val MAX_LENGTH = 40
        private const val DIGITS_KEPT = 10

        /** The same number written as "+1 (555) 010-0123" or "5550100123" gets the same key. */
        fun keyOf(number: String): String? {
            val digits = number.filter { it.isDigit() }
            if (digits.isEmpty()) return number.trim().lowercase().takeIf { it.isNotEmpty() }
            return digits.takeLast(DIGITS_KEPT)
        }
    }
}
