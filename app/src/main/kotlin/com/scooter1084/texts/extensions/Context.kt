package com.scooter1084.texts.extensions

import android.annotation.SuppressLint
import com.scooter1084.texts.watch.WatchLink
import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.PhoneLookup
import android.provider.OpenableColumns
import android.provider.Telephony.Mms
import android.provider.Telephony.MmsSms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.provider.Telephony.ThreadsColumns
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.text.TextUtils
import androidx.core.net.toUri
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.mms.pdu_alt.PduHeaders
import org.fossify.commons.extensions.areDigitsOnly
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getBlockedNumbers
import org.fossify.commons.extensions.getIntValue
import org.fossify.commons.extensions.getIntValueOr
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getStringValue
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.queryCursor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.trimToComparableNumber
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.DAY_SECONDS
import org.fossify.commons.helpers.MONTH_SECONDS
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isQPlus
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.SimpleContact
import com.scooter1084.texts.R
import com.scooter1084.texts.databases.MessagesDatabase
import com.scooter1084.texts.helpers.AttachmentUtils.parseAttachmentNames
import com.scooter1084.texts.helpers.ChatFlags
import com.scooter1084.texts.helpers.Nicknames
import com.scooter1084.texts.helpers.ChatLooks
import com.scooter1084.texts.helpers.SpamFilter
import com.scooter1084.texts.helpers.Config
import com.scooter1084.texts.helpers.NotificationLooks
import com.scooter1084.texts.helpers.Stars
import com.scooter1084.texts.helpers.VerificationCodes
import com.scooter1084.texts.helpers.FILE_SIZE_NONE
import com.scooter1084.texts.helpers.MAX_MESSAGE_LENGTH
import com.scooter1084.texts.helpers.MESSAGES_LIMIT
import com.scooter1084.texts.helpers.MessagingCache
import com.scooter1084.texts.helpers.deepCopyContacts
import com.scooter1084.texts.helpers.NotificationHelper
import com.scooter1084.texts.helpers.ReceiveProblems
import com.scooter1084.texts.helpers.ShortcutHelper
import com.scooter1084.texts.helpers.generateRandomId
import com.scooter1084.texts.interfaces.AttachmentsDao
import com.scooter1084.texts.interfaces.ConversationsDao
import com.scooter1084.texts.interfaces.DraftsDao
import com.scooter1084.texts.interfaces.MessageAttachmentsDao
import com.scooter1084.texts.interfaces.MessagesDao
import com.scooter1084.texts.messaging.MessagingUtils
import com.scooter1084.texts.messaging.MessagingUtils.Companion.ADDRESS_SEPARATOR
import com.scooter1084.texts.messaging.SmsSender
import com.scooter1084.texts.messaging.scheduleMessage
import com.scooter1084.texts.models.Attachment
import com.scooter1084.texts.models.Conversation
import com.scooter1084.texts.models.Draft
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.models.MessageAttachment
import com.scooter1084.texts.models.NamePhoto
import com.scooter1084.texts.models.RecycleBinMessage
import org.xmlpull.v1.XmlPullParserException
import java.io.FileNotFoundException
import kotlin.time.Duration.Companion.minutes

val Context.config: Config
    get() = Config.newInstance(applicationContext)

val Context.chatLooks: ChatLooks
    get() = ChatLooks(applicationContext)

val Context.stars: Stars
    get() = Stars(applicationContext)

val Context.chatFlags: ChatFlags
    get() = ChatFlags(applicationContext)

/**
 * True when a text that just arrived belongs in the Spam folder: its chat is already there, or the spam setting
 * is on and the text looks like junk from a stranger, or a stranger's text has a blocked word (the chat is then
 * moved there). Someone in the user's contacts, or someone the user has written to, is never spam: a chat the app moved to
 * Spam comes back out when their next text arrives (one the user moved there themselves stays).
 */
fun Context.shouldTreatAsSpam(threadId: Long, address: String, senderName: String, body: String, hasBlockedWord: Boolean = false): Boolean {
    val flags = chatFlags
    val senderIsContact = senderName != address
    // null: the phone couldn't say; then the text is never treated as spam because of it
    val userHasTextedThem = userHasWrittenTo(threadId)
    val known = senderIsContact || userHasTextedThem == true
    if (flags.isSpam(threadId)) {
        if (known && !flags.isSpamByUser(threadId)) {
            flags.setSpam(threadId, false)
            return false
        }
        return true
    }
    if (known || userHasTextedThem == null) return false
    if (!config.filterSpam && !hasBlockedWord) return false
    // from here on: a stranger the user has never written to. A blocked word moves their chat to Spam.
    val isSpam = hasBlockedWord ||
        (config.filterSpam && SpamFilter.looksLikeSpam(body, senderIsContact = false, userHasTextedThem = false))
    if (isSpam) flags.setSpamAutomatically(threadId)
    return isSpam
}

/**
 * Whether the user has ever sent anything to this chat: a text or a picture text, sent, waiting to go or failed.
 * Null when the phone couldn't say.
 */
fun Context.userHasWrittenTo(threadId: Long): Boolean? {
    if (threadId <= 0L) return null
    val args = arrayOf(threadId.toString())
    val smsTypes = listOf(Sms.MESSAGE_TYPE_SENT, Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_FAILED, Sms.MESSAGE_TYPE_QUEUED)
        .joinToString(",")
    val sms = try {
        contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms._ID), "${Sms.THREAD_ID} = ? AND ${Sms.TYPE} IN ($smsTypes)", args, null
        )?.use { it.count > 0 }
    } catch (_: Exception) {
        null
    }
    if (sms == true) return true
    val mmsBoxes = listOf(Mms.MESSAGE_BOX_SENT, Mms.MESSAGE_BOX_OUTBOX, Mms.MESSAGE_BOX_FAILED).joinToString(",")
    val mms = try {
        contentResolver.query(
            Mms.CONTENT_URI, arrayOf(Mms._ID), "${Mms.THREAD_ID} = ? AND ${Mms.MESSAGE_BOX} IN ($mmsBoxes)", args, null
        )?.use { it.count > 0 }
    } catch (_: Exception) {
        null
    }
    if (mms == true) return true
    return if (sms == null || mms == null) null else false
}

/** Why a sender's texts are kept out of sight: the number is blocked, or it isn't in contacts and that setting is on. */
enum class BlockedSender { NONE, BLOCKED, UNKNOWN }

/** Checks a sender against the blocked numbers and the "not in contacts" setting. A failed check never blocks. */
fun Context.blockedSender(address: String): BlockedSender {
    return try {
        when {
            isNumberBlocked(address) -> BlockedSender.BLOCKED
            baseConfig.blockUnknownNumbers -> {
                val notFound = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use { privateCursor ->
                    SimpleContactsHelper(this).existsSync(address, privateCursor) == ContactLookupResult.NotFound
                }
                if (notFound) BlockedSender.UNKNOWN else BlockedSender.NONE
            }

            else -> BlockedSender.NONE
        }
    } catch (e: Exception) {
        ReceiveProblems.note(this, "block-check", e)
        BlockedSender.NONE
    }
}

/** Whether a number is in the user's contacts (the phone's or the app's own). True when the check fails, so nothing is hidden by mistake. */
fun Context.isInContacts(address: String): Boolean {
    return try {
        getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use { privateCursor ->
            SimpleContactsHelper(this).existsSync(address, privateCursor) != ContactLookupResult.NotFound
        }
    } catch (_: Exception) {
        true
    }
}

fun Context.getMessagesDB() = MessagesDatabase.getInstance(this)

val Context.conversationsDB: ConversationsDao
    get() = getMessagesDB().ConversationsDao()

val Context.attachmentsDB: AttachmentsDao
    get() = getMessagesDB().AttachmentsDao()

val Context.messageAttachmentsDB: MessageAttachmentsDao
    get() = getMessagesDB().MessageAttachmentsDao()

val Context.messagesDB: MessagesDao
    get() = getMessagesDB().MessagesDao()

val Context.draftsDB: DraftsDao
    get() = getMessagesDB().DraftsDao()

val Context.notificationHelper
    get() = NotificationHelper(this)

val Context.messagingUtils
    get() = MessagingUtils(this)

val Context.smsSender
    get() = SmsSender.getInstance(applicationContext as Application)

val Context.shortcutHelper get() = ShortcutHelper(this)

fun Context.getMessages(
    threadId: Long,
    dateFrom: Int = -1,
    includeScheduledMessages: Boolean = true,
    limit: Int = MESSAGES_LIMIT,
): ArrayList<Message> {
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms._ID,
        Sms.BODY,
        Sms.TYPE,
        Sms.ADDRESS,
        Sms.DATE,
        Sms.READ,
        Sms.THREAD_ID,
        Sms.SUBSCRIPTION_ID,
        Sms.STATUS
    )

    val rangeQuery = if (dateFrom == -1) "" else "AND ${Sms.DATE} < ${dateFrom.toLong() * 1000}"
    val selection = "${Sms.THREAD_ID} = ? $rangeQuery"
    val selectionArgs = arrayOf(threadId.toString())
    val sortOrder = "${Sms.DATE} DESC LIMIT $limit"

    val blockStatus = HashMap<String, Boolean>()
    val blockedNumbers = getBlockedNumbers()
    // texts from a blocked number are kept (in Spam): in a chat in Spam they show, elsewhere they stay out of sight
    val showBlocked = try {
        chatFlags.isSpam(threadId)
    } catch (_: Exception) {
        false
    }
    var messages = ArrayList<Message>()
    queryCursor(uri, projection, selection, selectionArgs, sortOrder, showErrors = true) { cursor ->
        val senderNumber = cursor.getStringValue(Sms.ADDRESS) ?: return@queryCursor
        val isNumberBlocked = !showBlocked && blockStatus.getOrPut(senderNumber) { isNumberBlocked(senderNumber, blockedNumbers) }
        if (isNumberBlocked) {
            return@queryCursor
        }

        val id = cursor.getLongValue(Sms._ID)
        val body = cursor.getStringValue(Sms.BODY)
        val type = cursor.getIntValue(Sms.TYPE)
        val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
        val senderName = namePhoto.name
        val photoUri = namePhoto.photoUri ?: ""
        val date = (cursor.getLongValue(Sms.DATE) / 1000).toInt()
        val read = cursor.getIntValue(Sms.READ) == 1
        val thread = cursor.getLongValue(Sms.THREAD_ID)
        val subscriptionId = cursor.getIntValueOr(
            key = Sms.SUBSCRIPTION_ID,
            defaultValue = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )

        val status = cursor.getIntValue(Sms.STATUS)
        val participants = senderNumber.split(ADDRESS_SEPARATOR).map { number ->
            val phoneNumber = PhoneNumber(number, 0, "", number)
            val participantPhoto = getNameAndPhotoFromPhoneNumber(number)
            SimpleContact(
                rawId = 0,
                contactId = 0,
                name = participantPhoto.name,
                photoUri = photoUri,
                phoneNumbers = arrayListOf(phoneNumber),
                birthdays = ArrayList(),
                anniversaries = ArrayList()
            )
        }
        val isMMS = false
        val message =
            Message(
                id = id,
                body = body,
                type = type,
                status = status,
                participants = ArrayList(participants),
                date = date,
                read = read,
                threadId = thread,
                isMMS = isMMS,
                attachment = null,
                senderPhoneNumber = senderNumber,
                senderName = senderName,
                senderPhotoUri = photoUri,
                subscriptionId = subscriptionId
            )
        messages.add(message)
    }

    messages.addAll(getMMS(threadId, sortOrder, dateFrom))

    if (includeScheduledMessages) {
        try {
            val scheduledMessages = messagesDB.getScheduledThreadMessages(threadId)
            messages.addAll(scheduledMessages)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    messages = messages
        .filter { it.participants.isNotEmpty() }
        // a scheduled text whose time has passed is still shown: it was not sent (phone off, or sending failed),
        // and tapping it offers Send now, Change and Delete. Once it really goes out its scheduled copy is removed.
        .sortedWith(compareBy<Message> { it.date }.thenBy { it.id })
        .takeLast(limit)
        .toMutableList() as ArrayList<Message>

    return messages
}

// as soon as a message contains multiple recipients it counts as an MMS instead of SMS
fun Context.getMMS(
    threadId: Long? = null,
    sortOrder: String? = null,
    dateFrom: Int = -1,
    uri: Uri = Mms.CONTENT_URI,
): ArrayList<Message> {
    val projection = arrayOf(
        Mms._ID,
        Mms.DATE,
        Mms.READ,
        Mms.MESSAGE_BOX,
        Mms.THREAD_ID,
        Mms.SUBSCRIPTION_ID,
        Mms.STATUS
    )

    var selection: String? = null
    var selectionArgs: Array<String>? = null

    if (threadId == null && dateFrom != -1) {
        // Should not multiply 1000 here, because date in mms's database is different from sms's.
        selection = "${Sms.DATE} < ${dateFrom.toLong()}"
    } else if (threadId != null && dateFrom == -1) {
        selection = "${Sms.THREAD_ID} = ?"
        selectionArgs = arrayOf(threadId.toString())
    } else if (threadId != null) {
        selection = "${Sms.THREAD_ID} = ? AND ${Sms.DATE} < ${dateFrom.toLong()}"
        selectionArgs = arrayOf(threadId.toString())
    }

    // The list itself first, in one quick pass. Then, instead of several questions to the phone for every picture
    // text: the chat's people once per chat, all their parts (words, pictures) in one go, and each sender only
    // the first time it is seen.
    val rows = ArrayList<MmsRow>()
    queryCursor(uri, projection, selection, selectionArgs, sortOrder, showErrors = true) { cursor ->
        rows.add(
            MmsRow(
                id = cursor.getLongValue(Mms._ID),
                type = cursor.getIntValue(Mms.MESSAGE_BOX),
                date = cursor.getLongValue(Mms.DATE).toInt(),
                read = cursor.getIntValue(Mms.READ) == 1,
                threadId = cursor.getLongValue(Mms.THREAD_ID),
                subscriptionId = cursor.getIntValue(Mms.SUBSCRIPTION_ID),
                status = cursor.getIntValue(Mms.STATUS)
            )
        )
    }

    val messages = ArrayList<Message>(rows.size)
    if (rows.isEmpty()) return messages

    // null when the phone wouldn't answer all at once: then each one is asked for on its own, as before
    val attachments = getMmsAttachments(rows.map { it.id })
    val contactsMap = HashMap<Int, SimpleContact>()
    val participantsByThread = HashMap<Long, ArrayList<SimpleContact>>()
    var problemNoted = false
    for (row in rows) {
        // one that can't be read is left out, not every one after it
        try {
            val threadParticipants = participantsByThread.getOrPut(row.threadId) {
                getThreadParticipants(row.threadId, contactsMap).also { found ->
                    found.forEach { contactsMap[it.rawId] = it }
                }
            }
            // each text gets its own copy, so changing one text's people never changes another's
            val participants = threadParticipants.deepCopyContacts()

            val attachment = attachments?.get(row.id) ?: getMmsAttachment(row.id)
            val body = attachment.text
            var senderNumber = ""
            var senderName = ""
            var senderPhotoUri = ""

            if (row.type != Mms.MESSAGE_BOX_SENT && row.type != Mms.MESSAGE_BOX_FAILED) {
                senderNumber = MessagingCache.mmsSender(row.id, row.date, row.threadId)
                    ?: getMMSSender(row.id).also { MessagingCache.putMmsSender(row.id, row.date, row.threadId, it) }
                val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
                senderName = namePhoto.name
                senderPhotoUri = namePhoto.photoUri ?: ""
            }

            val message =
                Message(
                    id = row.id,
                    body = body,
                    type = row.type,
                    status = row.status,
                    participants = participants,
                    date = row.date,
                    read = row.read,
                    threadId = row.threadId,
                    isMMS = true,
                    attachment = attachment,
                    senderPhoneNumber = senderNumber,
                    senderName = senderName,
                    senderPhotoUri = senderPhotoUri,
                    subscriptionId = row.subscriptionId
                )
            messages.add(message)
        } catch (e: Exception) {
            if (!problemNoted) ReceiveProblems.note(this, "mms-read-one", e)
            problemNoted = true
        }
    }

    return messages
}

/** One picture text as listed by the phone, before its parts, sender and people are added. */
private class MmsRow(
    val id: Long,
    val type: Int,
    val date: Int,
    val read: Boolean,
    val threadId: Long,
    val subscriptionId: Int,
    val status: Int,
)

/** How many picture texts' parts are asked for in one question to the phone. */
private const val MMS_PARTS_PER_QUERY = 200

fun Context.getMMSSender(msgId: Long): String {
    val uri = "${Mms.CONTENT_URI}/$msgId/addr".toUri()
    val projection = arrayOf(
        Mms.Addr.ADDRESS
    )

    val selection = "${Mms.Addr.TYPE} = ?"
    val selectionArgs = arrayOf(PduHeaders.FROM.toString())

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getStringValue(Mms.Addr.ADDRESS)
            }
        }
    } catch (_: Exception) {
    }
    return ""
}

fun Context.getUnreadCountsByThread(): Map<Long, Int> {
    val result = HashMap<Long, Int>(128)

    fun bump(id: Long) {
        result[id] = (result[id] ?: 0) + 1
    }

    // Unread SMS
    queryCursor(
        uri = Sms.CONTENT_URI,
        projection = arrayOf(Sms.THREAD_ID),
        selection = "${Sms.READ}=0 AND ${Sms.TYPE}=${Sms.MESSAGE_TYPE_INBOX}",
        selectionArgs = null,
        showErrors = false
    ) { bump(it.getLongValue(Sms.THREAD_ID)) }

    // Unread MMS
    queryCursor(
        uri = Mms.CONTENT_URI,
        projection = arrayOf(Mms.THREAD_ID),
        selection = "${Mms.READ}=0 AND ${Mms.MESSAGE_BOX}=${Mms.MESSAGE_BOX_INBOX}",
        selectionArgs = null,
        showErrors = false
    ) { bump(it.getLongValue(Mms.THREAD_ID)) }

    return result
}

/**
 * The chats, newest first. [onLoadProblem] is told when the list may be missing chats (one chat couldn't be read,
 * or the phone stopped answering part-way), so nothing is taken as deleted because of it.
 */
fun Context.getConversations(
    threadId: Long? = null,
    privateContacts: ArrayList<SimpleContact> = ArrayList(),
    onLoadProblem: (() -> Unit)? = null,
): ArrayList<Conversation> {
    val archiveAvailable = config.isArchiveAvailable

    val uri = "${Threads.CONTENT_URI}?simple=true".toUri()
    val projection = mutableListOf(
        Threads._ID,
        Threads.SNIPPET,
        Threads.DATE,
        Threads.READ,
        Threads.RECIPIENT_IDS,
    )

    if (archiveAvailable) {
        projection += Threads.ARCHIVED
    }

    var selection = "${Threads.MESSAGE_COUNT} > 0"
    var selectionArgs = arrayOf<String>()
    if (threadId != null) {
        selection += " AND ${Threads._ID} = ?"
        selectionArgs += threadId.toString()
    }

    val sortOrder = "${Threads.DATE} DESC"

    val conversations = ArrayList<Conversation>()
    val blockedNumbers = getBlockedNumbers()
    // a chat with a blocked number shows only once its texts are kept in Spam (the receivers put it there)
    val spamThreads = try {
        chatFlags.spamThreads
    } catch (_: Exception) {
        emptySet<Long>()
    }
    val unreadMap = getUnreadCountsByThread()
    // Loading every chat used to ask the phone several questions per chat. Ask the shared ones once:
    // all phone numbers, all drafts, and each person's name and photo only the first time they come up.
    val wholeList = threadId == null
    val addresses = if (wholeList) getAllCanonicalAddresses() else emptyMap()
    val drafts = if (wholeList) {
        try {
            draftsDB.getAll().associateBy { it.threadId }
        } catch (_: Exception) {
            emptyMap()
        }
    } else {
        null
    }
    // each person's name and photo come from the app-wide store (one question to the phone per person, forgotten
    // when contacts change), not asked for again on every reload of the list
    val names = HashMap<String, String>()
    val nicknames = Nicknames(this)
    var loadProblem = false
    try {
        queryCursorUnsafe(
            uri,
            projection.toTypedArray(),
            selection,
            selectionArgs,
            sortOrder
        ) { cursor ->
            // one chat that can't be read is left out, not every chat after it
            try {
                val id = cursor.getLongValue(Threads._ID)
                var snippet = cursor.getStringValue(Threads.SNIPPET) ?: ""
                if (snippet.isEmpty()) {
                    snippet = getThreadSnippet(id)
                }

                var date = cursor.getLongValue(Threads.DATE)
                if (date.toString().length > 10) {
                    date /= 1000
                }

                // drafts are stored locally they take priority over the original date
                val draft = if (drafts != null) drafts[id] else draftsDB.getDraftById(id)
                if (draft != null) {
                    date = draft.date / 1000
                }

                val rawIds = cursor.getStringValue(Threads.RECIPIENT_IDS)
                val recipientIds =
                    rawIds.split(" ").filter { it.areDigitsOnly() }.map { it.toInt() }.toMutableList()
                val phoneNumbers = recipientIds.mapTo(ArrayList()) { addresses[it] ?: getPhoneNumberFromAddressId(it) }
                if (phoneNumbers.isEmpty() || (id !in spamThreads && phoneNumbers.any {
                        isNumberBlocked(
                            it,
                            blockedNumbers
                        )
                    })) {
                    return@queryCursorUnsafe
                }

                val threadNames = phoneNumbers.map { number ->
                    nicknames.get(number) ?: names.getOrPut(number) {
                        // the same name as before: the phone's contact, else a privately stored one, else the number
                        val name = getNameAndPhotoFromPhoneNumber(number).name
                        if (name != number) {
                            name
                        } else {
                            privateContacts.firstOrNull { it.doesHavePhoneNumber(number) }?.name ?: number
                        }
                    }
                }
                // a group is named by first names, without titles ("Jane, Bob, Aunt Sue")
                val title = if (threadNames.size > 1) {
                    com.scooter1084.texts.helpers.GroupNames.label(threadNames)
                } else {
                    TextUtils.join(", ", threadNames.toTypedArray())
                }
                val photoUri =
                    if (phoneNumbers.size == 1) {
                        getNameAndPhotoFromPhoneNumber(phoneNumbers.first()).photoUri ?: ""
                    } else ""
                val isGroupConversation = phoneNumbers.size > 1
                val read = cursor.getIntValue(Threads.READ) == 1
                val archived =
                    if (archiveAvailable) cursor.getIntValue(Threads.ARCHIVED) == 1 else false
                val unreadCount = if (!read) unreadMap[id] ?: 0 else 0
                val conversation = Conversation(
                    threadId = id,
                    snippet = snippet,
                    date = date.toInt(),
                    read = read,
                    title = title,
                    photoUri = photoUri,
                    isGroupConversation = isGroupConversation,
                    phoneNumber = phoneNumbers.first(),
                    isArchived = archived,
                    unreadCount = unreadCount,
                )
                conversations.add(conversation)
            } catch (e: Exception) {
                if (!loadProblem) ReceiveProblems.note(this, "chat-list-row", e)
                loadProblem = true
            }
        }
    } catch (sqliteException: SQLiteException) {
        if (
            sqliteException.message?.contains("no such column: archived") == true
            && archiveAvailable
        ) {
            config.isArchiveAvailable = false
            return getConversations(threadId, privateContacts, onLoadProblem)
        } else {
            loadProblem = true
            showErrorToast(sqliteException)
        }
    } catch (e: Exception) {
        loadProblem = true
        showErrorToast(e)
    }

    if (loadProblem) onLoadProblem?.invoke()
    conversations.sortByDescending { it.date }
    return conversations
}

private fun Context.queryCursorUnsafe(
    uri: Uri,
    projection: Array<String>,
    selection: String? = null,
    selectionArgs: Array<String>? = null,
    sortOrder: String? = null,
    callback: (cursor: Cursor) -> Unit,
) {
    val cursor = contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
    cursor?.use {
        if (cursor.moveToFirst()) {
            do {
                callback(cursor)
            } while (cursor.moveToNext())
        }
    }
}

fun Context.getConversationIds(): List<Long> {
    val uri = "${Threads.CONTENT_URI}?simple=true".toUri()
    val projection = arrayOf(Threads._ID)
    val selection = "${Threads.MESSAGE_COUNT} > 0"
    val sortOrder = "${Threads.DATE} ASC"
    val conversationIds = mutableListOf<Long>()
    queryCursor(uri, projection, selection, null, sortOrder, true) { cursor ->
        val id = cursor.getLongValue(Threads._ID)
        conversationIds.add(id)
    }
    return conversationIds
}

// based on https://stackoverflow.com/a/6446831/1967672
@SuppressLint("NewApi")
fun Context.getMmsAttachment(id: Long): MessageAttachment {
    val uri = if (isQPlus()) {
        Mms.Part.CONTENT_URI
    } else {
        "content://mms/part".toUri()
    }

    val projection = arrayOf(
        Mms._ID,
        Mms.Part.CONTENT_TYPE,
        Mms.Part.TEXT
    )
    val selection = "${Mms.Part.MSG_ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    val messageAttachment = MessageAttachment(id, "", arrayListOf())

    var attachmentNames: List<String>? = null
    var attachmentCount = 0
    queryCursor(uri, projection, selection, selectionArgs, showErrors = true) { cursor ->
        val partId = cursor.getLongValue(Mms._ID)
        val mimetype = cursor.getStringValue(Mms.Part.CONTENT_TYPE)
        if (mimetype == "text/plain") {
            messageAttachment.text = cursor
                .getStringValue(Mms.Part.TEXT)
                ?.take(MAX_MESSAGE_LENGTH)
                .orEmpty()
        } else if (mimetype.startsWith("image/") || mimetype.startsWith("video/")) {
            val fileUri = Uri.withAppendedPath(uri, partId.toString())
            messageAttachment.attachments.add(
                Attachment(
                    id = partId,
                    messageId = id,
                    uriString = fileUri.toString(),
                    mimetype = mimetype,
                    width = 0,
                    height = 0,
                    filename = ""
                )
            )
        } else if (mimetype != "application/smil") {
            val attachmentName = attachmentNames?.getOrNull(attachmentCount) ?: ""
            val attachment = Attachment(
                id = partId,
                messageId = id,
                uriString = Uri.withAppendedPath(uri, partId.toString()).toString(),
                mimetype = mimetype,
                width = 0,
                height = 0,
                filename = attachmentName
            )
            messageAttachment.attachments.add(attachment)
            attachmentCount++
        } else {
            val text = cursor.getStringValue(Mms.Part.TEXT)
            attachmentNames = try {
                parseAttachmentNames(text)
            } catch (e: XmlPullParserException) {
                e.printStackTrace()
                null
            }
        }
    }

    return messageAttachment
}

/**
 * The parts (words, pictures, files) of many picture texts, read from the phone in one go instead of one question
 * per picture text, and put together exactly as [getMmsAttachment] does. Null when the phone wouldn't answer; a
 * picture text whose parts couldn't be put together is left out (it is then read on its own, as before).
 */
@SuppressLint("NewApi")
private fun Context.getMmsAttachments(ids: List<Long>): Map<Long, MessageAttachment>? {
    val uri = if (isQPlus()) {
        Mms.Part.CONTENT_URI
    } else {
        "content://mms/part".toUri()
    }
    val projection = arrayOf(
        Mms._ID,
        Mms.Part.MSG_ID,
        Mms.Part.CONTENT_TYPE,
        Mms.Part.TEXT
    )
    val builders = HashMap<Long, MmsPartsBuilder>()
    ids.forEach { id -> builders.getOrPut(id) { MmsPartsBuilder(id, uri) } }
    try {
        builders.keys.toList().chunked(MMS_PARTS_PER_QUERY).forEach { chunk ->
            // only numbers go into the question, never text
            val selection = "${Mms.Part.MSG_ID} IN (${chunk.joinToString(",")})"
            val cursor = contentResolver.query(uri, projection, selection, null, null) ?: return null
            cursor.use {
                val idColumn = it.getColumnIndexOrThrow(Mms._ID)
                val messageColumn = it.getColumnIndexOrThrow(Mms.Part.MSG_ID)
                val typeColumn = it.getColumnIndexOrThrow(Mms.Part.CONTENT_TYPE)
                val textColumn = it.getColumnIndexOrThrow(Mms.Part.TEXT)
                while (it.moveToNext()) {
                    val builder = builders[it.getLong(messageColumn)] ?: continue
                    builder.add(it.getLong(idColumn), it.getString(typeColumn), it.getString(textColumn))
                }
            }
        }
    } catch (_: Exception) {
        return null
    }

    val found = HashMap<Long, MessageAttachment>(builders.size)
    builders.forEach { (id, builder) ->
        builder.result()?.let { found[id] = it }
    }
    return found
}

/** Puts one picture text's parts together, part by part in the phone's order, the same way [getMmsAttachment] does. */
private class MmsPartsBuilder(private val messageId: Long, private val partsUri: Uri) {
    private val messageAttachment = MessageAttachment(messageId, "", arrayListOf())
    private var attachmentNames: List<String>? = null
    private var attachmentCount = 0
    private var failed = false

    fun add(partId: Long, mimetype: String?, text: String?) {
        if (failed) return
        try {
            // a part that [getMmsAttachment] would stop at: this picture text is then read on its own instead
            if (mimetype == null) throw IllegalStateException("part without a type")
            if (mimetype == "text/plain") {
                messageAttachment.text = text?.take(MAX_MESSAGE_LENGTH).orEmpty()
            } else if (mimetype.startsWith("image/") || mimetype.startsWith("video/")) {
                messageAttachment.attachments.add(
                    Attachment(
                        id = partId,
                        messageId = messageId,
                        uriString = Uri.withAppendedPath(partsUri, partId.toString()).toString(),
                        mimetype = mimetype,
                        width = 0,
                        height = 0,
                        filename = ""
                    )
                )
            } else if (mimetype != "application/smil") {
                val attachmentName = attachmentNames?.getOrNull(attachmentCount) ?: ""
                messageAttachment.attachments.add(
                    Attachment(
                        id = partId,
                        messageId = messageId,
                        uriString = Uri.withAppendedPath(partsUri, partId.toString()).toString(),
                        mimetype = mimetype,
                        width = 0,
                        height = 0,
                        filename = attachmentName
                    )
                )
                attachmentCount++
            } else {
                if (text == null) throw IllegalStateException("layout without text")
                attachmentNames = try {
                    parseAttachmentNames(text)
                } catch (e: XmlPullParserException) {
                    e.printStackTrace()
                    null
                }
            }
        } catch (_: Exception) {
            failed = true
        }
    }

    fun result(): MessageAttachment? = if (failed) null else messageAttachment
}

fun Context.getLatestMMS(): Message? {
    val sortOrder = "${Mms.DATE} DESC LIMIT 1"
    return getMMS(sortOrder = sortOrder).firstOrNull()
}

fun Context.getMMS(messageUri: Uri): Message? {
    return getMMS(uri = messageUri).firstOrNull()
}

fun Context.getThreadSnippet(threadId: Long): String {
    val sortOrder = "${Mms.DATE} DESC LIMIT 1"
    val latestMms = getMMS(threadId, sortOrder).firstOrNull()
    var snippet = latestMms?.body ?: ""

    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.BODY
    )

    val selection = "${Sms.THREAD_ID} = ? AND ${Sms.DATE} > ?"
    val selectionArgs = arrayOf(
        threadId.toString(),
        latestMms?.date?.toString() ?: "0"
    )
    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
        cursor?.use {
            if (cursor.moveToFirst()) {
                snippet = cursor.getStringValue(Sms.BODY)
            }
        }
    } catch (_: Exception) {
    }
    return snippet
}

fun Context.getMessageRecipientAddress(messageId: Long): String {
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.ADDRESS
    )

    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(messageId.toString())

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getStringValue(Sms.ADDRESS)
            }
        }
    } catch (_: Exception) {
    }

    return ""
}

fun Context.getThreadParticipants(
    threadId: Long,
    contactsMap: HashMap<Int, SimpleContact>?,
): ArrayList<SimpleContact> {
    // checked with the phone a short while ago: no need to ask it again (each question is one or more trips to it)
    MessagingCache.participantsCache.getRecent(threadId)?.let {
        return withNicknames(it)
    }
    val recipientIds = getThreadRecipientIds(threadId)
    val phoneNumbers = getThreadPhoneNumbers(recipientIds)
    MessagingCache.participantsCache.get(threadId, phoneNumbers)?.let {
        return withNicknames(it)
    }

    val participants = ArrayList<SimpleContact>()
    recipientIds.zip(phoneNumbers).forEach { (addressId, number) ->
        val cachedContact = contactsMap?.get(addressId)
        val threadPhoneNumber = cachedContact
            ?.phoneNumbers
            ?.firstOrNull { it.normalizedNumber == number }
        if (cachedContact != null && threadPhoneNumber != null) {
            participants.add(
                cachedContact.copy(
                    phoneNumbers = arrayListOf(threadPhoneNumber.copy()),
                    birthdays = ArrayList(cachedContact.birthdays),
                    anniversaries = ArrayList(cachedContact.anniversaries)
                )
            )
            return@forEach
        }

        val namePhoto = getNameAndPhotoFromPhoneNumber(number)
        val name = namePhoto.name
        val photoUri = namePhoto.photoUri ?: ""
        val phoneNumber = PhoneNumber(number, 0, "", number)
        val contact = SimpleContact(
            rawId = addressId,
            contactId = addressId,
            name = name,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(phoneNumber),
            birthdays = ArrayList(),
            anniversaries = ArrayList()
        )
        participants.add(contact)
    }

    MessagingCache.participantsCache.put(threadId, phoneNumbers, participants)
    return withNicknames(participants)
}

/** Shows the user's own nickname for a number instead of its contact name or the bare number. */
private fun Context.withNicknames(participants: ArrayList<SimpleContact>): ArrayList<SimpleContact> {
    val nicknames = Nicknames(this)
    participants.forEach { contact ->
        val number = contact.phoneNumbers.firstOrNull()?.normalizedNumber ?: return@forEach
        nicknames.get(number)?.let { contact.name = it }
    }
    return participants
}

private fun Context.getThreadRecipientIds(threadId: Long): List<Int> {
    val recipientIds = ArrayList<Int>()
    queryCursor(
        uri = "${MmsSms.CONTENT_CONVERSATIONS_URI}?simple=true".toUri(),
        projection = arrayOf(ThreadsColumns.RECIPIENT_IDS),
        selection = "${Mms._ID} = ?",
        selectionArgs = arrayOf(threadId.toString()),
        showErrors = true
    ) { cursor ->
        cursor.getStringValue(ThreadsColumns.RECIPIENT_IDS)
            .split(" ")
            .filter { it.areDigitsOnly() }
            .forEach { recipientIds.add(it.toInt()) }
    }

    return recipientIds
}

fun Context.getThreadPhoneNumbers(recipientIds: List<Int>): ArrayList<String> {
    val numbers = ArrayList<String>()
    recipientIds.forEach {
        numbers.add(getPhoneNumberFromAddressId(it))
    }
    return numbers
}

fun Context.getThreadContactNames(
    phoneNumbers: List<String>,
    privateContacts: ArrayList<SimpleContact>,
): ArrayList<String> {
    val names = ArrayList<String>()
    val nicknames = Nicknames(this)
    phoneNumbers.forEach { number ->
        nicknames.get(number)?.let {
            names.add(it)
            return@forEach
        }
        val name = SimpleContactsHelper(this).getNameFromPhoneNumber(number)
        if (name != number) {
            names.add(name)
        } else {
            val privateContact = privateContacts.firstOrNull { it.doesHavePhoneNumber(number) }
            if (privateContact == null) {
                names.add(name)
            } else {
                names.add(privateContact.name)
            }
        }
    }
    return names
}

/** Every phone number the phone's message store knows, by its id, read in one go. */
fun Context.getAllCanonicalAddresses(): Map<Int, String> {
    val found = HashMap<Int, String>()
    val uri = Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses")
    try {
        contentResolver.query(uri, arrayOf(Mms._ID, Mms.Addr.ADDRESS), null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndex(Mms._ID)
            val addressColumn = cursor.getColumnIndex(Mms.Addr.ADDRESS)
            if (idColumn < 0 || addressColumn < 0) return found
            while (cursor.moveToNext()) {
                val address = cursor.getString(addressColumn) ?: continue
                found[cursor.getInt(idColumn)] = address
            }
        }
    } catch (_: Exception) {
        // some phones refuse a list of all numbers; each chat then looks up its own, as before
    }
    return found
}

fun Context.getPhoneNumberFromAddressId(canonicalAddressId: Int): String {
    val uri = Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses")
    val projection = arrayOf(
        Mms.Addr.ADDRESS
    )

    val selection = "${Mms._ID} = ?"
    val selectionArgs = arrayOf(canonicalAddressId.toString())
    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getStringValue(Mms.Addr.ADDRESS)
            }
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }
    return ""
}

fun Context.getSuggestedContacts(
    privateContacts: ArrayList<SimpleContact>,
): ArrayList<SimpleContact> {
    val contacts = ArrayList<SimpleContact>()
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.ADDRESS,
        Sms.THREAD_ID,
    )

    val sortOrder = "${Sms.DATE} DESC LIMIT 50"
    val blockedNumbers = getBlockedNumbers()
    // people whose chat is hidden are never suggested: a suggestion would give the hidden chat away
    val flags = com.scooter1084.texts.helpers.ChatFlags(applicationContext)

    queryCursor(uri, projection, null, null, sortOrder, showErrors = true) { cursor ->
        val senderNumber = cursor.getStringValue(Sms.ADDRESS) ?: return@queryCursor
        if (flags.isHidden(cursor.getLongValue(Sms.THREAD_ID))) return@queryCursor
        val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
        var senderName = namePhoto.name
        var photoUri = namePhoto.photoUri ?: ""
        if (isNumberBlocked(senderNumber, blockedNumbers)) {
            return@queryCursor
        } else if (namePhoto.name == senderNumber) {
            if (privateContacts.isNotEmpty()) {
                val privateContact = privateContacts.firstOrNull {
                    it.phoneNumbers.first().normalizedNumber == senderNumber
                }
                if (privateContact != null) {
                    senderName = privateContact.name
                    photoUri = privateContact.photoUri
                } else {
                    return@queryCursor
                }
            } else {
                return@queryCursor
            }
        }

        val phoneNumber = PhoneNumber(senderNumber, 0, "", senderNumber)
        val contact = SimpleContact(
            rawId = 0,
            contactId = 0,
            name = senderName,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(phoneNumber),
            birthdays = ArrayList(),
            anniversaries = ArrayList()
        )
        if (!contacts.map { it.phoneNumbers.first().normalizedNumber.trimToComparableNumber() }
                .contains(senderNumber.trimToComparableNumber())) {
            contacts.add(contact)
        }
    }

    return contacts
}

fun Context.getNameAndPhotoFromPhoneNumber(number: String): NamePhoto {
    MessagingCache.namePhoto.get(number)?.let { return it }
    if (!hasPermission(PERMISSION_READ_CONTACTS)) {
        return NamePhoto(number, null)
    }

    val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
    val projection = arrayOf(
        PhoneLookup.DISPLAY_NAME,
        PhoneLookup.PHOTO_URI
    )

    val result = try {
        val cursor = contentResolver.query(uri, projection, null, null, null)
        cursor.use {
            if (cursor?.moveToFirst() == true) {
                val name = cursor.getStringValue(PhoneLookup.DISPLAY_NAME)
                val photoUri = cursor.getStringValue(PhoneLookup.PHOTO_URI)
                NamePhoto(name, photoUri)
            } else {
                NamePhoto(number, null)
            }
        }
    } catch (_: Exception) {
        NamePhoto(number, null)
    }

    MessagingCache.namePhoto.put(number, result)
    return result
}

fun Context.insertNewSMS(
    address: String,
    subject: String,
    body: String,
    date: Long,
    read: Int,
    threadId: Long,
    type: Int,
    subscriptionId: Int,
): Long {
    val uri = Sms.CONTENT_URI
    val contentValues = ContentValues().apply {
        put(Sms.ADDRESS, address)
        put(Sms.SUBJECT, subject)
        put(Sms.BODY, body)
        put(Sms.DATE, date)
        put(Sms.READ, read)
        put(Sms.THREAD_ID, threadId)
        put(Sms.TYPE, type)
        put(Sms.SUBSCRIPTION_ID, subscriptionId)
    }

    return try {
        val newUri = contentResolver.insert(uri, contentValues)
        newUri?.lastPathSegment?.toLong() ?: 0L
    } catch (_: Exception) {
        0L
    }
}

/** The chat a stored text is in, as the phone filed it; 0 when it can't say. */
fun Context.getThreadIdOfSms(messageId: Long): Long {
    if (messageId <= 0L) return 0L
    return try {
        contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.THREAD_ID), "${Sms._ID} = ?", arrayOf(messageId.toString()), null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }
}

/**
 * The number of a received text already stored with exactly this sender, time and words, or 0. Before storing a
 * text again (a try that seemed to fail may have worked), so it is never there twice.
 */
fun Context.findStoredSms(address: String, date: Long, body: String): Long {
    return try {
        val selection = "${Sms.ADDRESS} = ? AND ${Sms.DATE} = ? AND ${Sms.BODY} = ?"
        contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID), selection, arrayOf(address, date.toString(), body), null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }
}

fun Context.removeAllArchivedConversations(callback: (() -> Unit)? = null) {
    ensureBackgroundThread {
        try {
            for (conversation in conversationsDB.getAllArchived()) {
                deleteConversation(conversation.threadId)
            }
            toast(R.string.archive_emptied_successfully)
            callback?.invoke()
        } catch (_: Exception) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
        }
    }
}

fun Context.deleteConversation(threadId: Long) {
    chatLooks.forgetThread(threadId)
    com.scooter1084.texts.helpers.RowLooks(applicationContext).forgetThread(threadId)
    com.scooter1084.texts.watch.WatchDrafts.forget(this, threadId)
    stars.forgetThread(threadId)
    chatFlags.forgetThread(threadId)
    NotificationLooks(applicationContext).forgetThread(threadId)
    var uri = Sms.CONTENT_URI
    val selection = "${Sms.THREAD_ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    try {
        contentResolver.delete(uri, selection, selectionArgs)
    } catch (e: Exception) {
        showErrorToast(e)
    }

    uri = Mms.CONTENT_URI
    try {
        contentResolver.delete(uri, selection, selectionArgs)
    } catch (e: Exception) {
        e.printStackTrace()
    }

    conversationsDB.deleteThreadId(threadId)
    messagesDB.deleteThreadMessages(threadId)
    MessagingCache.participantsCache.remove(threadId)
    com.scooter1084.texts.helpers.PersonSounds(this).clear(threadId)

    if (config.customNotifications.contains(threadId.toString())) {
        config.removeCustomNotificationsByThreadId(threadId)
        notificationManager.deleteNotificationChannel(threadId.toString())
    }
    if(shortcutHelper.getShortcut(threadId) != null) {
        shortcutHelper.removeShortcutForThread(threadId)
    }
}

// ------------------------------------------------------------------ recycle bin
//
// The phone numbers texts and picture texts separately: text 5 and picture text 5 are two different texts. The
// recycle bin (and the app's own copy of each text) keeps only the number, so on its own it can't tell them
// apart, and could hide, or worse delete for good, the wrong one. So the bin also notes apart which kind of text
// each entry was and in which chat, and a text dated after its entry was made is never the one put there.

/** Which kind of text a recycle-bin entry was (a picture or group text, or a plain text), and its chat. */
private data class BinNote(val isMms: Boolean, val threadId: Long)

/** The notes on the recycle bin's entries, by their number. Kept on the phone only. */
private class RecycleBinNotes(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): Map<Long, List<BinNote>> {
        val found = HashMap<Long, List<BinNote>>()
        prefs.all.forEach { (key, value) ->
            val id = key.toLongOrNull() ?: return@forEach
            val notes = parse(value as? String)
            if (notes.isNotEmpty()) found[id] = notes
        }
        return found
    }

    fun get(id: Long): List<BinNote> = parse(prefs.getString(id.toString(), null))

    fun put(id: Long, notes: List<BinNote>) {
        synchronized(LOCK) {
            val edit = prefs.edit()
            if (notes.isEmpty()) {
                edit.remove(id.toString())
            } else {
                edit.putString(id.toString(), notes.distinct().joinToString(",") { (if (it.isMms) "m" else "s") + it.threadId })
            }
            edit.apply()
        }
    }

    fun forget(id: Long) = put(id, emptyList())

    private fun parse(value: String?): List<BinNote> = value.orEmpty().split(",").mapNotNull { token ->
        val threadId = token.drop(1).toLongOrNull() ?: return@mapNotNull null
        when (token.firstOrNull()) {
            'm' -> BinNote(isMms = true, threadId = threadId)
            's' -> BinNote(isMms = false, threadId = threadId)
            else -> null
        }
    }

    companion object {
        private const val PREFS = "recycle_bin_notes"
        private val LOCK = Any()
    }
}

/**
 * Reads the recycle bin once and gives back a check that tells whether a text is in it. A text only counts when
 * it is the very text put there: the same kind (text or picture text), the same chat, and not dated after it was
 * put there (a newer text that got the same number never is). If the bin can't be read, nothing counts as in it.
 */
fun Context.recycleBinCheck(): (Message) -> Boolean {
    val deletedAt = try {
        messagesDB.getRecycleBinEntries().associate { it.id to it.deletedTS }
    } catch (_: Exception) {
        emptyMap()
    }
    if (deletedAt.isEmpty()) return { false }
    val notes = try {
        RecycleBinNotes(this).all()
    } catch (_: Exception) {
        emptyMap()
    }
    val copies = try {
        messagesDB.getCachedCopiesOfRecycled().associateBy { it.id }
    } catch (_: Exception) {
        emptyMap()
    }
    return check@{ message ->
        if (message.isScheduled) return@check false
        val deleted = deletedAt[message.id] ?: return@check false
        // Message.date is in seconds, the bin's time in milliseconds
        if (message.date.toLong() * 1000L > deleted) return@check false
        val noted = notes[message.id]
        if (!noted.isNullOrEmpty()) {
            noted.any { it.isMms == message.isMMS && (it.threadId <= 0L || it.threadId == message.threadId) }
        } else {
            // put there before the app noted the kind: its own copy of the text says which one it was
            val copy = copies[message.id]
            copy != null && copy.isMMS == message.isMMS && copy.threadId == message.threadId
        }
    }
}

/** True when this very text is in the recycle bin (see [recycleBinCheck]; for many texts, use that once). */
fun Context.isInRecycleBin(message: Message): Boolean = recycleBinCheck()(message)

/** The texts that are not in the recycle bin. */
fun Context.withoutRecycled(messages: List<Message>): List<Message> {
    val inBin = recycleBinCheck()
    return messages.filterNot { inBin(it) }
}

/** The recycle bin's texts of one chat, for showing it. */
fun Context.getRecycledThreadMessages(threadId: Long): List<Message> {
    val inBin = recycleBinCheck()
    return try {
        messagesDB.getThreadMessagesFromRecycleBin(threadId).filter { inBin(it) }
    } catch (_: Exception) {
        emptyList()
    }
}

/**
 * Once a day: texts in the recycle bin for over 30 days are deleted for good. Also with the bin switched off since:
 * that setting only decides where texts deleted from now on go, and what is in the bin still goes after 30 days.
 * Texts already in the bin before this app version get their 30 days counted from its first run (see
 * [binCountedFrom]): with the bin switched off, the versions before it showed them in their chats again and never
 * deleted them, so they still had them.
 */
fun Context.checkAndDeleteOldRecycleBinMessages(callback: (() -> Unit)? = null) {
    val countedFrom = binCountedFrom()
    if (config.lastRecycleBinCheck < System.currentTimeMillis() - DAY_SECONDS * 1000) {
        config.lastRecycleBinCheck = System.currentTimeMillis()
        ensureBackgroundThread {
            try {
                val old = System.currentTimeMillis() - MONTH_SECONDS * 1000L
                deleteRecycledForGood(messagesDB.getRecycleBinEntries().filter { maxOf(it.deletedTS, countedFrom) < old })
                callback?.invoke()
            } catch (_: Exception) {
            }
        }
    }
}

/**
 * When the recycle bin's 30 days start for texts put there before this app version: its first run, noted then.
 * Their time in the bin itself stays as it was, so a newer text that got the same number never counts as put there.
 */
private fun Context.binCountedFrom(): Long {
    val prefs = applicationContext.getSharedPreferences(BIN_PURGE_PREFS, Context.MODE_PRIVATE)
    val noted = prefs.getLong(KEY_BIN_COUNTED_FROM, 0L)
    if (noted > 0L) return noted
    val now = System.currentTimeMillis()
    prefs.edit().putLong(KEY_BIN_COUNTED_FROM, now).apply()
    return now
}

private const val BIN_PURGE_PREFS = "recycle_bin_purge"
private const val KEY_BIN_COUNTED_FROM = "counted_from"

fun Context.emptyMessagesRecycleBin() {
    val entries = try {
        messagesDB.getRecycleBinEntries()
    } catch (_: Exception) {
        return
    }
    deleteRecycledForGood(entries)
}

fun Context.emptyMessagesRecycleBinForConversation(threadId: Long) {
    val entries = try {
        messagesDB.getRecycleBinEntries()
    } catch (_: Exception) {
        return
    }
    deleteRecycledForGood(entries, threadId)
}

/**
 * Deletes for good, from the phone, the texts of these recycle-bin entries ([threadId]: only that chat's). Never a
 * text that isn't the one put there: not one of the other kind with the same number, not one in another chat,
 * and not one dated after it was put there.
 */
private fun Context.deleteRecycledForGood(entries: List<RecycleBinMessage>, threadId: Long? = null) {
    if (entries.isEmpty()) return
    val notes = RecycleBinNotes(this)
    for (entry in entries) {
        try {
            val noted = notes.get(entry.id)
            if (noted.isNotEmpty()) {
                val now = noted.filter { threadId == null || it.threadId == threadId }
                if (now.isEmpty()) continue
                now.forEach { deleteFromPhoneIfSame(entry.id, it.isMms, it.threadId, entry.deletedTS) }
                val left = noted - now.toSet()
                if (left.isEmpty()) {
                    messagesDB.delete(entry.id)
                    notes.forget(entry.id)
                } else {
                    notes.put(entry.id, left)
                }
            } else {
                // put there before the app noted which kind it was: the app's own copy of the text says, unless a
                // text and a picture text with this number are both on the phone from before it was put there.
                // Then which one it was can't be known, so neither is deleted: the entry just leaves the bin.
                val copy = messagesDB.getMessageWithId(entry.id)
                if (threadId != null && copy?.threadId != threadId) continue
                if (copy != null) {
                    val other = phoneTextDateAndThread(entry.id, !copy.isMMS)
                    val unsure = other != null && other.first <= entry.deletedTS
                    if (!unsure) deleteFromPhoneIfSame(entry.id, copy.isMMS, copy.threadId, entry.deletedTS)
                }
                messagesDB.delete(entry.id)
            }
        } catch (e: Exception) {
            // nothing is deleted for this entry; it stays in the bin
            ReceiveProblems.note(this, "recycle-bin-delete", e)
        }
    }
}

/** Deletes one text from the phone, only if it is the one put in the bin (same chat, not newer than [deletedTS]). */
private fun Context.deleteFromPhoneIfSame(id: Long, isMms: Boolean, threadId: Long, deletedTS: Long) {
    val (dateMillis, phoneThreadId) = phoneTextDateAndThread(id, isMms) ?: return
    if (dateMillis > deletedTS) return
    if (threadId > 0L && phoneThreadId != threadId) return
    val uri = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
    contentResolver.delete(uri, "${Sms._ID} = ?", arrayOf(id.toString()))
}

/**
 * A text's date (in milliseconds) and chat as the phone has them, or null when the phone has no such text.
 * Throws when the phone doesn't answer, so nothing is deleted on a guess.
 */
private fun Context.phoneTextDateAndThread(id: Long, isMms: Boolean): Pair<Long, Long>? {
    val uri = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
    // the same column names for both; a picture text's date is in seconds, a text's in milliseconds
    val cursor = contentResolver.query(uri, arrayOf(Sms.DATE, Sms.THREAD_ID), "${Sms._ID} = ?", arrayOf(id.toString()), null)
        ?: throw IllegalStateException("no answer")
    return cursor.use {
        if (!it.moveToFirst()) {
            null
        } else {
            val date = it.getLong(0)
            Pair(if (isMms) date * 1000L else date, it.getLong(1))
        }
    }
}

fun Context.restoreAllMessagesFromRecycleBinForConversation(threadId: Long) {
    val notes = RecycleBinNotes(this)
    try {
        notes.all().forEach { (id, noted) ->
            if (noted.none { it.threadId == threadId }) return@forEach
            val left = noted.filter { it.threadId != threadId }
            notes.put(id, left)
            if (left.isEmpty()) messagesDB.deleteFromRecycleBin(id)
        }
    } catch (_: Exception) {
    }
    // and the ones put there before the kind was noted, by the app's own copy of each
    try {
        messagesDB.getThreadMessagesFromRecycleBin(threadId).forEach { copy ->
            if (notes.get(copy.id).isEmpty()) messagesDB.deleteFromRecycleBin(copy.id)
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

/** Puts a text in the recycle bin, noting which kind of text it is and its chat (see [recycleBinCheck]). */
fun Context.moveMessageToRecycleBin(message: Message) {
    try {
        val notes = RecycleBinNotes(this)
        // a note left from an entry that is gone is replaced; a text and a picture text with this number can both be in
        val earlier = if (messagesDB.getRecycleBinEntry(message.id) != null) notes.get(message.id) else emptyList()
        notes.put(message.id, earlier + BinNote(isMms = message.isMMS, threadId = message.threadId))
        // the app's own copy under this number becomes this text (one in another chat may have taken its place)
        messagesDB.insertOrUpdate(message)
        // never before the text's own date, so the date check can't leave it out
        val deletedAt = maxOf(System.currentTimeMillis(), message.millis())
        messagesDB.insertRecycleBinEntry(RecycleBinMessage(message.id, deletedAt))
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

/** Puts a text in the recycle bin by its number only (which kind it is isn't noted, so it is checked more carefully). */
fun Context.moveMessageToRecycleBin(id: Long) {
    try {
        if (messagesDB.getRecycleBinEntry(id) == null) RecycleBinNotes(this).forget(id)
        messagesDB.insertRecycleBinEntry(RecycleBinMessage(id, System.currentTimeMillis()))
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.restoreMessageFromRecycleBin(id: Long) {
    try {
        messagesDB.deleteFromRecycleBin(id)
        RecycleBinNotes(this).forget(id)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.updateConversationArchivedStatus(threadId: Long, archived: Boolean) {
    val uri = Threads.CONTENT_URI
    val values = ContentValues().apply {
        put(Threads.ARCHIVED, archived)
    }
    val selection = "${Threads._ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    try {
        contentResolver.update(uri, values, selection, selectionArgs)
    } catch (sqliteException: SQLiteException) {
        if (
            sqliteException.message?.contains("no such column: archived") == true
            && config.isArchiveAvailable
        ) {
            config.isArchiveAvailable = false
            return
        } else {
            throw sqliteException
        }
    }
    if (archived) {
        conversationsDB.moveToArchive(threadId)
    } else {
        conversationsDB.unarchive(threadId)
    }
}

fun Context.deleteMessage(id: Long, isMMS: Boolean) {
    val uri = if (isMMS) Mms.CONTENT_URI else Sms.CONTENT_URI
    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    try {
        contentResolver.delete(uri, selection, selectionArgs)
        messagesDB.delete(id)
        // its recycle-bin entry (if any) went with it
        RecycleBinNotes(this).forget(id)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.deleteScheduledMessage(messageId: Long) {
    try {
        messagesDB.delete(messageId)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.markMessageRead(id: Long, isMMS: Boolean) {
    val uri = if (isMMS) Mms.CONTENT_URI else Sms.CONTENT_URI
    val contentValues = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    contentResolver.update(uri, contentValues, selection, selectionArgs)
    messagesDB.markRead(id)
}

/** How many texts are marked read in one question to the phone. */
private const val MARK_READ_PER_QUERY = 200

/**
 * Marks these very texts of one chat read (and seen): on the phone, in the app's own copy, and the chat in the
 * chat list (the unread widget and the watch are told too). One question to the phone per kind of text instead of
 * one per text. Only the texts given, so one that arrived meanwhile is never marked read unseen.
 */
fun Context.markMessagesRead(threadId: Long, messages: Collection<Message>) {
    if (messages.isEmpty()) return
    val values = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    // a scheduled text isn't on the phone yet: only the app's own copy has it
    val onPhone = messages.filterNot { it.isScheduled }
    listOf(
        Sms.CONTENT_URI to onPhone.filterNot { it.isMMS },
        Mms.CONTENT_URI to onPhone.filter { it.isMMS },
    ).forEach { (uri, texts) ->
        // only numbers go into the question, never text
        texts.map { it.id }.distinct().chunked(MARK_READ_PER_QUERY).forEach { ids ->
            contentResolver.update(uri, values, "${Sms._ID} IN (${ids.joinToString(",")})", null)
        }
    }
    messages.forEach { messagesDB.markRead(it.id) }
    conversationsDB.markRead(threadId)
    WatchLink.unreadChanged(this)
    WatchLink.chatRead(this, threadId)
}

fun Context.markThreadMessagesRead(threadId: Long) {
    val id = threadId.toString()

    val smsValues = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    // every text in the chat, not only received ones: a sent picture or group text the phone saved
    // as "unread" would otherwise keep the whole chat showing as unread for good
    val smsSelection = "${Sms.THREAD_ID}=? AND (${Sms.READ}=? OR ${Sms.SEEN}=?)"
    val smsArgs = arrayOf(id, "0", "0")
    contentResolver.update(Sms.CONTENT_URI, smsValues, smsSelection, smsArgs)

    val mmsValues = ContentValues().apply {
        put(Mms.READ, 1)
        put(Mms.SEEN, 1)
    }
    val mmsSelection = "${Mms.THREAD_ID}=? AND (${Mms.READ}=? OR ${Mms.SEEN}=?)"
    val mmsArgs = arrayOf(id, "0", "0")
    contentResolver.update(Mms.CONTENT_URI, mmsValues, mmsSelection, mmsArgs)

    messagesDB.markThreadRead(threadId)
    conversationsDB.markRead(threadId)
    WatchLink.unreadChanged(this)
    WatchLink.chatRead(this, threadId)
}

/**
 * Marks the chat unread the way other texting apps do: only its newest text from the other person (or people)
 * becomes unread, so the chat shows 1 new text and opens at it. In a chat with nothing received, its newest text.
 * (Until December 2026 every text in the chat was marked unread: a long chat showed 99+ and opened at the oldest
 * text it had loaded.)
 */
fun Context.markThreadMessagesUnread(threadId: Long) {
    newestTextToMarkUnread(threadId)?.let { (uri, id) ->
        val contentValues = ContentValues().apply {
            put(Sms.READ, 0)
            put(Sms.SEEN, 0)
        }
        try {
            contentResolver.update(uri, contentValues, "${Sms._ID} = ?", arrayOf(id.toString()))
        } catch (_: Exception) {
        }
    }
    conversationsDB.markUnread(threadId)
    WatchLink.unreadChanged(this)
}

/** Download notices of picture texts are not texts: never marked, never counted. */
private val NOT_A_NOTICE = "(${Mms.MESSAGE_TYPE} IS NULL OR ${Mms.MESSAGE_TYPE} != ${PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND})"

/** The chat's newest received text (plain or picture), else its newest text of any kind: where it is and its number. */
private fun Context.newestTextToMarkUnread(threadId: Long): Pair<Uri, Long>? {
    // its number, and when it came in milliseconds (a picture text's time is kept in seconds)
    fun newest(uri: Uri, selection: String, toMillis: Long): Pair<Long, Long>? = try {
        contentResolver.query(uri, arrayOf(Sms._ID, Sms.DATE), selection, arrayOf(threadId.toString()), "${Sms.DATE} DESC LIMIT 1")
            ?.use { if (it.moveToFirst()) it.getLong(0) to it.getLong(1) * toMillis else null }
    } catch (_: Exception) {
        null
    }
    for (receivedOnly in listOf(true, false)) {
        val sms = newest(
            Sms.CONTENT_URI,
            "${Sms.THREAD_ID} = ?" + if (receivedOnly) " AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}" else "",
            1L
        )
        val mms = newest(
            Mms.CONTENT_URI,
            "${Mms.THREAD_ID} = ? AND $NOT_A_NOTICE" + if (receivedOnly) " AND ${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_INBOX}" else "",
            1000L
        )
        val pick = if (sms != null && (mms == null || sms.second >= mms.second)) {
            Sms.CONTENT_URI to sms.first
        } else if (mms != null) {
            Mms.CONTENT_URI to mms.first
        } else {
            null
        }
        if (pick != null) return pick
    }
    return null
}

/**
 * Marks read the chat's texts that came up to [untilMillis] (a reply from the notification: a text that lands while
 * the reply is being sent stays new). True when the chat still has unread texts that came after.
 */
fun Context.markThreadMessagesReadUpTo(threadId: Long, untilMillis: Long): Boolean {
    val id = threadId.toString()
    val values = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    // the user's own texts (the reply too) always: one saved as "unread" would keep the chat unread for good
    contentResolver.update(
        Sms.CONTENT_URI, values,
        "${Sms.THREAD_ID} = ? AND (${Sms.DATE} <= ? OR ${Sms.TYPE} != ${Sms.MESSAGE_TYPE_INBOX}) AND (${Sms.READ} = 0 OR ${Sms.SEEN} = 0)",
        arrayOf(id, untilMillis.toString())
    )
    contentResolver.update(
        Mms.CONTENT_URI, values,
        "${Mms.THREAD_ID} = ? AND (${Mms.DATE} <= ? OR ${Mms.MESSAGE_BOX} != ${Mms.MESSAGE_BOX_INBOX}) AND (${Mms.READ} = 0 OR ${Mms.SEEN} = 0)",
        arrayOf(id, (untilMillis / 1000L).toString())
    )
    fun unreadLeft(uri: Uri, selection: String): Boolean = try {
        contentResolver.query(uri, arrayOf(Sms._ID), selection, arrayOf(id), null)?.use { it.moveToFirst() } ?: false
    } catch (_: Exception) {
        false
    }
    val newer = unreadLeft(Sms.CONTENT_URI, "${Sms.THREAD_ID} = ? AND ${Sms.READ} = 0 AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}") ||
        unreadLeft(Mms.CONTENT_URI, "${Mms.THREAD_ID} = ? AND ${Mms.READ} = 0 AND ${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_INBOX} AND $NOT_A_NOTICE")
    if (!newer) {
        messagesDB.markThreadRead(threadId)
        conversationsDB.markRead(threadId)
        WatchLink.chatRead(this, threadId)
    }
    WatchLink.unreadChanged(this)
    return newer
}

/** Whether an unread text came into this chat after [sinceMillis] (a quick look: nothing is changed). */
fun Context.hasUnreadSince(threadId: Long, sinceMillis: Long): Boolean {
    fun any(uri: Uri, selection: String, since: Long): Boolean = try {
        contentResolver.query(uri, arrayOf(Sms._ID), selection, arrayOf(threadId.toString(), since.toString()), null)
            ?.use { it.moveToFirst() } ?: false
    } catch (_: Exception) {
        false
    }
    return any(
        Sms.CONTENT_URI,
        "${Sms.THREAD_ID} = ? AND ${Sms.DATE} > ? AND ${Sms.READ} = 0 AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}",
        sinceMillis
    ) || any(
        Mms.CONTENT_URI,
        "${Mms.THREAD_ID} = ? AND ${Mms.DATE} > ? AND ${Mms.READ} = 0 AND ${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_INBOX} AND $NOT_A_NOTICE",
        sinceMillis / 1000L
    )
}


@SuppressLint("NewApi")
fun Context.getThreadId(address: String): Long {
    return try {
        Threads.getOrCreateThreadId(this, address)
    } catch (_: Exception) {
        0L
    }
}

@SuppressLint("NewApi")
fun Context.getThreadId(addresses: Set<String>): Long {
    return try {
        Threads.getOrCreateThreadId(this, addresses)
    } catch (_: Exception) {
        0L
    }
}

fun Context.showReceivedMessageNotification(
    messageId: Long,
    isMms: Boolean,
    address: String,
    senderName: String,
    body: String,
    threadId: Long,
    bitmap: Bitmap?,
    groupLabel: String? = null,
) {
    // the chat's other unread texts and the person's picture are looked up here, off the main thread (the receivers
    // call this from their own threads); the notification itself is shown on the main thread
    val card = if (Looper.myLooper() == Looper.getMainLooper()) {
        null
    } else {
        try {
            notificationHelper.lookUpCard(threadId, messageId, isMms, body, address, group = !groupLabel.isNullOrBlank())
        } catch (e: Throwable) {
            ReceiveProblems.note(this, "notification-look-up", e)
            null
        }
    }
    Handler(Looper.getMainLooper()).post {
        // each extra on its own: none of them may stop the notification (or crash the app)
        try {
            if (!chatFlags.isLocked(threadId)) copySignInCodeIfWanted(body)
        } catch (e: Throwable) {
            ReceiveProblems.note(this, "notification-code", e)
        }
        // that chat is open on the screen: no pop-up, sound or buzz (the text just shows up in it)
        val chatIsOpen = try {
            com.scooter1084.texts.helpers.OpenChat.isOpen(threadId)
        } catch (e: Throwable) {
            ReceiveProblems.note(this, "notification-open-chat", e)
            false
        }
        if (chatIsOpen) {
            try {
                com.scooter1084.texts.helpers.UnreadWidget.update(this)
            } catch (e: Throwable) {
                ReceiveProblems.note(this, "notification-widget", e)
            }
            return@post
        }
        try {
            notificationHelper.showMessageNotification(
                messageId = messageId,
                isMms = isMms,
                address = address,
                body = body,
                threadId = threadId,
                bitmap = bitmap,
                sender = senderName,
                groupLabel = groupLabel,
                card = card,
            )
        } catch (e: Throwable) {
            // the full notification failed (a picture too big, a shortcut problem...): a plain one instead,
            // so a text never arrives without one
            com.scooter1084.texts.helpers.ReceiveProblems.note(this, "notification", e)
            try {
                notificationHelper.showPlainMessageNotification(threadId, senderName, body, groupLabel)
            } catch (e2: Throwable) {
                com.scooter1084.texts.helpers.ReceiveProblems.note(this, "notification-plain", e2)
            }
        }
    }
}

/** Puts the sign-in code from a text that just arrived on the clipboard, when that setting is on. */
fun Context.copySignInCodeIfWanted(body: String) {
    if (!config.autoCopyCodes) return
    val code = VerificationCodes.find(body) ?: return
    try {
        com.scooter1084.texts.helpers.CodeClipboard.copy(this, code)
    } catch (_: Exception) {
        // some phones refuse copying while the app is in the background; the Copy button is still there
    }
}

fun Context.getNameFromAddress(address: String, privateCursor: Cursor?): String {
    var sender = getNameAndPhotoFromPhoneNumber(address).name
    if (address == sender) {
        val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
        sender = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }?.name ?: address
    }
    return sender
}

/**
 * The same name as [getNameFromAddress], but the privately stored contacts are only looked at (one more trip to
 * the phone) when the phone's own contacts have no name for this number.
 */
fun Context.getNameFromAddress(address: String): String {
    val sender = getNameAndPhotoFromPhoneNumber(address).name
    if (sender != address) return sender
    return getPrivateContacts().firstOrNull { it.doesHavePhoneNumber(address) }?.name ?: address
}

/** The contacts kept privately in Fossify's contacts app (none when it isn't there). The cursor is always closed. */
fun Context.getPrivateContacts(): ArrayList<SimpleContact> {
    val cursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
    return try {
        MyContactsContentProvider.getSimpleContacts(this, cursor)
    } catch (_: Exception) {
        ArrayList()
    } finally {
        try {
            cursor?.close()
        } catch (_: Exception) {
        }
    }
}

fun Context.getContactFromAddress(address: String, callback: ((contact: SimpleContact?) -> Unit)) {
    val privateCursor = getMyContactsCursor(false, true)
    SimpleContactsHelper(this).getAvailableContacts(false) {
        val contact = it.firstOrNull { it.doesHavePhoneNumber(address) }
        if (contact == null) {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            val privateContact = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }
            callback(privateContact)
        } else {
            callback(contact)
        }
    }
}

fun Context.getNotificationBitmap(photoUri: String): Bitmap? {
    val size = resources.getDimension(R.dimen.notification_large_icon_size).toInt()
    if (photoUri.isEmpty()) {
        return null
    }

    val options = RequestOptions()
        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
        .centerCrop()

    return try {
        Glide.with(this)
            .asBitmap()
            .load(photoUri)
            .apply(options)
            .apply(RequestOptions.circleCropTransform())
            .into(size, size)
            .get()
    } catch (_: Exception) {
        null
    }
}

fun Context.removeDiacriticsIfNeeded(text: String): String {
    return if (config.useSimpleCharacters) text.normalizeString() else text
}

fun Context.getSmsDraft(threadId: Long): String {
    val draft = try {
        draftsDB.getDraftById(threadId)
    } catch (_: Exception) {
        null
    }

    return draft?.body.orEmpty()
}

fun Context.getAllDrafts(): HashMap<Long, String> {
    val drafts = HashMap<Long, String>()
    try {
        draftsDB.getAll().forEach {
            drafts[it.threadId] = it.body
        }
        // a draft can be just a photo, with no words
        com.scooter1084.texts.helpers.DraftFiles.threads(this).forEach {
            if (drafts[it].isNullOrEmpty()) drafts[it] = "📎"
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }

    return drafts
}

fun Context.saveSmsDraft(body: String, threadId: Long) {
    // the same words again (the chat was only opened and closed): nothing changed, so the watch's newer draft still wins
    val before = try {
        draftsDB.getDraftById(threadId)
    } catch (_: Exception) {
        null
    }
    if (before != null && before.body == body) return
    val draft = Draft(
        threadId = threadId,
        body = body,
        date = System.currentTimeMillis()
    )

    try {
        draftsDB.insertOrUpdate(draft)
        com.scooter1084.texts.watch.WatchDrafts.changed(this, threadId, draft.date)
    } catch (e: Exception) {
        e.printStackTrace()
        showErrorToast(e)
    }
}

fun Context.deleteSmsDraft(threadId: Long) {
    try {
        // only a draft that was there counts as a change (sent or cleared), for the watch's copy of it
        val had = draftsDB.getDraftById(threadId) != null
        draftsDB.delete(threadId)
        if (had) com.scooter1084.texts.watch.WatchDrafts.changed(this, threadId)
    } catch (e: Exception) {
        e.printStackTrace()
        showErrorToast(e)
    }
}

fun Context.updateLastConversationMessage(threadId: Long) {
    updateLastConversationMessage(setOf(threadId))
}

fun Context.updateLastConversationMessage(threadIds: Iterable<Long>) {
    // update the date and the snippet of the threads, by triggering the
    // following Android code (which runs even if no messages are deleted):
    // https://android.googlesource.com/platform/packages/providers/TelephonyProvider/+/android14-release/src/com/android/providers/telephony/MmsSmsProvider.java#1409
    val uri = Threads.CONTENT_URI
    val selection =
        "1 = 0" // always-false condition, because we don't actually want to delete any messages
    try {
        contentResolver.delete(uri, selection, null)
        for (threadId in threadIds) {
            val newConversation = getConversations(threadId)[0]
            insertOrUpdateConversation(newConversation)
        }
    } catch (_: Exception) {
    }
}

fun Context.getFileSizeFromUri(uri: Uri): Long {
    val assetFileDescriptor = try {
        contentResolver.openAssetFileDescriptor(uri, "r")
    } catch (_: FileNotFoundException) {
        null
    }

    // uses ParcelFileDescriptor#getStatSize underneath if failed
    val length = assetFileDescriptor?.use { it.length } ?: FILE_SIZE_NONE
    if (length != -1L) {
        return length
    }

    // if "content://" uri scheme, try contentResolver table
    if (uri.scheme.equals(ContentResolver.SCHEME_CONTENT)) {
        return contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                // maybe shouldn't trust ContentResolver for size:
                // https://stackoverflow.com/questions/48302972/content-resolver-returns-wrong-size
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex == -1) {
                    return@use FILE_SIZE_NONE
                }
                cursor.moveToFirst()
                return try {
                    cursor.getLong(sizeIndex)
                } catch (_: Throwable) {
                    FILE_SIZE_NONE
                }
            } ?: FILE_SIZE_NONE
    } else {
        return FILE_SIZE_NONE
    }
}

// fix a glitch at enabling Release version minifying from 5.12.3
// reset messages in 5.14.3 again, as PhoneNumber is no longer minified
// reset messages in 5.19.1 again, as SimpleContact is no longer minified
fun Context.clearAllMessagesIfNeeded(callback: () -> Unit) {
    if (!config.wasDbCleared) {
        ensureBackgroundThread {
            messagesDB.deleteAll()
            config.wasDbCleared = true
            Handler(Looper.getMainLooper()).post(callback)
        }
    } else {
        callback()
    }
}

fun Context.subscriptionManagerCompat(): SubscriptionManager {
    return getSystemService(SubscriptionManager::class.java)
}

/** The phone's active SIMs as last read by [readActiveSims]; null before the first read. */
@Volatile
private var activeSimsCache: List<SubscriptionInfo>? = null

/**
 * Reads the phone's active SIMs and keeps them (see [knownActiveSims]). Asking the phone takes a moment, so this is
 * best called off the screen's thread. Empty when they can't be read.
 */
@SuppressLint("MissingPermission")
fun Context.readActiveSims(): List<SubscriptionInfo> {
    val sims = try {
        subscriptionManagerCompat().activeSubscriptionInfoList?.toList().orEmpty()
    } catch (_: Exception) {
        emptyList()
    }
    activeSimsCache = sims
    return sims
}

/** The phone's active SIMs as last read by [readActiveSims], without asking the phone; null when not read yet. */
fun knownActiveSims(): List<SubscriptionInfo>? = activeSimsCache

fun Context.insertOrUpdateConversation(
    conversation: Conversation,
    cachedConv: Conversation? = conversationsDB.getConversationWithThreadId(conversation.threadId),
) {
    var updatedConv = conversation
    if (cachedConv != null && cachedConv.usesCustomTitle) {
        updatedConv = updatedConv.copy(
            title = cachedConv.title,
            usesCustomTitle = true
        )
    }
    conversationsDB.insertOrUpdate(updatedConv)
}

fun Context.renameConversation(conversation: Conversation, newTitle: String): Conversation {
    val updatedConv = conversation.copy(title = newTitle, usesCustomTitle = true)
    try {
        conversationsDB.insertOrUpdate(updatedConv)
        ensureBackgroundThread {
            shortcutHelper.createOrUpdateShortcut(updatedConv)
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return updatedConv
}

fun Context.createTemporaryThread(
    message: Message,
    threadId: Long = generateRandomId(),
    cachedConv: Conversation?,
) {
    val simpleContactHelper = SimpleContactsHelper(this)
    val addresses = message.participants.getAddresses()
    val photoUri = if (addresses.size == 1) {
        simpleContactHelper.getPhotoUriFromPhoneNumber(addresses.first())
    } else {
        ""
    }

    val title = if (cachedConv != null && cachedConv.usesCustomTitle) {
        cachedConv.title
    } else {
        message.participants.getThreadTitle()
    }

    val conversation = Conversation(
        threadId = threadId,
        snippet = message.body,
        date = message.date,
        read = true,
        title = title,
        photoUri = photoUri,
        isGroupConversation = addresses.size > 1,
        phoneNumber = addresses.first(),
        isScheduled = true,
        usesCustomTitle = cachedConv?.usesCustomTitle == true,
        isArchived = false,
        unreadCount = 0,
    )
    try {
        conversationsDB.insertOrUpdate(conversation)
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

fun Context.updateScheduledMessagesThreadId(messages: List<Message>, newThreadId: Long) {
    val scheduledMessages = messages.map { it.copy(threadId = newThreadId) }.toTypedArray()
    messagesDB.insertMessages(*scheduledMessages)
}

fun Context.clearExpiredScheduledMessages(threadId: Long, messagesToDelete: List<Message>? = null) {
    val messages = messagesToDelete ?: messagesDB.getScheduledThreadMessages(threadId)

    try {
        // An overdue scheduled text is never deleted here any more: it was either sent (and removed
        // then) or it is being held because it was too late, and the user decides what happens to it.
        if (messages.isEmpty()) {
            // delete empty temporary thread
            val conversation = conversationsDB.getConversationWithThreadId(threadId)
            if (conversation != null && conversation.isScheduled) {
                conversationsDB.deleteThreadId(threadId)
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
        return
    }
}

fun Context.rescheduleAllScheduledMessages() {
    val scheduledMessages = try {
        messagesDB.getAllScheduledMessages()
    } catch (_: Exception) {
        return
    }

    scheduledMessages.forEach { message ->
        runCatching { scheduleMessage(message) }
    }
}

fun Context.getDefaultKeyboardHeight(): Int {
    return resources.getDimensionPixelSize(R.dimen.default_keyboard_height)
}

fun Context.shouldUnarchive(): Boolean {
    return config.isArchiveAvailable && !config.keepConversationsArchived
}

fun Context.copyToUri(src: Uri, dst: Uri) {
    contentResolver.openInputStream(src)?.use { input ->
        contentResolver.openOutputStream(dst, "rwt")?.use { out ->
            input.copyTo(out)
        }
    }
}
