package com.scooter1084.texts.helpers

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.getMMSSender
import com.scooter1084.texts.extensions.getThreadParticipants
import com.scooter1084.texts.models.Conversation

/**
 * Who wrote the newest text in each group chat, for the chat list ("Jane: See you at 5", or "You: ..."). Read from
 * the phone off the screen's thread, and kept until that chat's newest text changes.
 */
object LastWriters {
    // thread -> (the chat's date it was worked out for, the first name or "You"; empty when not known)
    private val known = HashMap<Long, Pair<Long, String>>()

    fun of(context: Context, chats: List<Conversation>): Map<Long, String> {
        val result = HashMap<Long, String>()
        for (chat in chats) {
            if (!chat.isGroupConversation) continue
            val date = chat.date.toLong()
            val cached = synchronized(known) { known[chat.threadId] }
            val name = if (cached != null && cached.first == date) {
                cached.second
            } else {
                val found = (
                    try {
                        find(context, chat.threadId)
                    } catch (_: Exception) {
                        null
                    }
                    ).orEmpty()
                synchronized(known) { known[chat.threadId] = date to found }
                found
            }
            if (name.isNotEmpty()) result[chat.threadId] = name
        }
        return result
    }

    private fun find(context: Context, threadId: Long): String? {
        val thread = arrayOf(threadId.toString())
        var smsDate = -1L
        var smsType = 0
        var smsAddress = ""
        context.contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms.DATE, Sms.TYPE, Sms.ADDRESS), "${Sms.THREAD_ID} = ?", thread, "${Sms.DATE} DESC LIMIT 1"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                smsDate = cursor.getLong(0)
                smsType = cursor.getInt(1)
                smsAddress = cursor.getString(2).orEmpty()
            }
        }
        var mmsDate = -1L
        var mmsBox = 0
        var mmsId = 0L
        context.contentResolver.query(
            Mms.CONTENT_URI, arrayOf(Mms.DATE, Mms.MESSAGE_BOX, Mms._ID), "${Mms.THREAD_ID} = ?", thread, "${Mms.DATE} DESC LIMIT 1"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                // picture and group texts keep their time in seconds
                mmsDate = cursor.getLong(0) * MILLIS
                mmsBox = cursor.getInt(1)
                mmsId = cursor.getLong(2)
            }
        }
        if (smsDate < 0 && mmsDate < 0) return null
        val address = if (mmsDate >= smsDate) {
            if (mmsBox != Mms.MESSAGE_BOX_INBOX) return context.getString(R.string.last_writer_you)
            context.getMMSSender(mmsId)
        } else {
            if (smsType != Sms.MESSAGE_TYPE_INBOX) return context.getString(R.string.last_writer_you)
            smsAddress
        }
        if (address.isEmpty()) return null
        val people = context.getThreadParticipants(threadId, null)
        val index = people.indexOfFirst { it.doesHavePhoneNumber(address) }
        return if (index >= 0) GroupNames.firstNames(people.map { it.name })[index] else null
    }

    private const val MILLIS = 1000L
}
