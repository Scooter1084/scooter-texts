package com.scooter1084.texts.watch

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Telephony
import android.telecom.TelecomManager
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.WearableListenerService
import com.google.android.gms.wearable.ChannelClient
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.models.SimpleContact
import org.json.JSONArray
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.deleteSmsDraft
import com.scooter1084.texts.extensions.getAddresses
import com.scooter1084.texts.extensions.getAllDrafts
import com.scooter1084.texts.extensions.markThreadMessagesUnread
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.getThreadParticipants
import com.scooter1084.texts.extensions.markThreadMessagesRead
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.messagingUtils
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.extensions.removeDiacriticsIfNeeded
import com.scooter1084.texts.extensions.subscriptionManagerCompat
import com.scooter1084.texts.extensions.updateLastConversationMessage
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.BuiltInVoice
import com.scooter1084.texts.helpers.CardTexts
import com.scooter1084.texts.helpers.ChatFlags
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.QuietChats
import com.scooter1084.texts.helpers.Reactions
import com.scooter1084.texts.helpers.NotificationLooks
import com.scooter1084.texts.helpers.ReadItVoice
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.messaging.partlySentNote
import com.scooter1084.texts.messaging.sendMessageForReport
import com.scooter1084.texts.models.Conversation
import com.scooter1084.texts.models.Message
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Answers the watch app. Only the Scooter Texts watch app paired with this phone can reach it
 * (Wear OS only delivers between the same app, signed the same way, on paired devices).
 * Locked chats and the Spam folder are never sent to the watch.
 */
class WatchBridgeService : WearableListenerService() {
    private val executor = Executors.newSingleThreadExecutor()
    /** Making Read it's voice takes a while: it has its own line, so Send, chats and pictures never wait behind it. */
    private val slowExecutor = Executors.newSingleThreadExecutor()

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (!path.startsWith(WatchLink.PATH_PREFIX)) return null
        return Tasks.call(if (path == WatchLink.PATH_SAY || path == WatchLink.PATH_VIDEO) slowExecutor else executor) {
            val answer = try {
                val (watchLocked, body) = unwrap(String(request, Charsets.UTF_8))
                // with the app lock on, texts only go to a watch that has its own screen lock
                if (config.isAppPasswordProtectionOn && !watchLocked) failed(APP_LOCK) else handle(path, body)
            } catch (e: Exception) {
                failed(e.message ?: e.javaClass.simpleName)
            }
            answer.toString().toByteArray(Charsets.UTF_8)
        }
    }

    /**
     * Newer watch apps wrap each request with whether the watch has a screen lock (and, newer still, whether the
     * watch app can show new texts itself); older ones send the bare request.
     */
    private fun unwrap(raw: String): Pair<Boolean, String> = try {
        val json = JSONObject(raw)
        if (json.has(KEY_WRAPPED)) {
            val watchLocked = json.optBoolean("watchLocked")
            val canShowTexts = if (json.has("canNotify")) json.optBoolean("canNotify") else null
            WatchLink.heardFromWatch(this, canShowTexts, watchLocked)
            watchLocked to json.optString("body")
        } else {
            false to raw
        }
    } catch (_: Exception) {
        false to raw
    }

    private fun ok() = JSONObject().put("ok", true)

    private fun failed(why: String) = JSONObject().put("ok", false).put("error", why)

    private fun handle(path: String, body: String): JSONObject = when (path) {
        WatchLink.PATH_CHATS -> chats()
        WatchLink.PATH_THREAD -> thread(body.toLongOrNull() ?: 0L)
        WatchLink.PATH_SEND -> send(JSONObject(body))
        WatchLink.PATH_CONTACTS -> contacts(body)
        WatchLink.PATH_READ -> markRead(body.toLongOrNull() ?: 0L)
        WatchLink.PATH_MEDIA -> media(JSONObject(body))
        WatchLink.PATH_VIDEO -> video(JSONObject(body))
        WatchLink.PATH_SAY -> say(JSONObject(body))
        WatchLink.PATH_DRAFT -> draft(JSONObject(body))
        WatchLink.PATH_CHAT_DO -> chatDo(JSONObject(body))
        WatchLink.PATH_CALL -> call(body.toLongOrNull() ?: 0L)
        else -> failed("unknown request")
    }

    private fun chats(): JSONObject {
        val flags = chatFlags
        // hidden chats never show on the watch
        val spam = flags.spamThreads + flags.hiddenThreads
        val locked = flags.lockedThreads
        val pinned = config.pinnedConversations
        val list = conversationsDB.getNonArchived()
            .filterNot { it.threadId in spam }
            .sortedWith(
                compareByDescending<Conversation> { pinned.contains(it.threadId.toString()) }.thenByDescending { it.date }
            )
            .take(MAX_CHATS)

        val chats = JSONArray()
        // each chat's own color and emoji (🎨 Customize) show on the watch too
        val rowLookStore = RowLooks(this)
        val rowLooks = rowLookStore.all()
        var pictureText = 0
        var draftText = 0
        val drafts = getAllDrafts()
        list.forEach {
            val isLocked = it.threadId in locked
            val look = rowLooks[it.threadId]
            val canReply = !isShortCodeWithLetters(it.phoneNumber)
            chats.put(
                JSONObject()
                    .apply {
                        // never a locked chat's draft; the number only for one person (Call on the watch)
                        if (!isLocked) {
                            drafts[it.threadId]?.takeIf { words -> words.isNotBlank() && words != DRAFT_FILES_ONLY }
                                ?.let { words ->
                                    // whole while the list has room (the open chat gets it whole from the phone anyway)
                                    val shown = if (draftText + words.length <= MAX_DRAFTS_TEXT) words.take(MAX_DRAFT) else words.take(MAX_SNIPPET)
                                    draftText += shown.length
                                    put("draft", shown)
                                }
                            if (!it.isGroupConversation && canReply && it.phoneNumber.isNotBlank()) put("number", it.phoneNumber)
                        }
                        if (pinned.contains(it.threadId.toString())) put("pinned", true)
                        if (flags.isMuted(it.threadId)) put("quiet", true)
                        look?.color?.let { color -> put("color", color) }
                        look?.emoji?.let { emoji -> put("emoji", emoji) }
                        // a tiny copy of the chat's row picture: never for a locked chat, and only a few per answer
                        if (look?.picture != null && !isLocked && pictureText < MAX_WATCH_PICTURE_TEXT) {
                            rowLookStore.watchPicture(look)?.let { picture ->
                                pictureText += picture.length
                                put("picture", picture)
                            }
                        }
                    }
                    .put("id", it.threadId)
                    .put("title", it.title)
                    .put("snippet", if (isLocked) getString(R.string.locked_chat) else it.snippet.take(MAX_SNIPPET))
                    .put("date", it.date.toLong())
                    .put("unread", !it.read)
                    .put("locked", isLocked)
                    .put("canReply", canReply)
            )
        }
        return ok()
            .put("chats", chats)
            .put("phrases", JSONArray(WatchSettings(this).phrases))
            .put("undo", config.undoSendSeconds)
            .put("reactions", JSONArray(Reactions.quickSet(config.quickReactions)))
    }

    /** The last texts of one chat. Opening a chat on the watch marks it read, like on the phone. */
    private fun thread(threadId: Long): JSONObject {
        if (threadId <= 0) return failed("no chat")
        if (chatFlags.isLocked(threadId)) return ok().put("locked", true).put("messages", JSONArray())
        if (chatFlags.isSpam(threadId)) return failed("not available")

        val messages = JSONArray()
        val list = getMessages(threadId, includeScheduledMessages = false, limit = MAX_MESSAGES).sortedBy { it.date }
        // a reaction shows as its emoji under the text it's about, as on the phone
        val reactions = Reactions.collect(list)
        list.forEach {
            if (it.getStableId() in reactions.hidden) return@forEach
            val one = JSONObject()
                .put("id", it.getStableId())
                .put("body", it.body)
                .put("mine", !it.isReceivedMessage())
                .put("date", it.date.toLong())
                .put("extra", attachmentName(it))
                .put("media", CardTexts.mediaKind(it))
                .put("sender", if (it.isReceivedMessage() && it.participants.size > 1) it.senderName else "")
            // not read before this opened: the watch draws its "New" line above the first one
            if (it.isReceivedMessage() && !it.read) one.put("unread", true)
            if (it.type == Telephony.Sms.MESSAGE_TYPE_FAILED) {
                one.put("failed", true)
                // a plain text is tried again in its own place, as on the phone
                if (!it.isMMS) one.put("resend", it.id)
            }
            reactions.badges[it.getStableId()]?.let { badge -> one.put("badge", badge) }
            messages.put(one)
        }

        // the watch gets its answer first; marking read (slow on a big chat) happens straight after
        executor.execute {
            try {
                markThreadMessagesRead(threadId)
                notificationManager.cancel(threadId.hashCode())
                refreshMessages()
                refreshConversations()
            } catch (_: Exception) {
                // it stays unread on the phone, as if the watch had never opened it
            }
        }
        val (draft, draftTime) = WatchDrafts.current(this, threadId)
        return ok().put("locked", false).put("messages", messages).put("draft", draft).put("draftTime", draftTime)
            .put("undo", config.undoSendSeconds)
    }

    /** Mark as read on the watch's notification: the same as Mark as read on the phone's. */
    private fun markRead(threadId: Long): JSONObject {
        if (threadId <= 0) return failed("no chat")
        notificationManager.cancel(threadId.hashCode())
        notificationHelper.forgetChat(threadId)
        markThreadMessagesRead(threadId)
        refreshMessages()
        refreshConversations()
        return ok()
    }

    /**
     * A text's picture (small), a still of its video, or its voice note, a piece at a time. Never from a locked,
     * hidden or Spam chat, and on a card only where pictures may show in that chat's notifications.
     */
    private fun media(json: JSONObject): JSONObject {
        val threadId = json.optLong("thread")
        val id = json.optLong("id")
        val part = json.optInt("part")
        if (threadId <= 0 || id == 0L) return failed("no text")
        val flags = chatFlags
        if (flags.isLocked(threadId) || flags.isHidden(threadId) || flags.isSpam(threadId)) return failed("not available")
        if (json.optBoolean("card") && NotificationLooks(this).resolve(threadId).photoPreviews == false) return failed("no pictures")
        val key = "media:$threadId:$id"
        val prepared = WatchMedia.find(key) ?: run {
            val message = getMessages(threadId, includeScheduledMessages = false, limit = MAX_MESSAGES)
                .firstOrNull { it.getStableId() == id } ?: return failed("not found")
            WatchMedia.prepare(this, message)?.also { WatchMedia.keep(key, it) } ?: return failed("nothing to show")
        }
        return WatchMedia.answer(prepared, part)
    }

    /** A text's video, to play on the watch: a ticket for it, then the watch fetches it over a channel. */
    private fun video(json: JSONObject): JSONObject {
        val threadId = json.optLong("thread")
        val id = json.optLong("id")
        if (threadId <= 0 || id == 0L) return failed("no text")
        val flags = chatFlags
        if (flags.isLocked(threadId) || flags.isHidden(threadId) || flags.isSpam(threadId)) return failed("not available")
        val message = getMessages(threadId, includeScheduledMessages = false, limit = MAX_MESSAGES)
            .firstOrNull { it.getStableId() == id } ?: return failed("not found")
        return WatchVideo.prepare(this, message)
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path.startsWith(WatchVideo.PATH_FILE)) WatchVideo.send(this, channel) else super.onChannelOpened(channel)
    }

    /**
     * Read it on the watch: the sound of the words in the voice picked for Read it on the phone, a piece at a time.
     * "watch_voice" means the watch's own voice reads instead (the phone's own voice is picked, or the built-in one
     * can't run here, or the words are too long to make in time).
     */
    private fun say(json: JSONObject): JSONObject {
        val part = json.optInt("part")
        val given = json.optString("key")
        if (given.isNotEmpty()) {
            WatchMedia.find(given)?.let { return WatchMedia.answer(it, part).put("key", given) }
            if (part > 0) return failed("gone")
        }
        val text = json.optString("text").trim()
        if (text.isEmpty()) return failed("nothing to say")
        if (text.length > MAX_SAY) return failed(WATCH_VOICE)
        val choice = ReadItVoice(this)
        val voice = choice.voice
        if (voice == ReadItVoice.PHONE || !BuiltInVoice.usable) return failed(WATCH_VOICE)
        val speed = choice.speedValue
        val key = "say:${text.hashCode()}:$voice:$speed"
        val prepared = WatchMedia.find(key) ?: run {
            val (samples, rate) = BuiltInVoice.makeSound(this, text, voice, speed) ?: return failed(WATCH_VOICE)
            WatchSound.pack(samples, rate).also { WatchMedia.keep(key, it) }
        }
        return WatchMedia.answer(prepared, part).put("key", key)
    }

    /** Photos and other attachments stay on the phone; the watch only says what is there. */
    private fun attachmentName(message: Message): String {
        val type = message.attachment?.attachments?.firstOrNull { !it.mimetype.startsWith("text/") }?.mimetype ?: return ""
        return getString(
            when {
                type.startsWith("image/") -> R.string.watch_photo
                type.startsWith("video/") -> R.string.watch_video
                type.startsWith("audio/") -> R.string.watch_voice_note
                else -> R.string.watch_attachment
            }
        )
    }

    /** Sends one text. The watch only asks for this after Send was tapped there and the Undo time passed. */
    private fun send(json: JSONObject): JSONObject {
        // a reaction goes as the text phones already understand (Loved “see you at 6”)
        val reaction = json.optString("reaction")
        val about = json.optString("about").trim()
        val text = if (reaction.isNotEmpty()) {
            if (about.isEmpty()) "" else Reactions.textFor(reaction, about)
        } else {
            json.optString("text").trim()
        }
        var threadId = json.optLong("thread")
        if (text.isEmpty()) return failed("nothing to send")

        // the same request arriving twice (a hiccup in the watch link) is only ever sent once
        val request = json.optString("request")
        if (request.isNotEmpty()) {
            synchronized(handled) {
                handled[request]?.let { return JSONObject(it) }
            }
        }

        val addresses = if (threadId > 0) {
            if (chatFlags.isLocked(threadId)) return failed("locked")
            if (chatFlags.isSpam(threadId)) return failed("not available")
            getThreadParticipants(threadId, null).getAddresses()
        } else {
            val address = json.optString("address").trim()
            // a new text to someone whose chat is locked, hidden or spam: refused, like a reply would be
            if (address.isNotEmpty()) {
                val existing = getThreadId(address)
                if (existing > 0 && (chatFlags.isLocked(existing) || chatFlags.isHidden(existing))) return failed("locked")
                if (existing > 0 && chatFlags.isSpam(existing)) return failed("not available")
            }
            listOf(address).filter { it.isNotEmpty() }
        }
        if (addresses.isEmpty()) return failed("nobody to send to")

        // use the SIM picked for this person, like the phone does
        var subscriptionId: Int? = null
        if (addresses.size == 1) {
            try {
                val sims = subscriptionManagerCompat().activeSubscriptionInfoList
                if ((sims?.size ?: 0) > 1) {
                    subscriptionId = sims?.getOrNull(config.getUseSIMIdAtNumber(addresses.first()))?.subscriptionId
                }
            } catch (_: SecurityException) {
                // not allowed to look at the SIMs: the phone's usual SIM is used
            }
        }
        // a text of the user's still waiting its Undo time in that chat goes first, so they arrive in the order written
        try {
            val chat = if (threadId > 0) threadId else getThreadId(addresses.toSet())
            if (chat > 0) ChatSends.waitingIn(this, chat)?.let { ChatSends.sendNow(this, it.id, onScreen = false) }
        } catch (_: Throwable) {
        }
        // A text that didn't go, tried again from the watch: sent in its own place, and only while it still shows as
        // not sent here. Tried again on the phone meanwhile (or deleted), nothing goes, not even as a new text.
        val resend = json.optLong("resend").takeIf { it > 0 }
        if (resend != null && (threadId <= 0 || !messagingUtils.isFailedText(resend, threadId))) return failed(ALREADY_SENT)
        // A group text tried again from the watch (its copy in the group chat) only goes to the people whose own
        // copy didn't go, so nobody gets it twice.
        val report = try {
            sendMessageForReport(removeDiacriticsIfNeeded(text), addresses, subscriptionId, emptyList(), messageId = resend, throwOnError = true)
        } catch (e: Exception) {
            // not remembered as handled: the watch says it could not confirm, and nothing was sent
            return failed("send failed")
        }
        if (report.outcome != SendOutcome.HANDED_OFF) return failed("send failed")

        if (threadId <= 0) threadId = getThreadId(addresses.toSet())
        // Only part of a group text went: it is handled all the same, and the watch is told it may not have gone to
        // everyone (an older watch app says it couldn't confirm it), never to send it again.
        val answer = if (report.partly) failed(PARTLY_SENT).put("thread", threadId) else ok().put("thread", threadId)
        // remembered as handled as soon as it went: asked again, it is never sent again, even if what follows fails
        if (request.isNotEmpty()) {
            synchronized(handled) {
                if (handled.size >= MAX_HANDLED) handled.remove(handled.keys.first())
                handled[request] = answer.toString()
            }
        }
        try {
            // sent from the chat's draft on the watch: the draft is gone on both
            if (threadId > 0 && json.optBoolean("clearDraft")) {
                deleteSmsDraft(threadId)
                WatchDrafts.changed(this, threadId)
            }
        } catch (_: Exception) {
            // it went: only the draft is left over
        }
        // the watch gets its "Sent" first; bringing the phone's own lists up to date happens straight after
        executor.execute {
            try {
                if (threadId > 0) {
                    getMessages(threadId, includeScheduledMessages = false, limit = 1).lastOrNull()?.let { messagesDB.insertOrUpdate(it) }
                    updateLastConversationMessage(threadId)
                }
                // the phone says who it didn't go to
                if (report.partly) ChatSends.tellPartlySent(this, addresses, threadId, partlySentNote(report, filesKept = false))
            } catch (_: Exception) {
                // it went: the chat catches up the next time it's read
            }
            refreshMessages()
            refreshConversations()
        }
        return answer
    }

    /** A chat's draft from the watch. The newest wins (the phone's, if it was typed there later). */
    private fun draft(json: JSONObject): JSONObject {
        val threadId = json.optLong("thread")
        if (threadId <= 0) return failed("no chat")
        val flags = chatFlags
        if (flags.isLocked(threadId) || flags.isHidden(threadId) || flags.isSpam(threadId)) return failed("not available")
        val at = json.optLong("time").takeIf { it > 0 } ?: System.currentTimeMillis()
        val (words, time) = WatchDrafts.fromWatch(this, threadId, json.optString("text"), at)
        // the chat list shows it as a draft, like the phone's own
        refreshConversations()
        return ok().put("draft", words).put("draftTime", time)
    }

    /** The watch's chat list menu. Nothing here sends or deletes anything. */
    private fun chatDo(json: JSONObject): JSONObject {
        val threadId = json.optLong("thread")
        if (threadId <= 0) return failed("no chat")
        val flags = chatFlags
        if (flags.isHidden(threadId) || flags.isSpam(threadId)) return failed("not available")
        when (json.optString("do")) {
            "read" -> return markRead(threadId)
            "unread" -> markThreadMessagesUnread(threadId)
            "pin" -> config.addPinnedConversationByThreadId(threadId)
            "unpin" -> config.removePinnedConversationByThreadId(threadId)
            "quiet" -> {
                val now = System.currentTimeMillis()
                // the same choices as the phone's "Quiet for a while"
                val until = when (json.optString("for")) {
                    "hour" -> now + HOUR_MILLIS
                    "8hours" -> now + EIGHT_HOURS * HOUR_MILLIS
                    "tomorrow" -> QuietChats.tomorrowMorning()
                    "always" -> ChatFlags.MUTED_FOR_GOOD
                    else -> return failed("how long")
                }
                flags.setMuted(threadId, until)
                notificationManager.cancel(threadId.hashCode())
            }
            "unquiet" -> flags.setMuted(threadId, null)
            else -> return failed("unknown")
        }
        refreshMessages()
        refreshConversations()
        WatchLink.unreadChanged(this)
        return ok()
    }

    /**
     * Calls a one-person chat's number from the phone, when the watch can't call itself. Only after "Call …?" was
     * answered on the watch, and only with the phone's OK to make calls.
     */
    @SuppressLint("MissingPermission") // checked just below; a refusal is caught too
    private fun call(threadId: Long): JSONObject {
        if (threadId <= 0) return failed("no chat")
        val flags = chatFlags
        if (flags.isLocked(threadId) || flags.isHidden(threadId) || flags.isSpam(threadId)) return failed("not available")
        val chat = conversationsDB.getConversationWithThreadId(threadId) ?: return failed("no chat")
        if (chat.isGroupConversation || chat.phoneNumber.isBlank()) return failed("no number")
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) return failed(NO_CALLS)
        return try {
            getSystemService(TelecomManager::class.java)?.placeCall(Uri.fromParts("tel", chat.phoneNumber, null), Bundle())
                ?: return failed(NO_CALLS)
            ok()
        } catch (_: Exception) {
            failed(NO_CALLS)
        }
    }

    /**
     * The address book, read once and kept for a few minutes: each letter typed in the watch's search asks again, and
     * reading every contact each time made it slow.
     */
    private fun addressBook(): List<SimpleContact> {
        kept?.let { (at, people) -> if (System.currentTimeMillis() - at < CONTACTS_KEEP_MILLIS) return people }
        val latch = CountDownLatch(1)
        var found: List<SimpleContact>? = null
        SimpleContactsHelper(this).getAvailableContacts(false) {
            found = it
            latch.countDown()
        }
        latch.await(CONTACTS_WAIT_SECONDS, TimeUnit.SECONDS)
        val people = found ?: return emptyList()
        kept = System.currentTimeMillis() to people
        return people
    }

    /** People to start a new text with. An empty search gives the first names in the address book. */
    private fun contacts(query: String): JSONObject {
        val wanted = query.trim()
        val wantedDigits = wanted.filter { it.isDigit() }
        val found = addressBook()

        val people = JSONArray()
        found.asSequence()
            .filter { it.phoneNumbers.isNotEmpty() }
            .filter { person ->
                wanted.isEmpty() || person.name.contains(wanted, ignoreCase = true) ||
                    (wantedDigits.length >= MIN_DIGITS && person.phoneNumbers.any { it.normalizedNumber.contains(wantedDigits) })
            }
            .distinctBy { it.name }
            .sortedBy { it.name.lowercase() }
            .take(MAX_CONTACTS)
            .forEach { people.put(JSONObject().put("name", it.name).put("number", it.phoneNumbers.first().normalizedNumber)) }
        return ok().put("contacts", people)
    }

    companion object {
        private const val MAX_CHATS = 40
        private const val CONTACTS_KEEP_MILLIS = 5 * 60 * 1000L
        /** The address book as last read, and when: shared by every copy of this service. */
        @Volatile
        private var kept: Pair<Long, List<SimpleContact>>? = null
        private const val APP_LOCK = "app_lock"
        /** The answer to a send that only reached some of a group (the watch must not send it again). */
        private const val PARTLY_SENT = "partly_sent"
        /** The answer to Try again on a text that went, or is going, from the phone meanwhile (or was deleted): nothing went. */
        private const val ALREADY_SENT = "already sent"
        private const val KEY_WRAPPED = "scooterWrapped"
        private const val MAX_HANDLED = 50

        /** Send requests already carried out, by their id, with the answer that was given. */
        private val handled = LinkedHashMap<String, String>()
        private const val MAX_MESSAGES = 30
        private const val MAX_SNIPPET = 120
        /** A draft goes whole (a cut-down copy would replace the full one when edited); this only stops a runaway. */
        private const val MAX_DRAFT = 4000

        /** All the chat list's drafts together, so they can't make the answer too big for the watch link. */
        private const val MAX_DRAFTS_TEXT = 30_000
        // row pictures sent with the chat list, at most this much text in all (a handful of small pictures)
        private const val MAX_WATCH_PICTURE_TEXT = 40_000
        private const val MAX_CONTACTS = 40
        /** Longer words than this are read by the watch's own voice (the phone would take too long to make them). */
        private const val MAX_SAY = 800
        private const val WATCH_VOICE = "watch_voice"
        private const val MIN_DIGITS = 3
        private const val CONTACTS_WAIT_SECONDS = 10L
        private const val HOUR_MILLIS = 60 * 60 * 1000L
        private const val EIGHT_HOURS = 8
        private const val NO_CALLS = "no_calls"
        /** What the drafts list says for a draft that's only a photo (the watch shows words only). */
        private const val DRAFT_FILES_ONLY = "📎"
    }
}
