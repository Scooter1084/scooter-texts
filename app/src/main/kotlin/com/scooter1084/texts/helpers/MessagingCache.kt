package com.scooter1084.texts.helpers

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.models.SimpleContact
import com.scooter1084.texts.models.NamePhoto

private const val CACHE_SIZE = 512

/** How many picture texts' senders are kept. */
private const val MMS_SENDERS_SIZE = 2048

/** At most this much room for round letter pictures (each one is a small bitmap). */
private const val LETTER_ICONS_BYTES = 8 * 1024 * 1024

object MessagingCache {
    val namePhoto = LruCache<String, NamePhoto>(CACHE_SIZE)
    internal val participantsCache = ThreadParticipantsCache(CACHE_SIZE)

    /**
     * Who sent each picture text (the number, not the name). That never changes for a picture text, so it is
     * asked of the phone only once. Kept by the text's number, date and chat together, so a newer text that got
     * the same number is never taken for an old one.
     */
    private val mmsSenders = LruCache<MmsKey, String>(MMS_SENDERS_SIZE)

    private data class MmsKey(val id: Long, val date: Int, val threadId: Long)

    fun mmsSender(id: Long, date: Int, threadId: Long): String? = mmsSenders.get(MmsKey(id, date, threadId))

    fun putMmsSender(id: Long, date: Int, threadId: Long, sender: String) {
        // an empty answer may only mean the phone hasn't finished storing the text: asked again next time
        if (sender.isEmpty()) return
        mmsSenders.put(MmsKey(id, date, threadId), sender)
    }

    /** Round letter pictures, made once per name and size instead of on every row shown. */
    private val letterIcons = object : LruCache<String, Bitmap>(LETTER_ICONS_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** The round letter picture for [name] (the same picture Fossify makes), made only the first time it's needed. */
    fun letterIcon(context: Context, name: String): Bitmap {
        val size = context.resources.getDimension(org.fossify.commons.R.dimen.normal_icon_size).toInt()
        val key = "$size:$name"
        letterIcons.get(key)?.let { return it }
        val icon = SimpleContactsHelper(context).getContactLetterIcon(name)
        letterIcons.put(key, icon)
        return icon
    }
}

/** How long a chat's people, once checked with the phone, are used without asking the phone again. */
private const val PARTICIPANTS_TRUSTED_MILLIS = 5 * 60 * 1000L

internal class ThreadParticipantsCache(private val maxSize: Int) {
    private val lock = Any()
    private val entries = LruCache<Long, Entry>(maxSize)

    fun get(threadId: Long, recipientNumbers: List<String>): ArrayList<SimpleContact>? {
        val key = recipientNumbers.toRecipientCacheKey()
        synchronized(lock) {
            val entry = entries.get(threadId) ?: return null
            if (entry.recipientNumbers != key) {
                entries.remove(threadId)
                return null
            }

            entry.checkedAt = SystemClock.elapsedRealtime()
            return entry.participants.deepCopyContacts()
        }
    }

    /**
     * A chat's people without asking the phone, when they were checked with the phone a short while ago (a chat's
     * people don't change, but this way a mistake can't last). Null when not known or not checked lately.
     */
    fun getRecent(threadId: Long): ArrayList<SimpleContact>? {
        synchronized(lock) {
            val entry = entries.get(threadId) ?: return null
            val age = SystemClock.elapsedRealtime() - entry.checkedAt
            if (age < 0L || age > PARTICIPANTS_TRUSTED_MILLIS) return null
            return entry.participants.deepCopyContacts()
        }
    }

    fun put(
        threadId: Long,
        recipientNumbers: List<String>,
        participants: ArrayList<SimpleContact>,
    ) {
        if (participants.isEmpty()) return
        synchronized(lock) {
            entries.put(
                threadId,
                Entry(
                    recipientNumbers = recipientNumbers.toRecipientCacheKey(),
                    participants = participants.deepCopyContacts(),
                    checkedAt = SystemClock.elapsedRealtime()
                )
            )
        }
    }

    fun remove(threadId: Long) {
        synchronized(lock) {
            entries.remove(threadId)
        }
    }

    fun evictAll() {
        synchronized(lock) {
            entries.evictAll()
        }
    }

    private class Entry(
        val recipientNumbers: List<String>,
        val participants: ArrayList<SimpleContact>,
        var checkedAt: Long,
    )
}

private fun List<String>.toRecipientCacheKey(): List<String> {
    return map { it.trim() }
}

/** A copy of these people that can be changed without changing the originals. */
internal fun ArrayList<SimpleContact>.deepCopyContacts(): ArrayList<SimpleContact> {
    return map { contact ->
        contact.copy(
            phoneNumbers = ArrayList(contact.phoneNumbers.map { it.copy() }),
            birthdays = ArrayList(contact.birthdays),
            anniversaries = ArrayList(contact.anniversaries)
        )
    }.toCollection(ArrayList())
}
