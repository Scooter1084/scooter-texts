@file:Suppress("MaxLineLength")
package com.scooter1084.texts.interfaces

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.models.RecycleBinMessage

@Dao
interface MessagesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertOrUpdate(message: Message)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertRecycleBinEntry(recycleBinMessage: RecycleBinMessage)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertOrIgnore(message: Message): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMessages(vararg message: Message)

    @Query("SELECT * FROM messages")
    fun getAll(): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NOT NULL")
    fun getAllRecycleBinMessages(): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NULL AND is_scheduled = 1")
    fun getAllScheduledMessages(): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NOT NULL AND recycle_bin_messages.deleted_ts < :timestamp")
    fun getOldRecycleBinMessages(timestamp: Long): List<Message>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId")
    fun getThreadMessages(threadId: Long): List<Message>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId ORDER BY date DESC LIMIT :limit")
    fun getNewestThreadMessages(threadId: Long, limit: Int): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NULL AND thread_id = :threadId ORDER BY date DESC LIMIT :limit")
    fun getNewestNonRecycledThreadMessages(threadId: Long, limit: Int): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NULL AND thread_id = :threadId")
    fun getNonRecycledThreadMessages(threadId: Long): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NOT NULL AND thread_id = :threadId")
    fun getThreadMessagesFromRecycleBin(threadId: Long): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.date * 1000 <= recycle_bin_messages.deleted_ts WHERE recycle_bin_messages.id IS NULL AND thread_id = :threadId AND is_scheduled = 1")
    fun getScheduledThreadMessages(threadId: Long): List<Message>

    // By id only: a scheduled text moves to a new thread id once the chat really exists, but its alarm keeps the old one.
    @Query("SELECT * FROM messages WHERE id = :messageId AND is_scheduled = 1")
    fun getScheduledMessageWithId(messageId: Long): Message?

    @Query("SELECT COUNT(*) FROM recycle_bin_messages")
    fun getRecycleBinCount(): Int

    // Texts and picture texts are numbered separately by the phone, so a recycle-bin entry's number alone can
    // belong to two different texts; these let the app check which one it really is (see Context.recycledTexts).
    @Query("SELECT * FROM recycle_bin_messages")
    fun getRecycleBinEntries(): List<RecycleBinMessage>

    @Query("SELECT * FROM recycle_bin_messages WHERE id = :id")
    fun getRecycleBinEntry(id: Long): RecycleBinMessage?

    @Query("SELECT * FROM messages WHERE id IN (SELECT id FROM recycle_bin_messages)")
    fun getCachedCopiesOfRecycled(): List<Message>

    @Query("SELECT * FROM messages WHERE id = :id")
    fun getMessageWithId(id: Long): Message?

    @Query("SELECT * FROM messages WHERE body LIKE :text")
    fun getMessagesWithText(text: String): List<Message>

    @Query("SELECT * FROM messages WHERE attachment IS NOT NULL")
    fun getMessagesWithAttachments(): List<Message>

    @Query("UPDATE messages SET read = 1 WHERE id = :id")
    fun markRead(id: Long)

    @Query("UPDATE messages SET read = 0 WHERE id = :id")
    fun markUnread(id: Long)

    @Query("UPDATE messages SET read = 1 WHERE thread_id = :threadId")
    fun markThreadRead(threadId: Long)

    @Query("UPDATE messages SET type = :type WHERE id = :id")
    fun updateType(id: Long, type: Int): Int

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    fun updateStatus(id: Long, status: Int): Int

    @Transaction
    fun delete(id: Long) {
        deleteFromMessages(id)
        deleteFromRecycleBin(id)
    }

    @Query("DELETE FROM messages WHERE id = :id")
    fun deleteFromMessages(id: Long)

    /** A picture text's own copy only: a plain text can have the same number. */
    @Query("DELETE FROM messages WHERE id = :id AND is_mms = 1")
    fun deleteMms(id: Long)

    @Query("DELETE FROM recycle_bin_messages WHERE id = :id")
    fun deleteFromRecycleBin(id: Long)

    @Transaction
    fun deleteThreadMessages(threadId: Long) {
        deleteThreadMessagesFromRecycleBin(threadId)
        deleteAllThreadMessages(threadId)
    }

    @Query("DELETE FROM messages WHERE thread_id = :threadId")
    fun deleteAllThreadMessages(threadId: Long)

    @Query("DELETE FROM recycle_bin_messages WHERE id IN (SELECT id FROM messages WHERE thread_id = :threadId)")
    fun deleteThreadMessagesFromRecycleBin(threadId: Long)

    @Query("DELETE FROM messages")
    fun deleteAll()
}
