package com.scooter1084.texts.helpers

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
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
 *
 * Only what the phone company really sent counts as a stored text: its "couldn't get it" answer, which the library
 * stores too, never makes a notice go or a text count as a copy.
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

    /** The phone company's answer was the text itself (PduHeaders.RETRIEVE_STATUS_OK). Most phones leave it empty. */
    private const val RETRIEVED_OK = 128
    private val RETRIEVED_OK_SQL = "(${Mms.RETRIEVE_STATUS} IS NULL OR ${Mms.RETRIEVE_STATUS} = 0 OR ${Mms.RETRIEVE_STATUS} = $RETRIEVED_OK)"

    private val LOCK = Any()

    /** One stored picture text, as far as telling copies apart goes. */
    data class Stored(
        val id: Long,
        val threadId: Long,
        val messageId: String?,
        val location: String?,
        val dateSeconds: Long,
        /** When it was sent, from the text itself (the same in every download of it); 0 when not known. */
        val dateSentSeconds: Long = 0L,
        /** False when what was stored is the phone company's "couldn't get it" answer, not the text. */
        val retrieved: Boolean = true,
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
     * True when [a] and [b] are the same text: both really downloaded, the same chat and key, and sent at the same
     * moment when both say when (a phone company reusing an ID can't make two different texts look the same).
     */
    fun isSameText(a: Stored, b: Stored): Boolean {
        if (!a.retrieved || !b.retrieved) return false
        val key = sameTextKey(a) ?: return false
        if (sameTextKey(b) != key) return false
        return a.dateSentSeconds <= 0L || b.dateSentSeconds <= 0L || a.dateSentSeconds == b.dateSentSeconds
    }

    /**
     * The copies to delete: each stored picture text that has an earlier one (lower id) that is the same text
     * ([isSameText]), if it was stored at or after [sinceSeconds]. The first of each always stays.
     */
    fun repeatsToRemove(texts: List<Stored>, sinceSeconds: Long): List<Long> {
        val kept = HashMap<String, MutableList<Stored>>()
        val repeats = ArrayList<Long>()
        for (text in texts.sortedBy { it.id }) {
            if (!text.retrieved) continue
            val key = sameTextKey(text) ?: continue
            val earlier = kept.getOrPut(key) { ArrayList() }
            if (earlier.any { isSameText(it, text) }) {
                if (text.dateSeconds >= sinceSeconds) repeats += text.id
            } else {
                earlier += text
            }
        }
        return repeats
    }

    /**
     * Whether the text a download notice stands for ([location], [transactionId]) is already stored. Null when the
     * store can't be read: then nothing is done with the notice (it is neither asked for again nor deleted).
     */
    fun alreadyStored(context: Context, location: String, transactionId: String): Boolean? = try {
        context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID),
            "${Mms.MESSAGE_TYPE} = ? AND $RETRIEVED_OK_SQL AND (${Mms.CONTENT_LOCATION} = ? OR ${Mms.TRANSACTION_ID} = ?)",
            arrayOf(TYPE_TEXT, location, transactionId),
            null
        )?.use { it.moveToFirst() }
    } catch (_: Exception) {
        null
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
     * its chat, this copy is deleted. True when it was such a copy (or is already gone): then nobody is told about it.
     */
    fun afterStored(context: Context, id: Long): Boolean {
        synchronized(LOCK) {
            try {
                // can't be read: told about as usual
                val found = loadOrNull(context, "${Mms._ID} = ?", arrayOf(id.toString())) ?: return false
                // already gone: a copy the clean-up took away meanwhile
                val text = found.firstOrNull() ?: return true
                // the phone company's "couldn't get it" answer: the notice stays, so the text can still be asked for
                if (!text.retrieved) return false
                text.location?.takeIf { it.isNotBlank() }?.let { location ->
                    keepNoticeTransactionId(context, id, location)
                    forgetNotices(context, location)
                }
                val earlier = load(
                    context,
                    "${Mms.MESSAGE_TYPE} = ? AND ${Mms.MESSAGE_BOX} = ? AND ${Mms.THREAD_ID} = ? AND ${Mms._ID} < ?",
                    arrayOf(TYPE_TEXT, BOX_INBOX, text.threadId.toString(), id.toString())
                ).any { isSameText(it, text) }
                return earlier && delete(context, id)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "mms-repeat-check", e)
                return false
            }
        }
    }

    /**
     * The library stores a downloaded text with its download address where the phone company's transaction ID
     * belongs, and its own duplicate check looks for that ID. Copied over from the notice before the notice goes, a
     * download notice the phone company sends again for the same text is still known as one already here.
     */
    private fun keepNoticeTransactionId(context: Context, id: Long, location: String) {
        try {
            val noticeId = context.contentResolver.query(
                Mms.CONTENT_URI,
                arrayOf(Mms.TRANSACTION_ID),
                "${Mms.MESSAGE_TYPE} = ? AND ${Mms.CONTENT_LOCATION} = ?",
                arrayOf(TYPE_NOTICE, location),
                null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
            if (noticeId.isNullOrBlank()) return
            val values = ContentValues().apply { put(Mms.TRANSACTION_ID, noticeId) }
            context.contentResolver.update(Mms.CONTENT_URI, values, "${Mms._ID} = ?", arrayOf(id.toString()))
        } catch (_: Exception) {
            // only the library's own duplicate check is weaker: the repeat check here still catches a copy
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
        // only the phone's texting app may delete texts (otherwise Android quietly ignores it): tried again later
        if (!isTextingApp(app)) return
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
        val storedAt = texts.filter { it.retrieved }.mapNotNull { it.location?.takeIf(String::isNotBlank) }.toHashSet()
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

    private fun isTextingApp(context: Context): Boolean = try {
        Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
    } catch (_: Exception) {
        false
    }

    private fun load(context: Context, selection: String, args: Array<String>): List<Stored> =
        loadOrNull(context, selection, args).orEmpty()

    /** Null when the phone's store didn't answer at all. */
    private fun loadOrNull(context: Context, selection: String, args: Array<String>): List<Stored>? {
        val projection = arrayOf(
            Mms._ID, Mms.THREAD_ID, Mms.MESSAGE_ID, Mms.CONTENT_LOCATION, Mms.DATE, Mms.DATE_SENT, Mms.RETRIEVE_STATUS
        )
        return context.contentResolver.query(Mms.CONTENT_URI, projection, selection, args, null)?.use { cursor ->
            val list = ArrayList<Stored>()
            while (cursor.moveToNext()) {
                val status = if (cursor.isNull(6)) 0 else cursor.getInt(6)
                list += Stored(
                    id = cursor.getLong(0),
                    threadId = cursor.getLong(1),
                    messageId = cursor.getString(2),
                    location = cursor.getString(3),
                    dateSeconds = cursor.getLong(4),
                    dateSentSeconds = if (cursor.isNull(5)) 0L else cursor.getLong(5),
                    retrieved = status == 0 || status == RETRIEVED_OK,
                )
            }
            list
        }
    }

    /**
     * Deletes one stored picture text, and the app's own copy of it (a picture text's number only: a plain text
     * with the same number, or anything in the recycle bin, is left alone).
     */
    private fun delete(context: Context, id: Long): Boolean = try {
        val gone = context.contentResolver.delete(Mms.CONTENT_URI, "${Mms._ID} = ?", arrayOf(id.toString())) > 0
        if (gone) {
            try {
                context.messagesDB.deleteMms(id)
            } catch (_: Exception) {
            }
        }
        gone
    } catch (_: Exception) {
        false
    }
}
