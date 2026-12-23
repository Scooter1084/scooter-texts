package com.scooter1084.texts.watch

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.conversationsDB

/**
 * The phone's side of the link to the Scooter Texts watch app. It goes over the watch's own
 * Bluetooth connection (Wear OS Data Layer): the app still has no internet permission.
 */
object WatchLink {
    const val PATH_PREFIX = "/scooter/"
    const val PATH_CHATS = "/scooter/chats"
    const val PATH_THREAD = "/scooter/thread"
    const val PATH_SEND = "/scooter/send"
    const val PATH_CONTACTS = "/scooter/contacts"
    const val PATH_STATE = "/scooter/state"
    /** The watch asks: mark this chat read (its notification's Mark as read). */
    const val PATH_READ = "/scooter/read"
    /** The phone tells the watch app about a new text, for its own notification. */
    const val PATH_TEXT = "/scooter/text"
    /** The phone tells the watch app a chat was read, so its notification goes. */
    const val PATH_WAS_READ = "/scooter/was_read"
    /** The watch asks for a text's picture or voice note, a piece at a time (WatchMedia). */
    const val PATH_MEDIA = "/scooter/media"
    /** The watch asks for Read it's voice saying some words, a piece at a time (WatchSound). */
    const val PATH_SAY = "/scooter/say"
    /** The watch asks to play a text's video: the phone answers with a ticket, then streams it (WatchVideo). */
    const val PATH_VIDEO = "/scooter/video"
    /** The watch hands over a chat's draft (typed there), and gets back whichever is newest. */
    const val PATH_DRAFT = "/scooter/draft"
    /** The watch's chat list menu: mark read or unread, pin, quiet. Nothing there sends or deletes. */
    const val PATH_CHAT_DO = "/scooter/chat_do"
    /** The watch asks the phone to call a chat's person (only after "Call …?" was answered there). */
    const val PATH_CALL = "/scooter/call"
    /** The phone tells the watch app a text of the user's didn't go, for a card. */
    const val PATH_NOT_SENT = "/scooter/not_sent"
    /** Only a watch app new enough to show texts itself says it has this. */
    const val CAPABILITY = "scooter_texts_watch"
    const val KEY_UNREAD = "unread"
    const val KEY_STAMP = "stamp"

    @Volatile
    private var lastSent = -1

    private const val PREFS = "watch_link"
    private const val KEY_SHOWS_TEXTS = "watch_app_shows_texts"
    private const val KEY_WATCH_LOCKED = "watch_locked"
    private const val WAIT_SECONDS = 10L
    /** How long the watch app gets to show a text before the phone's own copy goes to the watch instead. */
    private const val SHOW_WAIT_SECONDS = 20L
    /** The watch app lets the phone's copy through only with this tag (Bridging.FALLBACK_TAG there). */
    const val FALLBACK_TAG = "scooter_fallback"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * True once the Scooter watch app said it shows new texts itself. The phone's own notification for a new
     * text then stays off the watch, so a text doesn't buzz there twice.
     */
    fun watchAppShowsTexts(context: Context) = prefs(context).getBoolean(KEY_SHOWS_TEXTS, false)

    /** True when the watch last said it has its own screen lock (for the app lock). */
    fun watchLocked(context: Context) = prefs(context).getBoolean(KEY_WATCH_LOCKED, false)

    /** What a request from the watch app said about it: whether it can show texts, and whether it has a screen lock. */
    fun heardFromWatch(context: Context, canShowTexts: Boolean?, watchLocked: Boolean) {
        prefs(context).edit().apply {
            if (canShowTexts != null) putBoolean(KEY_SHOWS_TEXTS, canShowTexts)
            putBoolean(KEY_WATCH_LOCKED, watchLocked)
        }.apply()
    }

    /**
     * Hands a new text to the Scooter watch app, which shows it in its own notification. When the watch app
     * can't show it (it isn't there, or its notifications are off), [onNotShown] runs on the main thread, so
     * the phone's own notification can go to the watch after all.
     */
    fun sendNewText(context: Context, text: WatchText, onNotShown: () -> Unit) {
        val app = context.applicationContext
        ensureBackgroundThread {
            val shown = try {
                val capability = Wearable.getCapabilityClient(app)
                val nearby = Tasks.await(capability.getCapability(CAPABILITY, CapabilityClient.FILTER_REACHABLE), WAIT_SECONDS, TimeUnit.SECONDS).nodes
                if (nearby.isEmpty()) {
                    // no paired watch has the watch app any more: the phone's notifications go to the watch again
                    val anywhere = Tasks.await(capability.getCapability(CAPABILITY, CapabilityClient.FILTER_ALL), WAIT_SECONDS, TimeUnit.SECONDS).nodes
                    if (anywhere.isEmpty()) prefs(app).edit().putBoolean(KEY_SHOWS_TEXTS, false).apply()
                    false
                } else {
                    var any = false
                    val bytes = text.toJson().toByteArray(Charsets.UTF_8)
                    nearby.forEach { node ->
                        try {
                            val answer = Tasks.await(Wearable.getMessageClient(app).sendRequest(node.id, PATH_TEXT, bytes), SHOW_WAIT_SECONDS, TimeUnit.SECONDS)
                            val json = JSONObject(String(answer, Charsets.UTF_8))
                            val showed = json.optBoolean("shown")
                            heardFromWatch(app, showed, json.optBoolean("watchLocked"))
                            if (showed) any = true
                        } catch (_: Throwable) {
                            // this watch didn't answer
                        }
                    }
                    any
                }
            } catch (_: Throwable) {
                // no Wear OS support on this phone, or the watch didn't answer in time
                false
            }
            if (!shown) Handler(Looper.getMainLooper()).post { runCatching(onNotShown) }
        }
    }

    /**
     * A text of the user's didn't go: the watch app shows a card for it, as the phone's own card stays off the watch
     * while the watch app shows texts. Never for a hidden chat, nor for a watch the app lock keeps out.
     */
    fun textNotSent(context: Context, threadId: Long, name: String) {
        val app = context.applicationContext
        if (threadId <= 0 || !watchAppShowsTexts(app)) return
        // the chat is open on the phone: it's right there
        if (com.scooter1084.texts.helpers.OpenChat.isOpen(threadId)) return
        ensureBackgroundThread {
            try {
                val flags = app.chatFlags
                if (flags.isHidden(threadId) || flags.isSpam(threadId)) return@ensureBackgroundThread
                if (app.config.isAppPasswordProtectionOn && !watchLocked(app)) return@ensureBackgroundThread
                val nodes = Tasks.await(
                    Wearable.getCapabilityClient(app).getCapability(CAPABILITY, CapabilityClient.FILTER_REACHABLE),
                    WAIT_SECONDS, TimeUnit.SECONDS
                ).nodes
                val bytes = JSONObject()
                    .put("thread", threadId)
                    .put("title", name)
                    .put("locked", flags.isLocked(threadId))
                    .put("time", System.currentTimeMillis())
                    .toString().toByteArray(Charsets.UTF_8)
                nodes.forEach { Wearable.getMessageClient(app).sendMessage(it.id, PATH_NOT_SENT, bytes) }
            } catch (_: Throwable) {
                // no watch nearby: the phone's own card says it
            }
        }
    }

    /** A chat was read on the phone: its notification on the watch goes (only one that came before [upTo]). */
    fun chatRead(context: Context, threadId: Long, upTo: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        if (!watchAppShowsTexts(app)) return
        ensureBackgroundThread {
            try {
                val nodes = Tasks.await(
                    Wearable.getCapabilityClient(app).getCapability(CAPABILITY, CapabilityClient.FILTER_REACHABLE),
                    WAIT_SECONDS, TimeUnit.SECONDS
                ).nodes
                val bytes = JSONObject().put("thread", threadId).put("upTo", upTo).toString().toByteArray(Charsets.UTF_8)
                nodes.forEach { Wearable.getMessageClient(app).sendMessage(it.id, PATH_WAS_READ, bytes) }
            } catch (_: Throwable) {
                // no watch nearby: its notification stays until it's opened or swiped away there
            }
        }
    }

    /** Tells the watch how many chats have unread texts, for its tile and watch face shortcut. */
    fun unreadChanged(context: Context) {
        val app = context.applicationContext
        com.scooter1084.texts.helpers.UnreadWidget.update(app)
        ensureBackgroundThread {
            try {
                val spam = app.chatFlags.spamThreads + app.chatFlags.hiddenThreads
                val unread = app.conversationsDB.getUnreadConversations().count { it.threadId !in spam }
                // only wake the watch when the number really changed (saves the watch's battery)
                if (unread == lastSent) return@ensureBackgroundThread
                val request = PutDataMapRequest.create(PATH_STATE).apply {
                    dataMap.putInt(KEY_UNREAD, unread)
                    dataMap.putLong(KEY_STAMP, System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(app).putDataItem(request).addOnSuccessListener { lastSent = unread }
            } catch (_: Throwable) {
                // no watch, or no Wear OS support on this phone: nothing to tell
            }
        }
    }
}
