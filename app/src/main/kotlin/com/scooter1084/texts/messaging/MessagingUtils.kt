package com.scooter1084.texts.messaging

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony.Sms
import android.telephony.PhoneNumberUtils
import android.telephony.SmsMessage
import android.util.Patterns
import android.widget.Toast
import com.klinker.android.send_message.Message
import com.klinker.android.send_message.Settings
import com.klinker.android.send_message.Transaction
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.json.JSONArray
import org.json.JSONObject
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.isPlainTextMimeType
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.smsSender
import com.scooter1084.texts.messaging.SmsException.Companion.EMPTY_DESTINATION_ADDRESS
import com.scooter1084.texts.messaging.SmsException.Companion.ERROR_PERSISTING_MESSAGE
import com.scooter1084.texts.messaging.SmsException.Companion.ERROR_SENDING_MESSAGE
import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.receivers.MmsSentReceiver
import java.util.UUID

class MessagingUtils(val context: Context) {

    /**
     * Set when a group text sent separately went to nobody: its copy in the group chat (shown as not sent). Sent
     * again with this as its place, it only goes to the people whose copy didn't go.
     */
    var groupCopyNotSent: Long? = null
        private set

    /**
     * Insert an SMS to the given URI with thread_id specified. With [messageId] it goes in that text's place; with
     * [onlyIfFailed] too, only while that text still shows as not sent (looked at and changed in one step, so two
     * tries at once can't both send it), otherwise [NOT_FAILED_ANY_MORE] is thrown.
     */
    private fun insertSmsMessage(
        subId: Int,
        dest: String,
        text: String,
        timestamp: Long,
        threadId: Long,
        status: Int = Sms.STATUS_NONE,
        type: Int = Sms.MESSAGE_TYPE_OUTBOX,
        messageId: Long? = null,
        onlyIfFailed: Boolean = false,
    ): Uri {
        val response: Uri?
        val values = ContentValues().apply {
            put(Sms.ADDRESS, dest)
            put(Sms.DATE, timestamp)
            put(Sms.READ, 1)
            put(Sms.SEEN, 1)
            put(Sms.BODY, text)

            // insert subscription id only if it is a valid one.
            if (subId != Settings.DEFAULT_SUBSCRIPTION_ID) {
                put(Sms.SUBSCRIPTION_ID, subId)
            }

            if (status != Sms.STATUS_NONE) {
                put(Sms.STATUS, status)
            }
            if (type != Sms.MESSAGE_TYPE_ALL) {
                put(Sms.TYPE, type)
            }
            if (threadId != -1L) {
                put(Sms.THREAD_ID, threadId)
            }
        }

        try {
            if (messageId != null) {
                val selection = if (onlyIfFailed) "${Sms._ID} = ? AND ${Sms.TYPE} = ?" else "${Sms._ID} = ?"
                val selectionArgs = if (onlyIfFailed) {
                    arrayOf(messageId.toString(), Sms.MESSAGE_TYPE_FAILED.toString())
                } else {
                    arrayOf(messageId.toString())
                }
                val count = context.contentResolver.update(
                    Sms.CONTENT_URI, values, selection, selectionArgs
                )
                response = if (count > 0) {
                    Uri.parse("${Sms.CONTENT_URI}/${messageId}")
                } else {
                    null
                }
            } else {
                response = context.contentResolver.insert(Sms.CONTENT_URI, values)
            }
        } catch (e: Exception) {
            throw SmsException(ERROR_PERSISTING_MESSAGE, e)
        }
        // it went, or is going, from somewhere else meanwhile (or was deleted): nothing goes from here
        if (response == null && messageId != null && onlyIfFailed) throw SmsException(NOT_FAILED_ANY_MORE)
        return response ?: throw SmsException(ERROR_PERSISTING_MESSAGE)
    }

    /**
     * Send an SMS message given [text] and [addresses]. A [SmsException] is thrown when it went to nobody.
     *
     * To several people it goes to each one separately (see [sendSmsToGroup]): someone it can't go to doesn't stop
     * it going to the others, and the answer says who it didn't go to.
     *
     * With [messageId] (Try again) it goes in that text's place, and only while that text still shows as not sent:
     * one that went or is going meanwhile (tried again from the watch, say), or was deleted, is never sent again,
     * not even as a new text ([NOT_FAILED_ANY_MORE]).
     */
    fun sendSmsMessage(
        text: String,
        addresses: Set<String>,
        subId: Int,
        requireDeliveryReport: Boolean,
        messageId: Long? = null
    ): SmsSendReport {
        if (addresses.size > 1) return sendSmsToGroup(text, addresses, subId, requireDeliveryReport, messageId)

        for (address in addresses) {
            // an email address isn't a phone number: never sent to the digits in it
            if (isEmailAddress(address)) throw SmsException(EMPTY_DESTINATION_ADDRESS)
            if (messageId != null) {
                // still this person's text that didn't go (not one that went since, or another text that got its number)
                val earlier = storedSms(context, messageId)
                if (earlier == null || earlier.type != Sms.MESSAGE_TYPE_FAILED || !sameAddress(earlier.address, address)) {
                    throw SmsException(NOT_FAILED_ANY_MORE)
                }
            }
            val threadId = context.getThreadId(address)
            val messageUri = insertSmsMessage(
                subId = subId, dest = address, text = text,
                timestamp = System.currentTimeMillis(), threadId = threadId,
                messageId = messageId, onlyIfFailed = true
            )
            try {
                context.smsSender.sendMessage(
                    subId = subId, destination = address, body = text, serviceCenter = null,
                    requireDeliveryReport = requireDeliveryReport, messageUri = messageUri
                )
            } catch (e: Exception) {
                updateSmsMessageSendingStatus(messageUri, Sms.Outbox.MESSAGE_TYPE_FAILED)
                throw e // propagate error to caller
            }
        }
        return SmsSendReport()
    }

    /**
     * A group text sent to each person separately. Each person's copy goes in their own chat, and the group chat
     * shows it once (see [GroupStandIns]: "Sending…" until the phone reports back, never Delivered by itself).
     * Members that can't get a plain text (an email address, or no number) are left out before anything goes, so
     * they can never stop it part-way. Someone it can't be handed over for doesn't stop it either: their own chat
     * shows it as not sent, and they are in the answer. Only when it went to nobody is [SmsException] thrown (the group
     * chat's copy then shows it as not sent, and [groupCopyNotSent] says which copy that is).
     */
    private fun sendSmsToGroup(
        text: String,
        addresses: Set<String>,
        subId: Int,
        requireDeliveryReport: Boolean,
        messageId: Long?,
    ): SmsSendReport {
        val usable = addresses.filter { canGetPlainText(it) }
        // an empty member isn't anyone to tell about
        val skipped = addresses.filter { !canGetPlainText(it) && it.isNotBlank() }
        val mergedAddresses = addresses.joinToString(ADDRESS_SEPARATOR)
        val groupThreadId = context.getThreadId(addresses)

        // Tried again from the group chat's copy: only the people whose copy didn't go get it, so nobody gets it
        // twice. One at a time, so the phone and the watch trying it again together can't both send it.
        if (messageId != null) {
            return synchronized(groupResendLock) {
                resendToGroup(messageId, text, mergedAddresses, groupThreadId, subId, requireDeliveryReport, skipped)
            }
        }
        if (usable.isEmpty()) throw SmsException(EMPTY_DESTINATION_ADDRESS)

        // a new group text always goes as new, never in another text's place
        val standIn = insertSmsMessage(
            subId = subId, dest = mergedAddresses, text = text,
            timestamp = System.currentTimeMillis(), threadId = groupThreadId
        )
        val standInId = standIn.lastPathSegment?.toLongOrNull()
        // who it goes to is noted first, so the group chat's copy can show how it went even if the app stops part-way
        val tracked = standInId != null && GroupStandIns.start(context, standInId, usable)

        val notReached = mutableListOf<String>()
        var firstError: Exception? = null
        for (address in usable) {
            var messageUri: Uri? = null
            try {
                val uri = insertSmsMessage(
                    subId = subId, dest = address, text = text,
                    timestamp = System.currentTimeMillis(), threadId = context.getThreadId(address)
                )
                messageUri = uri
                // Noted before it goes, so the phone's report on it always finds the group chat's copy. If it can't be
                // noted it doesn't go: Try again on the group chat's copy could otherwise send it to them twice.
                if (standInId != null && tracked) {
                    val row = uri.lastPathSegment?.toLongOrNull()
                    if (row == null || !GroupStandIns.add(context, standInId, address, row)) {
                        throw SmsException(ERROR_PERSISTING_MESSAGE)
                    }
                }
                context.smsSender.sendMessage(
                    subId = subId, destination = address, body = text, serviceCenter = null,
                    requireDeliveryReport = requireDeliveryReport, messageUri = uri
                )
            } catch (e: Exception) {
                // not handed over for this person: their own chat shows it as not sent, and the others still get it
                if (messageUri != null) updateSmsMessageSendingStatus(messageUri, Sms.Outbox.MESSAGE_TYPE_FAILED)
                if (standInId != null && tracked) {
                    GroupStandIns.add(context, standInId, address, messageUri?.lastPathSegment?.toLongOrNull())
                }
                notReached.add(address)
                if (firstError == null) firstError = e
            }
        }

        val wentToNobody = notReached.size == usable.size
        if (standInId != null && tracked) {
            // the phone may have reported on some copies already
            GroupStandIns.settle(context, standInId)
        } else {
            // not noted (the app's own notes couldn't be written): Sent once handed over, or not sent
            updateSmsMessageSendingStatus(standIn, if (wentToNobody) Sms.MESSAGE_TYPE_FAILED else Sms.MESSAGE_TYPE_SENT)
        }
        if (wentToNobody) {
            // it went to nobody: the group chat's copy shows it as not sent, like a one-to-one text that couldn't go.
            // Sent again (from there, or from the box the words go back to), it goes in that copy's place, so nobody
            // can get it twice.
            if (tracked) groupCopyNotSent = standInId
            throw firstError ?: SmsException(ERROR_SENDING_MESSAGE)
        }
        return SmsSendReport(notReached = notReached, skipped = skipped)
    }

    /**
     * Try again on a group text's copy in the group chat: only the people whose own copy didn't go (it shows as not
     * sent in their chat, or it couldn't even be written) get it, each in their copy's own place. Anyone whose copy
     * went, or is going, is left alone, so nobody gets it twice. Nothing goes when that copy doesn't show as not sent
     * any more ([NOT_FAILED_ANY_MORE]: it was tried again somewhere else meanwhile), or when who already has it isn't
     * known here ([GROUP_NOT_KNOWN]).
     */
    private fun resendToGroup(
        standInId: Long,
        text: String,
        mergedAddresses: String,
        groupThreadId: Long,
        subId: Int,
        requireDeliveryReport: Boolean,
        skipped: List<String>,
    ): SmsSendReport {
        val standIn = storedSms(context, standInId)
        if (standIn == null || standIn.type != Sms.MESSAGE_TYPE_FAILED) throw SmsException(NOT_FAILED_ANY_MORE)
        // Only a group text sent separately from this chat, and noted here. Otherwise who already has it can't be told
        // (one of them may have been sent it again from their own chat), so it isn't sent to anyone from here.
        val isGroupCopy = standIn.threadId == groupThreadId && standIn.address.contains(ADDRESS_SEPARATOR)
        val people = if (isGroupCopy) GroupStandIns.people(context, standInId) else null
        if (people == null) throw SmsException(GROUP_NOT_KNOWN)

        val again = people.filter {
            it.row == 0L || (it.row > 0L && GroupStandIns.copyType(context, it) == Sms.MESSAGE_TYPE_FAILED)
        }
        if (again.isEmpty()) {
            GroupStandIns.settle(context, standInId)
            // it went, or is going, to them meanwhile (tried again in their own chats): nothing more goes
            if (people.any { wentOrGoing(GroupStandIns.copyType(context, it)) }) throw SmsException(NOT_FAILED_ANY_MORE)
            // their copies were deleted: nothing goes, and the words stay in the box
            throw SmsException(ERROR_SENDING_MESSAGE)
        }
        // The group chat's copy shows these words, "Sending…" again until the phone reports back. Only while it still
        // shows as not sent, so this Try again can only be made once.
        insertSmsMessage(
            subId = subId, dest = mergedAddresses, text = text,
            timestamp = System.currentTimeMillis(), threadId = groupThreadId,
            messageId = standInId, onlyIfFailed = true
        )

        val notReached = mutableListOf<String>()
        var handedOver = 0
        var firstError: Exception? = null
        for (person in again) {
            var messageUri: Uri? = null
            try {
                // in their copy's own place, and only while it still shows as not sent there
                val uri = insertSmsMessage(
                    subId = subId, dest = person.address, text = text,
                    timestamp = System.currentTimeMillis(), threadId = context.getThreadId(person.address),
                    messageId = person.row.takeIf { it > 0L }, onlyIfFailed = true
                )
                messageUri = uri
                // a new copy is noted before it goes (if it can't be, it doesn't go)
                if (person.row <= 0L && !GroupStandIns.setRow(context, standInId, person.address, uri.lastPathSegment?.toLongOrNull())) {
                    throw SmsException(ERROR_PERSISTING_MESSAGE)
                }
                context.smsSender.sendMessage(
                    subId = subId, destination = person.address, body = text, serviceCenter = null,
                    requireDeliveryReport = requireDeliveryReport, messageUri = uri
                )
                handedOver++
            } catch (e: Exception) {
                // tried again in their own chat meanwhile: it goes to them from there, not twice
                if (messageUri == null && e is SmsException && e.errorCode == NOT_FAILED_ANY_MORE) continue
                if (messageUri != null) updateSmsMessageSendingStatus(messageUri, Sms.Outbox.MESSAGE_TYPE_FAILED)
                notReached.add(person.address)
                if (firstError == null) firstError = e
            }
        }
        GroupStandIns.settle(context, standInId)
        if (handedOver == 0) {
            val someoneHasIt = people.any { wentOrGoing(GroupStandIns.copyType(context, it)) }
            // it went (or is going) to the others: only partly sent, and nothing more goes from here (the note says
            // who it didn't go to)
            if (someoneHasIt && notReached.isNotEmpty()) return SmsSendReport(notReached = notReached, skipped = skipped)
            if (someoneHasIt) throw SmsException(NOT_FAILED_ANY_MORE)
            if (notReached.isEmpty()) throw SmsException(ERROR_SENDING_MESSAGE)
            // it went to nobody this time either: the group chat's copy shows it as not sent again, and it is still
            // the place it goes when sent again
            groupCopyNotSent = standInId
            throw firstError ?: SmsException(ERROR_SENDING_MESSAGE)
        }
        return SmsSendReport(notReached = notReached, skipped = skipped)
    }

    /** Whether [id] is a plain text in chat [threadId] that shows as not sent (Try again sends it in its own place). */
    fun isFailedText(id: Long, threadId: Long): Boolean {
        val stored = storedSms(context, id) ?: return false
        return stored.type == Sms.MESSAGE_TYPE_FAILED && stored.threadId == threadId
    }

    fun updateSmsMessageSendingStatus(messageUri: Uri?, type: Int) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(Sms.Outbox.TYPE, type)
        }

        try {
            if (messageUri != null) {
                resolver.update(messageUri, values, null, null)
            } else {
                // mark latest sms as sent, need to check if this is still necessary (or reliable)
                // as this was taken from android-smsmms. The messageUri shouldn't be null anyway
                val cursor = resolver.query(Sms.Outbox.CONTENT_URI, null, null, null, null)
                cursor?.use {
                    if (cursor.moveToFirst()) {
                        @SuppressLint("Range")
                        val id = cursor.getString(cursor.getColumnIndex(Sms.Outbox._ID))
                        val selection = "${Sms._ID} = ?"
                        val selectionArgs = arrayOf(id.toString())
                        resolver.update(Sms.Outbox.CONTENT_URI, values, selection, selectionArgs)
                    }
                }
            }
        } catch (e: Exception) {
            context.showErrorToast(e)
        }
    }

    fun getSmsMessageFromDeliveryReport(intent: Intent): SmsMessage? {
        val pdu = intent.getByteArrayExtra("pdu")
        val format = intent.getStringExtra("format")
        return SmsMessage.createFromPdu(pdu, format)
    }

    /**
     * Reads one photo, video or file of a picture message whole, before anything is sent. Null when it can't be
     * read: then nothing of that text may be sent (not the words without it).
     */
    fun readMmsMedia(attachment: Attachment, showErrors: Boolean = true): MmsMedia? {
        return try {
            val bytes = context.contentResolver.openInputStream(attachment.getUri())?.use { it.readBytes() }
            if (bytes == null) {
                if (showErrors) context.toast(org.fossify.commons.R.string.unknown_error_occurred, Toast.LENGTH_LONG)
                return null
            }
            val mimeType = if (attachment.mimetype.isPlainTextMimeType()) {
                "application/txt"
            } else {
                attachment.mimetype
            }
            MmsMedia(bytes, mimeType, attachment.filename)
        } catch (e: Throwable) {
            if (showErrors) {
                context.showErrorToast(e.localizedMessage ?: context.getString(org.fossify.commons.R.string.unknown_error_occurred))
            }
            null
        }
    }

    /** Hands one picture message to the phone. False when it couldn't be handed over. */
    @Deprecated("TODO: Move/rewrite MMS code into the app.")
    fun sendMmsMessage(
        text: String,
        addresses: List<String>,
        media: MmsMedia?,
        settings: Settings,
        messageId: Long? = null,
        showErrors: Boolean = true,
    ): Boolean {
        return try {
            val transaction = Transaction(context, settings)
            val message = Message(text, addresses.toTypedArray())
            if (media != null) {
                message.addMedia(media.bytes, media.mimeType, media.name, media.name)
            }

            val mmsSentIntent = Intent(context, MmsSentReceiver::class.java)
            mmsSentIntent.putExtra(MmsSentReceiver.EXTRA_ORIGINAL_RESENT_MESSAGE_ID, messageId)
            transaction.setExplicitBroadcastForSentMms(mmsSentIntent)

            transaction.sendNewMessage(message)
            true
        } catch (e: Throwable) {
            if (showErrors) {
                context.showErrorToast(e.localizedMessage ?: context.getString(org.fossify.commons.R.string.unknown_error_occurred))
            }
            false
        }
    }

    fun maybeShowErrorToast(resultCode: Int, errorCode: Int, noDefault: Boolean = false) {
        context.getSmsSendingError(resultCode, errorCode, noDefault)?.let { msg ->
            context.toast(msg = msg, length = Toast.LENGTH_LONG)
        }
    }

    companion object {
        const val ADDRESS_SEPARATOR = "|"

        /**
         * [SmsException] code: Try again on a text that doesn't show as not sent any more (it went, or is going, from
         * somewhere else meanwhile, or it was deleted). Nothing went.
         */
        const val NOT_FAILED_ANY_MORE = -101

        /**
         * [SmsException] code: Try again on a group text's copy in the group chat when who already got it isn't known
         * here. Nothing went.
         */
        const val GROUP_NOT_KNOWN = -102

        /** Group texts are tried again one at a time, so two tries at once can't both send to the same person. */
        private val groupResendLock = Any()

        /** An email address: a plain text never goes to it (it would go to the digits in it). */
        fun isEmailAddress(address: String): Boolean = Patterns.EMAIL_ADDRESS.matcher(address).matches()

        /** Whether a plain text can go to this member: a phone number, not an email address or nothing at all. */
        fun canGetPlainText(address: String): Boolean =
            !isEmailAddress(address) && !PhoneNumberUtils.stripSeparators(address).isNullOrEmpty()
    }
}

/** Who a text sent to each person separately didn't go to (see [MessagingUtils.sendSmsMessage]). */
class SmsSendReport(
    /** Couldn't be handed over for these people: their own chat shows it as not sent. */
    val notReached: List<String> = emptyList(),
    /** Members that can't get a plain text (an email address): it was never tried for them. */
    val skipped: List<String> = emptyList(),
)

/** One photo, video or file of a picture message, read whole before anything is sent. */
class MmsMedia(val bytes: ByteArray, val mimeType: String, val name: String)

/** A plain text in the phone's store: its type, who it's to or from, and its chat. */
private class StoredSms(val type: Int, val address: String, val threadId: Long)

/** The plain text numbered [id] in the phone's store, or null when it isn't there. Throws when the store can't be read. */
private fun readStoredSms(context: Context, id: Long): StoredSms? {
    val cursor = context.contentResolver.query(
        Sms.CONTENT_URI, arrayOf(Sms.TYPE, Sms.ADDRESS, Sms.THREAD_ID), "${Sms._ID} = ?", arrayOf(id.toString()), null
    ) ?: throw IllegalStateException("store")
    return cursor.use { if (it.moveToFirst()) StoredSms(it.getInt(0), it.getString(1).orEmpty(), it.getLong(2)) else null }
}

/** The same, or null when the store can't be read either. */
private fun storedSms(context: Context, id: Long): StoredSms? = try {
    readStoredSms(context, id)
} catch (_: Exception) {
    null
}

/** The same person's number, written either way (+1 555… or 555…). */
private fun sameAddress(one: String, other: String): Boolean = one == other || PhoneNumberUtils.compare(one, other)

/** A plain text that went, or is being sent (the phone hasn't reported on it yet). */
private fun wentOrGoing(type: Int?): Boolean =
    type == Sms.MESSAGE_TYPE_SENT || type == Sms.MESSAGE_TYPE_OUTBOX || type == Sms.MESSAGE_TYPE_QUEUED

/**
 * A group text sent to each person separately shows once in the group chat too. That copy says "Sending…" until the
 * phone has reported on the people's own copies: Sent once one of them went, Not sent if none did. It never says
 * Delivered by itself. Kept here: which people's copies belong to which group chat copy, so the phone's reports can
 * be added up, and so Try again on the group chat's copy only goes to the people whose copy didn't go. One that
 * didn't go, or is still going, is kept until it went (or is deleted). Nothing here ever throws.
 */
object GroupStandIns {
    private const val PREFS = "scooter_group_texts"
    private const val GROUP = "g"
    private const val ROW = "r"
    /** One that went is forgotten after a day (the phone reported on its copies long before). */
    private const val KEEP_SENT_MILLIS = 24L * 60 * 60 * 1000
    /** A person's copy not written yet: it is still going to the people before them. */
    private const val PENDING = -1L
    private val lock = Any()
    /** This run of the app: a person still [PENDING] in an earlier run's group text never got it (the app stopped first). */
    private val thisRun = UUID.randomUUID().toString()

    /** One person of a group text, and their own copy's number in the phone's store (0: it couldn't be written, so it didn't go). */
    class Person(val address: String, val row: Long)

    private class Record(val at: Long, val run: String, val people: List<Person>)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A new group chat copy, going to [addresses]. False when it couldn't be noted. */
    fun start(context: Context, standInId: Long, addresses: List<String>): Boolean = try {
        synchronized(lock) {
            forgetOld(context)
            val people = addresses.map { Person(it, PENDING) }
            write(context, standInId, Record(System.currentTimeMillis(), thisRun, people), null)
        }
    } catch (_: Exception) {
        false
    }

    /** A person's copy, written and about to go (null: it couldn't be written, so it didn't go). False when it couldn't be noted. */
    fun add(context: Context, standInId: Long, address: String, row: Long?): Boolean =
        place(context, standInId, address, PENDING, row ?: 0L)

    /** A person whose copy couldn't be written before has one now. False when it couldn't be noted. */
    fun setRow(context: Context, standInId: Long, address: String, row: Long?): Boolean =
        row != null && row > 0L && place(context, standInId, address, 0L, row)

    /** The person [address] whose copy was [wasRow] has [row] now. */
    private fun place(context: Context, standInId: Long, address: String, wasRow: Long, row: Long): Boolean = try {
        synchronized(lock) {
            val record = read(context, standInId) ?: return@synchronized false
            val index = record.people.indexOfFirst { it.address == address && it.row == wasRow }
            if (index < 0) return@synchronized false
            val person = Person(address, row)
            val people = record.people.toMutableList().also { it[index] = person }
            write(context, standInId, Record(record.at, record.run, people), person)
        }
    } catch (_: Exception) {
        false
    }

    /** The people of a group chat copy, or null when it isn't one kept here. */
    fun people(context: Context, standInId: Long): List<Person>? = try {
        synchronized(lock) { read(context, standInId)?.people }
    } catch (_: Exception) {
        null
    }

    /** The group chat copy a person's own copy belongs to, or null (checked against the phone's store). */
    fun groupOf(context: Context, row: Long): Long? = try {
        synchronized(lock) {
            val standInId = prefs(context).getLong(ROW + row, 0L).takeIf { it > 0L } ?: return@synchronized null
            val person = read(context, standInId)?.people?.firstOrNull { it.row == row } ?: return@synchronized null
            // the same copy, not a newer text that got its number after it was deleted
            standInId.takeIf { copyType(context, person) != null }
        }
    } catch (_: Exception) {
        null
    }

    /** After the phone reported on a person's copy: the group chat copy shows how they went together. */
    fun settleFor(context: Context, row: Long) {
        groupOf(context, row)?.let { settle(context, it) }
    }

    /**
     * Works out the group chat copy from the people's copies, and writes it to the phone's store and to the app's own
     * copy in one step: Sent once one went, Not sent when none went, "Sending…" otherwise (a copy still being sent
     * never counts as not sent). Its type now, or null if it isn't known.
     */
    fun settle(context: Context, standInId: Long): Int? = try {
        synchronized(lock) {
            val record = read(context, standInId) ?: return@synchronized null
            // still the group chat's copy (a deleted one's number may have gone to another text since)
            val standIn = storedSms(context, standInId) ?: return@synchronized null
            if (!standIn.address.contains(MessagingUtils.ADDRESS_SEPARATOR)) return@synchronized null
            val types = record.people.map { typeOf(context, it) }
            val settled = when {
                types.any { it == Sms.MESSAGE_TYPE_SENT } -> Sms.MESSAGE_TYPE_SENT
                // one that went whose copy was deleted since: it still went
                standIn.type == Sms.MESSAGE_TYPE_SENT && types.any { it == null } -> Sms.MESSAGE_TYPE_SENT
                // a copy that couldn't be written, or was deleted since, didn't go as far as can be known
                types.all { it == null || it == Sms.MESSAGE_TYPE_FAILED } -> Sms.MESSAGE_TYPE_FAILED
                else -> Sms.MESSAGE_TYPE_OUTBOX
            }
            if (standIn.type != settled) {
                val values = ContentValues().apply { put(Sms.TYPE, settled) }
                context.contentResolver.update(ContentUris.withAppendedId(Sms.CONTENT_URI, standInId), values, null, null)
            }
            // the app's own copy too, in the same step, so the chat never shows an older one
            try {
                context.messagesDB.updateType(standInId, settled)
            } catch (_: Exception) {
            }
            settled
        }
    } catch (_: Exception) {
        null
    }

    /** A person's copy, as far as the group chat copy goes: still going, didn't go, or its type in the store. */
    private fun typeOf(context: Context, person: Person): Int? = when {
        person.row == PENDING -> Sms.MESSAGE_TYPE_OUTBOX
        person.row <= 0L -> Sms.MESSAGE_TYPE_FAILED
        else -> copyType(context, person)
    }

    /** The type of a person's own copy, or null when it isn't there any more (or its number is another text's now). */
    fun copyType(context: Context, person: Person): Int? {
        if (person.row <= 0L) return null
        val stored = storedSms(context, person.row) ?: return null
        return if (sameAddress(stored.address, person.address)) stored.type else null
    }

    /**
     * When the app starts: every group chat copy kept here shows how its people's copies went (the app may have stopped
     * before the phone reported back). If the app stopped part-way through sending one, the people it hadn't come to
     * yet never got it: they count as not sent, and Try again on the group chat copy reaches them.
     */
    fun afterAppStart(context: Context) {
        val ids = try {
            synchronized(lock) {
                forgetOld(context)
                val kept = prefs(context).all.keys.filter { it.startsWith(GROUP) }.mapNotNull { it.removePrefix(GROUP).toLongOrNull() }
                kept.forEach { id ->
                    try {
                        val record = read(context, id)
                        if (record != null && record.run != thisRun && record.people.any { it.row == PENDING }) {
                            val people = record.people.map { if (it.row == PENDING) Person(it.address, 0L) else it }
                            write(context, id, Record(record.at, record.run, people), null)
                        }
                    } catch (_: Exception) {
                    }
                }
                kept
            }
        } catch (_: Exception) {
            emptyList<Long>()
        }
        ids.forEach { settle(context, it) }
    }

    /**
     * Forgets a group text once its copy in the group chat went (a day on) or isn't there any more. One that didn't
     * go, or is still going, is kept, so Try again on it never sends to someone twice.
     */
    private fun forgetOld(context: Context) {
        val cutoff = System.currentTimeMillis() - KEEP_SENT_MILLIS
        val prefs = prefs(context)
        val all = prefs.all
        val editor = prefs.edit()
        val forgotten = mutableSetOf<Long>()
        all.keys.filter { it.startsWith(GROUP) }.forEach { key ->
            val id = key.removePrefix(GROUP).toLongOrNull() ?: return@forEach
            val record = try {
                read(context, id)
            } catch (_: Exception) {
                null
            }
            val forget = if (record == null) {
                true
            } else {
                // the store can't be read just now: kept, and looked at again next time
                val standIn = try {
                    readStoredSms(context, id)
                } catch (_: Exception) {
                    return@forEach
                }
                standIn == null || !standIn.address.contains(MessagingUtils.ADDRESS_SEPARATOR) ||
                    (standIn.type == Sms.MESSAGE_TYPE_SENT && record.at < cutoff)
            }
            if (forget) {
                editor.remove(key)
                forgotten.add(id)
            }
        }
        // which group text a person's copy belongs to, once that group text is forgotten
        all.forEach { (key, value) ->
            if (key.startsWith(ROW)) {
                val group = value as? Long
                if (group == null || group in forgotten || !all.containsKey(GROUP + group)) editor.remove(key)
            }
        }
        editor.commit()
    }

    private fun read(context: Context, standInId: Long): Record? {
        val raw = prefs(context).getString(GROUP + standInId, null) ?: return null
        val json = JSONObject(raw)
        val list = json.optJSONArray("p") ?: JSONArray()
        val people = (0 until list.length()).map { i ->
            val one = list.getJSONObject(i)
            Person(one.getString("a"), one.optLong("r", 0L))
        }
        return Record(json.optLong("at"), json.optString("run"), people)
    }

    /** Writes the record, and which group chat copy [person]'s own copy belongs to (in one step). False when it couldn't be. */
    private fun write(context: Context, standInId: Long, record: Record, person: Person?): Boolean {
        val list = JSONArray()
        record.people.forEach { list.put(JSONObject().put("a", it.address).put("r", it.row)) }
        val json = JSONObject().put("at", record.at).put("run", record.run).put("p", list)
        val editor = prefs(context).edit().putString(GROUP + standInId, json.toString())
        if (person != null && person.row > 0L) editor.putLong(ROW + person.row, standInId)
        return editor.commit()
    }
}
