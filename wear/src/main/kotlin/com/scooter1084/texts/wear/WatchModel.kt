package com.scooter1084.texts.wear

import android.app.Application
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

/** What the listening screen's words are for. */
enum class ListenFor { REPLY, NAME }

enum class SendStage { REVIEW, COUNTDOWN, SENDING, SENT, NOT_SURE, APP_LOCK }

data class Chat(
    val id: Long,
    val title: String,
    val snippet: String,
    val date: Long,
    val unread: Boolean,
    val locked: Boolean,
    val canReply: Boolean,
)

data class Msg(
    val id: Long,
    val body: String,
    val mine: Boolean,
    val date: Long,
    val extra: String,
    val sender: String,
    /** "image" or "video" when the text has one the watch can show, otherwise empty. */
    val media: String = "",
)

/** A picture or video fetched from the phone, ready on the watch. */
data class Media(val kind: String, val file: File) {
    val isVideo get() = kind == VIDEO

    companion object {
        const val IMAGE = "image"
        const val VIDEO = "video"
    }
}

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

    /**
     * The texts each chat had when last opened, so opening it again shows them straight away
     * while the newest come from the phone. Kept in memory only, never saved on the watch, and
     * forgotten when the app closes or the app lock turns on.
     */
    private val lastTexts = HashMap<Long, List<Msg>>()

    /** The picture or video open on the watch, and how getting it is going. */
    var media by mutableStateOf<Media?>(null)
        private set
    var mediaLoad by mutableStateOf(Load.READY)
        private set

    /** Why it could not be got, when the phone said: [PhoneLink.TOO_BIG] or [PhoneLink.GONE]. */
    var mediaProblem by mutableStateOf("")
        private set
    private var mediaJob: Job? = null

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

    /** What the listening screen is open for: the text itself, or a name to find. */
    var listenFor = ListenFor.REPLY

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
        if (demo) return
        if (chat.locked) {
            messages = emptyList()
            lastTexts.remove(chat.id)
            threadLoad = Load.READY
            return
        }
        // last time's texts right away, if this chat was opened before; the newest follow
        val earlier = lastTexts[chat.id]
        messages = earlier ?: emptyList()
        threadLoad = if (earlier != null) Load.READY else Load.LOADING
        reloadThread()
    }

    fun reloadThread() {
        val chat = openChat ?: return
        if (demo || chat.locked) return
        viewModelScope.launch {
            load({
                threadLoad = it
                if (it == Load.APP_LOCK) {
                    messages = emptyList()
                    lastTexts.clear()
                }
            }) {
                val json = link.ask(PhoneLink.PATH_THREAD, chat.id.toString())
                if (!json.optBoolean("ok")) error(json.optString("error"))
                val locked = json.optBoolean("locked")
                val fresh = json.optJSONArray("messages").mapObjects {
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
                if (locked) lastTexts.remove(chat.id) else lastTexts[chat.id] = fresh
                // only if that chat is still the one open (a quick back-and-open of another can overtake it)
                if (openChat?.id == chat.id) {
                    threadLocked = locked
                    messages = if (locked) emptyList() else fresh
                }
            }
        }
    }

    /** Gets a picture or video from the phone: [message] from the chat list, or [mmsId] from a text's alert. */
    fun openMedia(threadId: Long, message: Long = 0L, mmsId: Long = 0L) {
        lastMedia = Triple(threadId, message, mmsId)
        mediaJob?.cancel()
        media = null
        mediaProblem = ""
        mediaLoad = Load.LOADING
        if (demo) {
            mediaLoad = Load.FAILED
            return
        }
        mediaJob = viewModelScope.launch {
            load({ mediaLoad = it }) {
                // only one at a time is ever kept on the watch
                withContext(Dispatchers.IO) { mediaFolder().listFiles()?.forEach { it.delete() } }
                val request = JSONObject().put("thread", threadId).put("message", message).put("mms", mmsId)
                val json = link.ask(PhoneLink.PATH_MEDIA, request.toString())
                if (!json.optBoolean("ok")) {
                    mediaProblem = json.optString("error")
                    error(mediaProblem)
                }
                val kind = json.optString("kind")
                val file = File(mediaFolder().apply { mkdirs() }, "${System.nanoTime()}.${if (kind == Media.VIDEO) "mp4" else "jpg"}")
                media = Media(kind, link.fetch(PhoneLink.PATH_MEDIA_FILE + json.getString("token"), file, MAX_MEDIA_BYTES))
            }
        }
    }

    private var lastMedia: Triple<Long, Long, Long>? = null

    fun retryMedia() {
        lastMedia?.let { (thread, message, mms) -> openMedia(thread, message, mms) }
    }

    /** Left the picture or video: it is not kept on the watch. */
    fun closeMedia() {
        mediaJob?.cancel()
        mediaJob = null
        val shown = media
        media = null
        if (shown != null) viewModelScope.launch(Dispatchers.IO) { shown.file.delete() }
    }

    private fun mediaFolder() = File(getApplication<Application>().cacheDir, MEDIA_FOLDER)

    override fun onCleared() {
        mediaFolder().listFiles()?.forEach { it.delete() }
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
            Msg(3, "", false, now - 300, "Photo", "", media = Media.IMAGE),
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
        private const val MEDIA_FOLDER = "media"
        private const val MAX_MEDIA_BYTES = 16L * 1024 * 1024
    }
}
