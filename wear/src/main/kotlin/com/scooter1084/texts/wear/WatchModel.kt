package com.scooter1084.texts.wear

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class Load { LOADING, READY, NO_PHONE, FAILED, APP_LOCK }

enum class SendStage { REVIEW, COUNTDOWN, SENDING, SENT, NOT_SURE, APP_LOCK, PARTLY_SENT }

data class Chat(
    val id: Long,
    val title: String,
    val snippet: String,
    val date: Long,
    val unread: Boolean,
    val locked: Boolean,
    val canReply: Boolean,
    /** The chat's own color and emoji from 🎨 Customize on the phone, if it has them. */
    val color: Int? = null,
    val emoji: String = "",
    /** A small copy of the chat's row picture, shown behind its name. */
    val picture: Bitmap? = null,
    val pinned: Boolean = false,
    /** Quiet for a while on the phone (no notifications). */
    val quiet: Boolean = false,
    /** The person's number, for Call (one-person chats only; never a locked chat's). */
    val number: String = "",
    /** The phone's draft for this chat (never a locked chat's). */
    val draft: String = "",
)

/** A chat row's picture sent from the phone (Base64 JPEG), or null. */
private fun rowPicture(text: String): Bitmap? = try {
    if (text.isBlank()) null else Base64.decode(text, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
} catch (_: Exception) {
    null
}

/** One text in a chat. [media]: "photo", "video", "voice", "file" or "" (just words). */
data class Msg(
    val id: Long,
    val body: String,
    val mine: Boolean,
    val date: Long,
    val extra: String,
    val sender: String,
    val media: String = "",
    /** Not read before the chat was opened: the "New" line goes above the first. */
    val unread: Boolean = false,
    /** One of the user's texts that didn't go. */
    val failed: Boolean = false,
    /** For Try again: the failed text's own number on the phone (plain texts only). */
    val resend: Long = 0L,
    /** The reactions to this text (❤️ 👍…). */
    val badge: String = "",
)

data class Person(val name: String, val number: String)

/** Everything the watch screens show. The texts themselves stay on the phone and are fetched when needed. */
class WatchModel(private val app: Application) : AndroidViewModel(app) {
    private val link = PhoneLink(app)
    private var demo = false

    var started = false
        private set
    var chats by mutableStateOf(listOf<Chat>())
        private set
    var chatsLoad by mutableStateOf(Load.LOADING)
        private set
    var phrases by mutableStateOf(listOf<String>())
        private set
    /** The phone's Undo time. Remembered, so a reply opened from a new text's card uses it before the phone answers. */
    var undoSeconds by mutableStateOf(WatchState.undoSeconds(app, DEFAULT_UNDO_SECONDS))
        private set

    /** The watch app is on the screen (false once it's left, or the wrist is lowered and it's put away). */
    var appShown = true

    var openChat by mutableStateOf<Chat?>(null)
        private set
    var messages by mutableStateOf(listOf<Msg>())
        private set
    var threadLoad by mutableStateOf(Load.LOADING)
        private set
    var threadLocked by mutableStateOf(false)
        private set

    /** True for the test build's made-up chats. */
    val isDemo get() = demo

    /** The picture showing on the whole screen (its text's number). */
    var shownPicture by mutableStateOf<Long?>(null)

    /** The last few pictures, so going back and forth doesn't fetch them again. */
    private val pictures = object : LinkedHashMap<String, Bitmap>(KEEP_PICTURES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > KEEP_PICTURES
    }

    var people by mutableStateOf(listOf<Person>())
        private set
    var peopleLoad by mutableStateOf(Load.READY)
        private set
    var peopleQuery by mutableStateOf("")
        private set

    /** Who the text being written is for, and the text itself. */
    var targetName by mutableStateOf("")
        private set
    private var targetThread = 0L
    private var targetAddress = ""
    var draft by mutableStateOf("")

    /** True when the text being written goes to an open chat (and not to someone new). */
    val replyingInChat get() = targetThread > 0

    /** True when there is somebody to send to (false after the watch closed the app in the background). */
    val hasTarget get() = targetThread > 0 || targetAddress.isNotEmpty()

    /** Where the text being sent is: being checked, counting down, going out, done. */
    var sendStage by mutableStateOf(SendStage.REVIEW)
        private set
    var secondsLeft by mutableIntStateOf(0)
        private set
    private var countdown: Job? = null

    /** When the text counting down goes (the watch's own clock since it started, which runs on while it sleeps). */
    private var sendAt = 0L

    /** Who the text counting down or going out is for, its chat, and (sent from its chat) its words. */
    var sendingName by mutableStateOf("")
        private set
    var sendingText by mutableStateOf("")
        private set
    private var sendingThread = 0L
    private var threadJob: Job? = null

    /**
     * The texts of the last few chats opened, so a chat shows at once while the phone sends what's new. Forgotten when
     * the app lock comes on or the watch app is closed; never kept for a locked chat.
     */
    private val lastTexts = object : LinkedHashMap<Long, List<Msg>>(KEPT_CHATS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<Msg>>?) = size > KEPT_CHATS
    }

    /** The watch app is in front (not left, and the screen not off). */
    private var inFront = false

    /** The open chat's texts are what's on screen (not its picture, or the chat list). */
    private var chatShowing = false

    /** The screen a new text is checked and sent from is on screen: it says how the sending goes. */
    var reviewShowing = false

    /** A text came for the open chat that isn't on screen yet. */
    private var missedText = false
    private var newTextJob: Job? = null

    /** The texts showing were last fetched because a new one came while the chat was being looked at. */
    var newTextLanded by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            NewTexts.arrived.collect { if (it == NewTexts.SOME_CHAT || it == openChat?.id) newTextCame() }
        }
    }

    /**
     * A new text for the open chat. It's fetched now only when the chat is really being looked at, because the phone
     * marks a chat read as it hands it over. Otherwise it's fetched as soon as the chat is on screen again.
     */
    private fun newTextCame() {
        missedText = true
        if (!inFront || !chatShowing) return
        newTextJob?.cancel()
        newTextJob = viewModelScope.launch {
            // the phone finishes putting up its own notification first, so marking the chat read takes that away too
            delay(NEW_TEXT_WAIT_MILLIS)
            if (inFront && chatShowing && missedText) reloadThread(quiet = true, newText = true)
        }
    }

    private fun catchUp() {
        if (missedText && inFront && chatShowing) reloadThread(quiet = true)
    }

    fun appResumed() {
        inFront = true
        catchUp()
    }

    /** The open chat came on screen, or went off it. */
    fun chatOnScreen(showing: Boolean) {
        chatShowing = showing
        if (showing) catchUp()
    }

    fun start(demo: Boolean) {
        started = true
        this.demo = demo
        if (demo) loadDemo() else loadChats()
        if (!demo) viewModelScope.launch(Dispatchers.IO) { WatchSends.tellLeftovers(app) }
    }

    private fun <T> JSONArray?.mapObjects(make: (JSONObject) -> T): List<T> {
        val array = this ?: return emptyList()
        return (0 until array.length()).map { make(array.getJSONObject(it)) }
    }

    private suspend fun load(set: (Load) -> Unit, work: suspend () -> Unit) {
        try {
            work()
            set(Load.READY)
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoPhoneException) {
            set(Load.NO_PHONE)
        } catch (e: Exception) {
            set(if (e.message == PhoneLink.APP_LOCK) Load.APP_LOCK else Load.FAILED)
        }
    }

    fun loadChats() {
        if (demo) return
        if (chats.isEmpty()) chatsLoad = Load.LOADING
        viewModelScope.launch {
            load({
                chatsLoad = it
                // the app lock was turned on: forget what was showing
                if (it == Load.APP_LOCK) {
                    chats = emptyList()
                    messages = emptyList()
                    lastTexts.clear()
                }
            }) {
                val json = link.ask(PhoneLink.PATH_CHATS)
                if (!json.optBoolean("ok")) error(json.optString("error"))
                chats = json.optJSONArray("chats").mapObjects {
                    Chat(
                        id = it.getLong("id"),
                        title = it.optString("title"),
                        snippet = it.optString("snippet"),
                        date = it.optLong("date"),
                        unread = it.optBoolean("unread"),
                        locked = it.optBoolean("locked"),
                        canReply = it.optBoolean("canReply", true),
                        color = if (it.has("color")) it.optInt("color") else null,
                        emoji = it.optString("emoji"),
                        picture = rowPicture(it.optString("picture")),
                        pinned = it.optBoolean("pinned"),
                        quiet = it.optBoolean("quiet"),
                        number = it.optString("number"),
                        draft = it.optString("draft"),
                    )
                }
                json.optJSONArray("reactions")?.let { list ->
                    val got = (0 until list.length()).map { list.optString(it) }.filter { it.isNotBlank() }
                    if (got.isNotEmpty()) reactions = got
                }
                val list = json.optJSONArray("phrases")
                phrases = if (list == null) emptyList() else (0 until list.length()).map { list.getString(it) }
                heardUndoTime(json)
                WatchState.setUnread(getApplication(), chats.count { it.unread })
            }
            // drafts typed here while the phone was out of reach go over now
            if (chatsLoad == Load.READY) pushWaitingDrafts()
        }
    }

    /** The phone's Undo time came with an answer. Switched Off, a text already counting down goes now. */
    private fun heardUndoTime(json: JSONObject) {
        if (!json.has("undo")) return
        undoSeconds = json.optInt("undo", DEFAULT_UNDO_SECONDS)
        WatchState.setUndoSeconds(app, undoSeconds)
        if (undoSeconds <= 0 && sendStage == SendStage.COUNTDOWN) sendAt = 0L
    }

    fun openThread(chat: Chat) {
        openChat = chat
        threadLocked = chat.locked
        // the draft waiting in this chat (typed here and not on the phone yet, else the phone's)
        chatDraft = draftFor(chat)
        resendId = 0L
        resendBody = ""
        // a text that finished going (or couldn't tell) before this chat opened: ready for the next
        if (sendStage != SendStage.COUNTDOWN && sendStage != SendStage.SENDING) {
            sendStage = SendStage.REVIEW
        }
        scrollToDraft = false
        reactionFor = null
        // back in the chat of a text still waiting or going: its bubble and Undo show again
        sendingFromChat = sendRunning() && sendingThread == chat.id && sendingText.isNotEmpty()
        // its new-text card has done its job
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { TextNotifications.cancelNow(app, chat.id) }
        if (demo) return
        if (chat.locked) {
            messages = emptyList()
            lastTexts.remove(chat.id)
            threadLoad = Load.READY
            return
        }
        // what was there last time shows at once; the phone's answer replaces it a moment later
        val kept = lastTexts[chat.id]
        newTextLanded = false
        messages = kept ?: emptyList()
        threadLoad = if (kept != null) Load.READY else Load.LOADING
        reloadThread()
    }

    /**
     * Fetches the open chat's texts from the phone. [quiet]: if that fails, the texts already showing stay. [newText]:
     * a text came while the chat was being looked at, so the "New" line stays above the first one that did.
     */
    fun reloadThread(quiet: Boolean = false, newText: Boolean = false) {
        val chat = openChat ?: return
        missedText = false
        if (demo || chat.locked) return
        val keepShowing = quiet && threadLoad == Load.READY
        // only the chat on screen may fill the screen: a slow answer for the chat before is dropped
        threadJob?.cancel()
        threadJob = viewModelScope.launch {
            load({
                if (openChat?.id == chat.id) {
                    if (keepShowing && (it == Load.NO_PHONE || it == Load.FAILED)) {
                        // tried again when the chat next comes on screen, or with the next text
                        missedText = true
                        return@load
                    }
                    threadLoad = it
                    if (it == Load.APP_LOCK) {
                        messages = emptyList()
                        lastTexts.clear()
                    }
                }
            }) {
                val json = link.ask(PhoneLink.PATH_THREAD, chat.id.toString())
                if (openChat?.id != chat.id) return@load
                if (!json.optBoolean("ok")) error(json.optString("error"))
                threadLocked = json.optBoolean("locked")
                val stillNew = if (newText) messages.filter { it.unread }.map { it.id }.toSet() else emptySet()
                newTextLanded = newText
                messages = json.optJSONArray("messages").mapObjects {
                    val id = it.getLong("id")
                    Msg(
                        id = id,
                        body = it.optString("body"),
                        mine = it.optBoolean("mine"),
                        date = it.optLong("date"),
                        extra = it.optString("extra"),
                        sender = it.optString("sender"),
                        media = it.optString("media"),
                        unread = it.optBoolean("unread") || id in stillNew,
                        failed = it.optBoolean("failed"),
                        resend = it.optLong("resend"),
                        badge = it.optString("badge"),
                    )
                }
                // kept for next time, already read (the phone marks them read as it answers)
                if (threadLocked) lastTexts.remove(chat.id) else lastTexts[chat.id] = messages.map { it.copy(unread = false) }
                if (json.has("draftTime") && !threadLocked) mergeDraft(chat.id, json.optString("draft"), json.optLong("draftTime"))
                heardUndoTime(json)
            }
        }
    }

    /** A text's picture (or its video's still), from here or the phone; null if it can't be had. */
    suspend fun picture(thread: Long, id: Long): Bitmap? {
        val key = "$thread:$id"
        pictures[key]?.let { return it }
        val got = if (demo) {
            PhoneMedia.demoPicture()
        } else {
            try {
                PhoneMedia.picture(getApplication<Application>(), thread, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (got != null) pictures[key] = got
        return got
    }

    /** A text's video to play here, from the phone (or kept from before). */
    suspend fun video(thread: Long, id: Long): VideoState {
        if (demo) return VideoState.Missing
        return try {
            VideoState.Ready(PhoneMedia.video(getApplication<Application>(), thread, id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: PhoneMedia.NoVideo) {
            if (e.tooBig) VideoState.TooBig else VideoState.Missing
        } catch (_: Exception) {
            VideoState.Missing
        }
    }

    /** A text's voice note, from here or the phone; null if it can't be had. */
    suspend fun voiceNote(thread: Long, id: Long): File? {
        if (demo) return null
        return try {
            PhoneMedia.media(getApplication<Application>(), thread, id)?.takeIf { it.mime.startsWith("audio/") }?.file
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun loadPeople(query: String) {
        peopleQuery = query
        if (demo) return
        peopleLoad = Load.LOADING
        viewModelScope.launch {
            load({ peopleLoad = it }) {
                val json = link.ask(PhoneLink.PATH_CONTACTS, query)
                if (!json.optBoolean("ok")) error(json.optString("error"))
                people = json.optJSONArray("contacts").mapObjects { Person(it.optString("name"), it.optString("number")) }
            }
        }
    }

    /** The next text goes to the chat that is open. */
    fun startReply() {
        val chat = openChat ?: return
        targetThread = chat.id
        targetAddress = ""
        targetName = chat.title
        draft = ""
        resetSend()
    }

    /** The next text goes to this person (a new text). */
    fun startNew(person: Person) {
        targetThread = 0L
        targetAddress = person.number
        targetName = person.name.ifEmpty { person.number }
        draft = ""
        resetSend()
    }

    /**
     * Send was tapped: count down the Undo time, then ask the phone to send exactly the text and
     * person that were on screen at the tap. This runs here, not in the screen, so it keeps its
     * place whatever the screen does: leaving the watch app or lowering the wrist doesn't stop it,
     * and only Undo does. With the Undo time Off there is no countdown: it goes at the tap.
     */
    fun beginSend() {
        if (sendStage != SendStage.REVIEW) return
        val text = draft.trim()
        if (text.isEmpty() || !hasTarget) return
        sendingFromChat = false
        reactionFor = null
        val request = JSONObject()
            .put("thread", targetThread)
            .put("address", targetAddress)
            .put("text", text)
            .put("request", UUID.randomUUID().toString())
        countDownThenSend(request, targetName, text) {}
    }

    /** Undo: stop, and go back to checking the text (a chat's words are back in its draft box). */
    fun undoSend() {
        if (sendStage != SendStage.COUNTDOWN) return
        countdown?.cancel()
        countdown = null
        bringBackWords()
        sendStage = SendStage.REVIEW
        sendingFromChat = false
        reactionFor = null
    }

    /** Undone, or the phone never confirmed it: its words are in its chat's box again (also after leaving and coming back). */
    private fun bringBackWords() {
        if (sendingText.isNotEmpty() && openChat?.id == sendingThread && chatDraft.isBlank()) chatDraft = sendingText
    }

    // ------------------------------------------------------------ the open chat's draft and sending from it

    /** The open chat's draft: talked, typed, or both. It waits in the chat until it's sent or cleared. */
    var chatDraft by mutableStateOf("")
        private set

    /** The draft is a text that didn't go, tried again: it's sent in that text's place (while it's still [resendBody]). */
    private var resendId = 0L
    private var resendBody = ""

    /** Show the draft (Reply on a card, or Try again). */
    var scrollToDraft by mutableStateOf(false)
        private set

    /** Bumped each time the chat should scroll to the draft. */
    var draftScrolls by mutableIntStateOf(0)
        private set

    /** The countdown on screen is for the chat's draft (not a new text's review screen). */
    var sendingFromChat by mutableStateOf(false)
        private set

    /** The text a reaction counting down is for, and its emoji. */
    var reactionFor by mutableStateOf<Pair<Long, String>?>(null)
        private set

    /** The reactions to pick from: the phone's quick set. */
    var reactions by mutableStateOf(listOf("❤️", "👍", "👎", "😂", "‼️", "❓"))
        private set

    /** How big the words in a chat are (pinch, or Aa). 1 is the usual. */
    var wordScale by mutableFloatStateOf(WordSize.get(app))
        private set

    /** The listening in the chat lets go of the microphone when the watch app is left. */
    var onAppPaused: (() -> Unit)? = null

    private var draftPush: Job? = null

    fun appPaused() {
        inFront = false
        onAppPaused?.invoke()
    }

    /** Reply on a new text's card: its chat, showing the draft. */
    fun showDraft() {
        scrollToDraft = true
        draftScrolls++
    }

    fun changeChatDraft(text: String) {
        val chat = openChat ?: return
        if (chat.locked || threadLocked || chatSendRunning()) return
        chatDraft = text
        if (text.isBlank()) resendId = 0L
        ChatDrafts.put(app, chat.id, WatchDraft(text, System.currentTimeMillis(), synced = false))
        // the phone gets it a moment after typing or talking stops
        draftPush?.cancel()
        if (!demo) {
            draftPush = viewModelScope.launch {
                delay(DRAFT_PUSH_MILLIS)
                pushDraft(chat.id)
            }
        }
    }

    /** Words talked in the chat (or a quick reply) go on the end of the draft. */
    fun addToDraft(words: String) {
        val now = chatDraft.trimEnd()
        changeChatDraft(if (now.isEmpty()) words else "$now $words")
    }

    /** Try again on a text that didn't go: its words go into the draft (after anything being written), to send again. */
    fun tryAgain(message: Msg) {
        if (chatSendRunning()) return
        val now = chatDraft.trim()
        val failed = message.body.trim()
        val combined = when {
            now.isEmpty() -> failed
            failed.isEmpty() || now == failed || now.endsWith(" $failed") -> now
            else -> "$now $failed"
        }
        if (combined != chatDraft) changeChatDraft(combined)
        // sent in its own place only when the draft is just that text
        resendId = if (combined == failed && message.resend > 0) message.resend else 0L
        resendBody = if (resendId > 0) failed else ""
        showDraft()
    }

    /** Leaving the chat: the draft goes to the phone now. */
    fun leaveChat() {
        val chat = openChat ?: return
        draftPush?.cancel()
        draftPush = null
        if (!demo) viewModelScope.launch { pushDraft(chat.id) }
    }

    /** Send from the chat: the Undo countdown, then the phone sends exactly the draft that was there at the tap. */
    fun sendFromChat() {
        val chat = openChat ?: return
        if (sendStage != SendStage.REVIEW || chat.locked || threadLocked || !chat.canReply) return
        val text = chatDraft.trim()
        if (text.isEmpty()) return
        val request = JSONObject()
            .put("thread", chat.id)
            .put("address", "")
            .put("text", text)
            .put("clearDraft", true)
            .put("request", UUID.randomUUID().toString())
        // words added after Try again make it a new text (the one that didn't go stays as it is)
        if (resendId > 0 && text == resendBody) request.put("resend", resendId)
        sendingFromChat = true
        reactionFor = null
        // the words stay the chat's draft until the phone says they went, so they can't be lost
        draftPush?.cancel()
        countDownThenSend(request, chat.title, text, bubble = true) {
            // the draft is gone on both (the phone clears its copy as it sends)
            if (openChat?.id == chat.id && chatDraft.trim() == text) {
                chatDraft = ""
                resendId = 0L
            }
            val left = ChatDrafts.get(app, chat.id)
            if (left == null || left.text.trim() == text) {
                ChatDrafts.put(app, chat.id, WatchDraft("", System.currentTimeMillis(), synced = true))
            }
            chats = chats.map { if (it.id == chat.id && it.draft.trim() == text) it.copy(draft = "") else it }
            // it stays in the chat as a text of the user's; the phone's own copy takes its place in a moment
            if (openChat?.id == chat.id && !threadLocked) {
                val now = System.currentTimeMillis()
                newTextLanded = true
                messages = messages + Msg(-now, text, mine = true, date = now / MILLIS, extra = "", sender = "")
            }
        }
    }

    /** A reaction to a text, with the same Undo countdown as any text. */
    fun sendReaction(message: Msg, emoji: String) {
        val chat = openChat ?: return
        if (sendStage != SendStage.REVIEW || chat.locked || threadLocked || !chat.canReply || message.body.isBlank()) return
        val request = JSONObject()
            .put("thread", chat.id)
            .put("address", "")
            .put("reaction", emoji)
            .put("about", message.body)
            .put("request", UUID.randomUUID().toString())
        sendingFromChat = false
        reactionFor = message.id to emoji
        countDownThenSend(request, chat.title, emoji) {
            if (demo) messages = messages.map { if (it.id == message.id) it.copy(badge = emoji) else it }
        }
    }

    /** The chat's draft is counting down to go, or going. */
    fun chatSendRunning() = sendingFromChat && sendRunning()

    private fun sendRunning() = sendStage == SendStage.COUNTDOWN || sendStage == SendStage.SENDING

    /** Leaving a chat while its text or reaction counts down or goes: it carries on by itself. */
    fun leavingChatSend() {
        if (!sendingFromChat && reactionFor == null) return
        when (sendStage) {
            // another chat opened meanwhile says who it's for, with Undo while there's time
            SendStage.COUNTDOWN, SendStage.SENDING -> {
                sendingFromChat = false
                reactionFor = null
            }
            else -> {
                sendStage = SendStage.REVIEW
                sendingFromChat = false
                reactionFor = null
            }
        }
    }

    /** The chat's send or reaction is done (or it couldn't tell): ready for the next, with the chat fetched again. */
    fun finishChatSend() {
        if (sendStage == SendStage.COUNTDOWN || sendStage == SendStage.SENDING) return
        sendStage = SendStage.REVIEW
        sendingFromChat = false
        reactionFor = null
        reloadThread()
    }

    /** [words]: what goes (a reaction's emoji), for a card if it can't be told on screen. [bubble]: it shows in its chat. */
    private fun countDownThenSend(request: JSONObject, name: String, words: String, bubble: Boolean = false, onSent: () -> Unit) {
        val id = request.optString("request")
        val thread = request.optLong("thread")
        sendingName = name
        sendingThread = thread
        sendingText = if (bubble) words else ""
        secondsLeft = undoSeconds
        sendAt = SystemClock.elapsedRealtime() + undoSeconds * MILLIS
        sendStage = SendStage.COUNTDOWN
        WatchSends.begin(app, id, thread, name, words, undoSeconds)
        // in the app's own scope, not this screen's: it carries on when the watch app is left or closed
        val job = WatchSends.scope.launch {
            var left = sendAt - SystemClock.elapsedRealtime()
            while (left > 0) {
                secondsLeft = ((left + MILLIS - 1) / MILLIS).toInt()
                delay(minOf(left, MILLIS))
                left = sendAt - SystemClock.elapsedRealtime()
            }
            secondsLeft = 0
            sendStage = SendStage.SENDING
            // from here it finishes whatever happens to the screen
            withContext(NonCancellable) {
                val result = deliver(request)
                // partly sent counts as sent here: the draft goes, so it can't be sent again to the people who got it
                if (result == SendStage.SENT || result == SendStage.PARTLY_SENT) onSent() else bringBackWords()
                sendStage = result
                // the screen that would say so isn't showing: a card says it instead
                if (!(appShown && (chatShowing || reviewShowing)) && (result == SendStage.NOT_SURE || result == SendStage.APP_LOCK)) {
                    withContext(Dispatchers.IO) {
                        if (result == SendStage.APP_LOCK) {
                            val card = JSONObject().put("thread", thread).put("title", name)
                            TextNotifications.showNotSent(app, card, app.getString(R.string.not_sent_app_lock_words, words))
                        } else {
                            WatchSends.tellNotSure(app, thread, name, words)
                        }
                    }
                }
                // the app was opened again from a card meanwhile: that screen's chat gets the text too
                if (!appShown && thread > 0) NewTexts.tell(thread)
            }
        }
        countdown = job
        // done, or undone: runs once either way, even when it was undone before it began
        job.invokeOnCompletion { WatchSends.end(app, id) }
    }

    /** The phone's draft for a chat, and when it changed: the newest of it and the watch's wins. */
    private fun mergeDraft(thread: Long, words: String, at: Long) {
        // its words are on their way: the draft is settled once the phone has answered
        if (WatchSends.isGoing(thread)) return
        val local = ChatDrafts.get(app, thread)
        when {
            // typed here after the phone's: the phone gets it
            local != null && !local.synced && local.at >= at -> viewModelScope.launch { pushDraft(thread) }
            local != null && local.synced && local.at == at && local.text == words -> Unit
            else -> {
                ChatDrafts.put(app, thread, WatchDraft(words, at, synced = true))
                if (openChat?.id == thread && chatDraft != words) {
                    chatDraft = words
                    resendId = 0L
                }
            }
        }
    }

    /** Hands a chat's draft to the phone. If the phone's was typed later, that one comes back and wins. */
    private suspend fun pushDraft(thread: Long) {
        // never while its words are on their way: a late copy would bring the draft back after it went
        if (demo || WatchSends.isGoing(thread)) return
        val local = ChatDrafts.get(app, thread) ?: return
        if (local.synced) return
        try {
            val answer = link.ask(PhoneLink.PATH_DRAFT, JSONObject().put("thread", thread).put("text", local.text).put("time", local.at).toString())
            if (!answer.optBoolean("ok")) return
            val words = answer.optString("draft")
            val at = answer.optLong("draftTime")
            if (WatchSends.isGoing(thread)) return
            // typed again meanwhile: that newer draft goes next time
            if (ChatDrafts.get(app, thread)?.at != local.at) return
            ChatDrafts.put(app, thread, WatchDraft(words, at, synced = true))
            if (openChat?.id == thread && chatDraft != words) {
                chatDraft = words
                resendId = 0L
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // the phone is out of reach: it goes once the chat list loads again
        }
    }

    private fun pushWaitingDrafts() {
        if (demo) return
        val waiting = ChatDrafts.waiting(app).keys
        if (waiting.isEmpty()) return
        viewModelScope.launch { waiting.forEach { pushDraft(it) } }
    }

    /** The draft to show under a chat in the list: one typed here and not on the phone yet, else the phone's. */
    fun draftFor(chat: Chat): String {
        if (chat.locked) return ""
        val local = ChatDrafts.get(app, chat.id)
        val words = if (local != null && !local.synced) local.text else chat.draft
        // on its way already: not offered to be sent again
        return if (WatchSends.isGoing(chat.id, words)) "" else words
    }

    /** Pinch or Aa: bigger or smaller words in a chat, kept for next time. */
    fun setWordSize(scale: Float) {
        wordScale = scale.coerceIn(WordSize.SMALLEST, WordSize.BIGGEST)
        WordSize.set(app, wordScale)
    }

    // ------------------------------------------------------------ the chat list's touch-and-hold menu

    /** The chat whose menu is showing. */
    var menuChat by mutableStateOf<Chat?>(null)
    var chatDoLoad by mutableStateOf(Load.READY)
        private set

    /** The chat to call (after "Call …?"). */
    var callChat by mutableStateOf<Chat?>(null)

    /** Mark read or unread, pin or unpin, quiet ([forHow]: hour, 8hours, tomorrow, always) or not. Nothing sends or deletes. */
    fun chatDo(chat: Chat, what: String, forHow: String = "", done: () -> Unit) {
        if (demo) {
            Log.i(TAG, "demo chat menu: $what")
            chats = chats.map {
                if (it.id != chat.id) {
                    it
                } else {
                    when (what) {
                        "read" -> it.copy(unread = false)
                        "unread" -> it.copy(unread = true)
                        "pin" -> it.copy(pinned = true)
                        "unpin" -> it.copy(pinned = false)
                        "quiet" -> it.copy(quiet = true)
                        "unquiet" -> it.copy(quiet = false)
                        else -> it
                    }
                }
            }
            done()
            return
        }
        chatDoLoad = Load.LOADING
        viewModelScope.launch {
            load({ chatDoLoad = it }) {
                val answer = link.ask(PhoneLink.PATH_CHAT_DO, JSONObject().put("thread", chat.id).put("do", what).put("for", forHow).toString())
                if (!answer.optBoolean("ok")) error(answer.optString("error"))
            }
            if (chatDoLoad == Load.READY) {
                loadChats()
                done()
            }
        }
    }

    fun forgetChatDoProblem() {
        chatDoLoad = Load.READY
    }

    /** Asks the phone to call the chat's person (the watch couldn't). True when the phone started the call. */
    suspend fun callFromPhone(chat: Chat): Boolean {
        if (demo) return true
        return try {
            link.ask(PhoneLink.PATH_CALL, chat.id.toString()).optBoolean("ok")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Ready for the next text, once this one is done. */
    fun resetSend() {
        if (sendStage == SendStage.COUNTDOWN || sendStage == SendStage.SENDING) return
        sendStage = SendStage.REVIEW
    }

    /** Hands the text to the phone. A refusal because of the app lock is certain: nothing was sent. */
    private suspend fun deliver(request: JSONObject): SendStage {
        if (demo) {
            delay(DEMO_SEND_MILLIS)
            Log.i(TAG, if (request.has("reaction")) "demo reaction sent" else "demo text sent")
            return SendStage.SENT
        }
        return try {
            val answer = link.ask(PhoneLink.PATH_SEND, request.toString())
            when {
                answer.optBoolean("ok") -> SendStage.SENT
                answer.optString("error") == PhoneLink.APP_LOCK -> SendStage.APP_LOCK
                // a group text that went to some of the people: never offered again (they'd get it twice)
                answer.optString("error") == PhoneLink.PARTLY_SENT -> SendStage.PARTLY_SENT
                else -> SendStage.NOT_SURE
            }
        } catch (_: Exception) {
            SendStage.NOT_SURE
        }
    }

    /** Made-up chats for trying the screens without a phone. Only reachable in a test build. */
    private fun loadDemo() {
        val now = System.currentTimeMillis() / MILLIS
        chats = listOf(
            Chat(1, "Mom", "Dinner on Sunday?", now - 120, unread = true, locked = false, canReply = true, number = "5550101"),
            Chat(2, "Sam", "On my way", now - 3600, unread = false, locked = false, canReply = true, number = "5550102"),
            Chat(3, "Alex", "Locked chat", now - 7200, unread = false, locked = true, canReply = true),
            Chat(4, "AMAZON", "Your order has shipped", now - 86400, unread = false, locked = false, canReply = false),
        )
        chatsLoad = Load.READY
        phrases = listOf("Yes", "No", "OK", "On my way", "Call you later", "Thanks!")
        openChat = chats.first()
        messages = listOf(
            Msg(1, "Are you free this weekend?", false, now - 900, "", ""),
            Msg(2, "I think so. Why?", true, now - 800, "", ""),
            Msg(6, "Running 10 min late", true, now - 700, "", "", failed = true),
            Msg(3, "", false, now - 300, "Photo", "", "photo"),
            Msg(5, "", false, now - 200, "Voice note", "", "voice"),
            Msg(4, "Dinner on Sunday?", false, now - 120, "", "", unread = true),
        )
        threadLoad = Load.READY
        people = listOf(Person("Alex", "5550100"), Person("Mom", "5550101"), Person("Sam", "5550102"))
        peopleLoad = Load.READY
        targetThread = 1
        targetName = "Mom"
        draft = "Yes, see you at six"
    }

    companion object {
        private const val TAG = "ScooterWatch"
        private const val DEFAULT_UNDO_SECONDS = 5
        private const val DEMO_SEND_MILLIS = 600L
        private const val MILLIS = 1000L
        private const val KEEP_PICTURES = 6
        private const val KEPT_CHATS = 8
        private const val DRAFT_PUSH_MILLIS = 1500L
        private const val NEW_TEXT_WAIT_MILLIS = 300L
    }
}
