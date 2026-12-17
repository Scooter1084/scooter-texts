package com.scooter1084.texts.watch

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.WearableListenerService
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.models.SimpleContact
import org.json.JSONArray
import org.json.JSONObject
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.extensions.getAddresses
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.getThreadParticipants
import com.scooter1084.texts.extensions.markThreadMessagesRead
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.notificationHelper
import com.scooter1084.texts.extensions.removeDiacriticsIfNeeded
import com.scooter1084.texts.extensions.subscriptionManagerCompat
import com.scooter1084.texts.extensions.updateLastConversationMessage
import com.scooter1084.texts.helpers.RowLooks
import com.scooter1084.texts.helpers.BuiltInVoice
import com.scooter1084.texts.helpers.CardTexts
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.NotificationLooks
import com.scooter1084.texts.helpers.ReadItVoice
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.messaging.sendMessageCompat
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
        return Tasks.call(if (path == WatchLink.PATH_SAY) slowExecutor else executor) {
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
        WatchLink.PATH_SAY -> say(JSONObject(body))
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
        list.forEach {
            val isLocked = it.threadId in locked
            val look = rowLooks[it.threadId]
            chats.put(
                JSONObject()
                    .apply {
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
                    .put("canReply", !isShortCodeWithLetters(it.phoneNumber))
            )
        }
        return ok()
            .put("chats", chats)
            .put("phrases", JSONArray(WatchSettings(this).phrases))
            .put("undo", config.undoSendSeconds)
    }

    /** The last texts of one chat. Opening a chat on the watch marks it read, like on the phone. */
    private fun thread(threadId: Long): JSONObject {
        if (threadId <= 0) return failed("no chat")
        if (chatFlags.isLocked(threadId)) return ok().put("locked", true).put("messages", JSONArray())
        if (chatFlags.isSpam(threadId)) return failed("not available")

        val messages = JSONArray()
        getMessages(threadId, includeScheduledMessages = false, limit = MAX_MESSAGES)
            .sortedBy { it.date }
            .forEach {
                messages.put(
                    JSONObject()
                        .put("id", it.getStableId())
                        .put("body", it.body)
                        .put("mine", !it.isReceivedMessage())
                        .put("date", it.date.toLong())
                        .put("extra", attachmentName(it))
                        .put("media", CardTexts.mediaKind(it))
                        .put("sender", if (it.isReceivedMessage() && it.participants.size > 1) it.senderName else "")
                )
            }

        markThreadMessagesRead(threadId)
        notificationManager.cancel(threadId.hashCode())
        refreshMessages()
        refreshConversations()
        return ok().put("locked", false).put("messages", messages)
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
        val text = json.optString("text").trim()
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
        try {
            sendMessageCompat(removeDiacriticsIfNeeded(text), addresses, subscriptionId, emptyList(), throwOnError = true)
        } catch (e: Exception) {
            // not remembered as handled: the watch says it could not confirm, and nothing was sent
            return failed("send failed")
        }

        if (threadId <= 0) threadId = getThreadId(addresses.toSet())
        if (threadId > 0) {
            getMessages(threadId, includeScheduledMessages = false, limit = 1).lastOrNull()?.let { messagesDB.insertOrUpdate(it) }
            updateLastConversationMessage(threadId)
        }
        refreshMessages()
        refreshConversations()
        val answer = ok().put("thread", threadId)
        if (request.isNotEmpty()) {
            synchronized(handled) {
                if (handled.size >= MAX_HANDLED) handled.remove(handled.keys.first())
                handled[request] = answer.toString()
            }
        }
        return answer
    }

    /** People to start a new text with. An empty search gives the first names in the address book. */
    private fun contacts(query: String): JSONObject {
        val wanted = query.trim()
        val wantedDigits = wanted.filter { it.isDigit() }
        val latch = CountDownLatch(1)
        var found: List<SimpleContact> = emptyList()
        SimpleContactsHelper(this).getAvailableContacts(false) {
            found = it
            latch.countDown()
        }
        latch.await(CONTACTS_WAIT_SECONDS, TimeUnit.SECONDS)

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
        private const val APP_LOCK = "app_lock"
        private const val KEY_WRAPPED = "scooterWrapped"
        private const val MAX_HANDLED = 50

        /** Send requests already carried out, by their id, with the answer that was given. */
        private val handled = LinkedHashMap<String, String>()
        private const val MAX_MESSAGES = 30
        private const val MAX_SNIPPET = 120
        // row pictures sent with the chat list, at most this much text in all (a handful of small pictures)
        private const val MAX_WATCH_PICTURE_TEXT = 40_000
        private const val MAX_CONTACTS = 40
        /** Longer words than this are read by the watch's own voice (the phone would take too long to make them). */
        private const val MAX_SAY = 800
        private const val WATCH_VOICE = "watch_voice"
        private const val MIN_DIGITS = 3
        private const val CONTACTS_WAIT_SECONDS = 10L
    }
}
