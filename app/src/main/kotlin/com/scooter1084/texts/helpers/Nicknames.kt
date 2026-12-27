package com.scooter1084.texts.helpers

import android.content.Context

/**
 * Names the user gave phone numbers inside Scooter Texts, like "Plumber", without adding them to contacts.
 * Kept on the phone only and never sent to anyone. A nickname is shown instead of the number (or contact name).
 */
class Nicknames(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(number: String): String? {
        val key = keyOf(number) ?: return null
        val found = prefs.getString(key, null) ?: sameNumberKey(key)?.let { prefs.getString(it, null) }
        return found?.takeIf { it.isNotBlank() }
    }

    fun set(number: String, name: String?) {
        val key = keyOf(number) ?: return
        val cleaned = name?.trim()?.take(MAX_LENGTH)
        val editor = prefs.edit()
        // the same number may have been saved written another way (with or without the country code)
        sameNumberKey(key)?.let { editor.remove(it) }
        if (cleaned.isNullOrEmpty()) editor.remove(key) else editor.putString(key, cleaned)
        editor.apply()
        MessagingCache.participantsCache.evictAll()
    }

    /** A saved key for the same phone number written with or without its country code, e.g. 15550188 and 5550188. */
    private fun sameNumberKey(key: String): String? {
        if (key.length < MIN_DIGITS || !key.all { it.isDigit() }) return null
        return prefs.all.keys.firstOrNull { other ->
            other != key && other.length >= MIN_DIGITS && other.all { it.isDigit() } && (other.endsWith(key) || key.endsWith(other))
        }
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
        private const val MIN_DIGITS = 7

        /** The same number written as "+1 (555) 010-0123" or "5550100123" gets the same key. */
        fun keyOf(number: String): String? {
            val digits = number.filter { it.isDigit() }
            // a sender name such as "AMAZON" or "AX-650012" is kept whole, so two of them never share a nickname
            if (digits.isEmpty() || number.any { it.isLetter() }) return number.trim().lowercase().takeIf { it.isNotEmpty() }
            return digits.takeLast(DIGITS_KEPT)
        }
    }
}
