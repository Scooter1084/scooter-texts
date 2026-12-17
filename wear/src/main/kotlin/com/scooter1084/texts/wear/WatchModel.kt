package com.scooter1084.texts.wear

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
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

enum class SendStage { REVIEW, COUNTDOWN, SENDING, SENT, NOT_SURE, APP_LOCK }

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
)

data class Person(val name: String, val number: String)

/** Everything the watch screens show. The texts themselves stay on the phone and are fetched when needed. */
class WatchModel(app: Application) : AndroidViewModel(app) {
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
    var undoSeconds by mutableStateOf(DEFAULT_UNDO_SECONDS)
        private set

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
    private var threadJob: Job? = null

    fun start(demo: Boolean) {
        started = true
        this.demo = demo
        if (demo) loadDemo() else loadChats()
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
                    )
                }
                val list = json.optJSONArray("phrases")
                phrases = if (list == null) emptyList() else (0 until list.length()).map { list.getString(it) }
                undoSeconds = json.optInt("undo", DEFAULT_UNDO_SECONDS)
                WatchState.setUnread(getApplication(), chats.count { it.unread })
            }
        }
    }

    fun openThread(chat: Chat) {
        openChat = chat
        threadLocked = chat.locked
        // its new-text card has done its job
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { TextNotifications.cancelNow(app, chat.id) }
        if (demo) return
        messages = emptyList()
        if (chat.locked) {
            threadLoad = Load.READY
            return
        }
        threadLoad = Load.LOADING
        reloadThread()
    }

    fun reloadThread() {
        val chat = openChat ?: return
        if (demo || chat.locked) return
        // only the chat on screen may fill the screen: a slow answer for the chat before is dropped
        threadJob?.cancel()
        threadJob = viewModelScope.launch {
            load({
                if (openChat?.id == chat.id) {
                    threadLoad = it
                    if (it == Load.APP_LOCK) messages = emptyList()
                }
            }) {
                val json = link.ask(PhoneLink.PATH_THREAD, chat.id.toString())
                if (openChat?.id != chat.id) return@load
                if (!json.optBoolean("ok")) error(json.optString("error"))
                threadLocked = json.optBoolean("locked")
                messages = json.optJSONArray("messages").mapObjects {
                    Msg(
                        id = it.getLong("id"),
                        body = it.optString("body"),
                        mine = it.optBoolean("mine"),
                        date = it.optLong("date"),
                        extra = it.optString("extra"),
                        sender = it.optString("sender"),
                        media = it.optString("media"),
                    )
                }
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
     * place whatever the screen does. If the watch app is left during the countdown, [undoSend]
     * is called and nothing is sent.
     */
    fun beginSend() {
        if (sendStage != SendStage.REVIEW) return
        val text = draft.trim()
        if (text.isEmpty() || !hasTarget) return
        val request = JSONObject()
            .put("thread", targetThread)
            .put("address", targetAddress)
            .put("text", text)
            .put("request", UUID.randomUUID().toString())
        sendStage = SendStage.COUNTDOWN
        secondsLeft = undoSeconds
        countdown = viewModelScope.launch {
            while (secondsLeft > 0) {
                delay(MILLIS)
                secondsLeft--
            }
            sendStage = SendStage.SENDING
            sendStage = withContext(NonCancellable) { deliver(request) }
        }
    }

    /** Undo, or the watch app was left while counting down: stop, and go back to checking the text. */
    fun undoSend() {
        if (sendStage != SendStage.COUNTDOWN) return
        countdown?.cancel()
        countdown = null
        sendStage = SendStage.REVIEW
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
            Log.i(TAG, "demo text sent")
            return SendStage.SENT
        }
        return try {
            val answer = link.ask(PhoneLink.PATH_SEND, request.toString())
            when {
                answer.optBoolean("ok") -> SendStage.SENT
                answer.optString("error") == PhoneLink.APP_LOCK -> SendStage.APP_LOCK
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
            Chat(1, "Mom", "Dinner on Sunday?", now - 120, unread = true, locked = false, canReply = true),
            Chat(2, "Sam", "On my way", now - 3600, unread = false, locked = false, canReply = true),
            Chat(3, "Alex", "Locked chat", now - 7200, unread = false, locked = true, canReply = true),
            Chat(4, "AMAZON", "Your order has shipped", now - 86400, unread = false, locked = false, canReply = false),
        )
        chatsLoad = Load.READY
        phrases = listOf("Yes", "No", "OK", "On my way", "Call you later", "Thanks!")
        openChat = chats.first()
        messages = listOf(
            Msg(1, "Are you free this weekend?", false, now - 900, "", ""),
            Msg(2, "I think so. Why?", true, now - 800, "", ""),
            Msg(3, "", false, now - 300, "Photo", "", "photo"),
            Msg(5, "", false, now - 200, "Voice note", "", "voice"),
            Msg(4, "Dinner on Sunday?", false, now - 120, "", ""),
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
    }
}
