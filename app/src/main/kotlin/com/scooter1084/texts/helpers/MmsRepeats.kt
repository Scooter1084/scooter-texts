package com.scooter1084.texts.helpers

import android.content.Context
import android.provider.Telephony.Mms
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagesDB

/**
 * Picture and group texts stored twice, and the download notices left behind.
 *
 * When a picture or group text arrives, the phone company first sends a download notice, which waits in the phone's
 * message store until the text itself is downloaded. The picture-text library stores the downloaded text, then
 * means to delete that notice, but looks it up by the wrong field (the download address, in the transaction-ID
 * column), so the notice always stayed. Asking again for "waiting" texts (MmsDownloads) then took every leftover
 * notice of the past week for a text that never came, downloaded it again and stored a second copy, each time the
 * chat list opened (December 2026).
 *
 * Here: a notice goes as soon as its text is stored, a notice whose text is stored is never asked for again, a
 * second copy of a text already in its chat is deleted before anyone hears about it, and the copies made then are
 * cleared up once (the first of each stays).
 */
object MmsRepeats {
    private const val PREFS = "mms_repeats"
    private const val KEY_CLEANED = "cleaned_v1"

    /** Only copies stored within this long are cleared up; anything older is left as it is. */
    private const val CLEAN_UP_WITHIN_SECONDS = 21 * 24 * 60 * 60L

    // the message-store values (PduHeaders and Telephony.Mms), written out so the rules below can be tested
    /** A downloaded picture or group text (PduHeaders.MESSAGE_TYPE_RETRIEVE_CONF). */
    private const val TYPE_TEXT = "132"

    /** The phone company's download notice (PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND). */
    private const val TYPE_NOTICE = "130"

    /** Received (Telephony.Mms.MESSAGE_BOX_INBOX). */
    private const val BOX_INBOX = "1"

    private val LOCK = Any()

    /** One stored picture text, as far as telling copies apart goes. */
    data class Stored(
        val id: Long,
        val threadId: Long,
        val messageId: String?,
        val location: String?,
        val dateSeconds: Long,
    )

    /**
     * What makes two stored picture texts the same one, in the same chat: the phone company's own ID for the text
     * (the same in every download of it), else its download address. Null when it has neither.
     */
    fun sameTextKey(text: Stored): String? = when {
        !text.messageId.isNullOrBlank() -> "${text.threadId}|id|${text.messageId}"
        !text.location.isNullOrBlank() -> "${text.threadId}|at|${text.location}"
        else -> null
    }

    /**
     * The copies to delete: each stored picture text that has an earlier one (lower id) that is the same text in
     * the same chat, if it was stored at or after [sinceSeconds]. The first of each always stays.
     */
    fun repeatsToRemove(texts: List<Stored>, sinceSeconds: Long): List<Long> {
        val seen = HashSet<String>()
        val repeats = ArrayList<Long>()
        for (text in texts.sortedBy { it.id }) {
            val key = sameTextKey(text) ?: continue
            if (!seen.add(key) && text.dateSeconds >= sinceSeconds) repeats += text.id
        }
        return repeats
    }

    /**
     * True when the text a download notice stands for ([location], [transactionId]) is already stored. Also true
     * when the store can't be read: then it is not asked for again (a missed retry beats a second copy).
     */
    fun alreadyStored(context: Context, location: String, transactionId: String): Boolean = try {
        context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID),
            "${Mms.MESSAGE_TYPE} = ? AND (${Mms.CONTENT_LOCATION} = ? OR ${Mms.TRANSACTION_ID} = ?)",
            arrayOf(TYPE_TEXT, location, transactionId),
            null
        )?.use { it.moveToFirst() } ?: true
    } catch (_: Exception) {
        true
    }

    /** Deletes the download notices for [location]. Only notices, never a text. */
    fun forgetNotices(context: Context, location: String): Int = try {
        context.contentResolver.delete(
            Mms.CONTENT_URI,
            "${Mms.MESSAGE_TYPE} = ? AND ${Mms.CONTENT_LOCATION} = ?",
            arrayOf(TYPE_NOTICE, location)
        )
    } catch (_: Exception) {
        0
    }

    /**
     * Right after the picture text [id] is stored: its download notice goes, and if the same text was already in
     * its chat, this copy is deleted. True when it was such a copy: then nobody is told about it.
     */
    fun afterStored(context: Context, id: Long): Boolean {
        synchronized(LOCK) {
            try {
                val text = load(context, "${Mms._ID} = ?", arrayOf(id.toString())).firstOrNull() ?: return false
                text.location?.takeIf { it.isNotBlank() }?.let { forgetNotices(context, it) }
                val key = sameTextKey(text) ?: return false
                val earlier = load(
                    context,
                    "${Mms.MESSAGE_TYPE} = ? AND ${Mms.MESSAGE_BOX} = ? AND ${Mms.THREAD_ID} = ? AND ${Mms._ID} < ?",
                    arrayOf(TYPE_TEXT, BOX_INBOX, text.threadId.toString(), id.toString())
                ).any { sameTextKey(it) == key }
                return earlier && delete(context, id)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "mms-repeat-check", e)
                return false
            }
        }
    }

    /**
     * Once: deletes the second copies of picture and group texts stored in the last weeks (the first of each
     * stays), and the download notices of texts already stored. Background thread only.
     */
    fun cleanUpOnce(context: Context) {
        synchronized(LOCK) {
            cleanUp(context.applicationContext)
        }
    }

    private fun cleanUp(app: Context) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_CLEANED, false)) return
        val texts = load(app, "${Mms.MESSAGE_TYPE} = ? AND ${Mms.MESSAGE_BOX} = ?", arrayOf(TYPE_TEXT, BOX_INBOX))
        val since = System.currentTimeMillis() / 1000L - CLEAN_UP_WITHIN_SECONDS
        val threadOf = texts.associate { it.id to it.threadId }
        val chats = HashSet<Long>()
        var removed = 0
        for (id in repeatsToRemove(texts, since)) {
            if (delete(app, id)) {
                removed++
                threadOf[id]?.let { chats += it }
            }
        }
        val storedAt = texts.mapNotNull { it.location?.takeIf(String::isNotBlank) }.toHashSet()
        var notices = 0
        for (notice in load(app, "${Mms.MESSAGE_TYPE} = ?", arrayOf(TYPE_NOTICE))) {
            val location = notice.location ?: continue
            if (location in storedAt) notices += forgetNotices(app, location)
        }
        prefs.edit().putBoolean(KEY_CLEANED, true).apply()
        if (removed > 0 || notices > 0) {
            ReceiveProblems.note(app, "mms-repeats-cleaned")
            for (threadId in chats) {
                try {
                    app.getConversations(threadId).firstOrNull()?.let { app.insertOrUpdateConversation(it) }
                } catch (_: Exception) {
                }
            }
            refreshMessages()
            refreshConversations()
        }
    }

    private fun load(context: Context, selection: String, args: Array<String>): List<Stored> {
        val list = ArrayList<Stored>()
        val projection = arrayOf(Mms._ID, Mms.THREAD_ID, Mms.MESSAGE_ID, Mms.CONTENT_LOCATION, Mms.DATE)
        context.contentResolver.query(Mms.CONTENT_URI, projection, selection, args, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                list += Stored(
                    id = cursor.getLong(0),
                    threadId = cursor.getLong(1),
                    messageId = cursor.getString(2),
                    location = cursor.getString(3),
                    dateSeconds = cursor.getLong(4),
                )
            }
        }
        return list
    }

    /** Deletes one stored picture text (and the app's own copy of it). */
    private fun delete(context: Context, id: Long): Boolean = try {
        val gone = context.contentResolver.delete(Mms.CONTENT_URI, "${Mms._ID} = ?", arrayOf(id.toString())) > 0
        if (gone) {
            try {
                context.messagesDB.delete(id)
            } catch (_: Exception) {
            }
        }
        gone
    } catch (_: Exception) {
        false
    }
}
