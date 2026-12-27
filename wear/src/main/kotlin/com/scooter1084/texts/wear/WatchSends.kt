package com.scooter1084.texts.wear

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject

/** Keeps the watch app going while a text waits its Undo time or goes out, after the app was left. It does nothing itself. */
class SendKeeper : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY
}

/**
 * The texts tapped Send on this watch that haven't been answered by the phone yet: waiting their Undo time, or on
 * their way. They belong to the app, not to its screen, so leaving the app, lowering the wrist or opening the app
 * again from a card neither stops nor loses one. While there is one, the watch stays awake for it. Each is also noted
 * down: if the watch closes the app part-way, a card says so the next time the app runs. Nothing is ever sent late.
 */
object WatchSends {
    private const val PREFS = "watch_sends"
    private const val KEY_TITLE = "title"
    private const val KEY_THREAD = "thread"
    private const val KEY_TEXT = "text"

    /** Longer than any send can take after its Undo time (the phone gets 15 seconds to answer). */
    private const val AWAKE_MILLIS = 30_000L
    private const val MILLIS = 1000L

    /** Where the waiting and sending runs: it isn't stopped when a screen goes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    data class Going(val thread: Long, val text: String)

    /** By request id. The screens read it, so a chat's draft box doesn't show words already on their way. */
    private var going by mutableStateOf(mapOf<String, Going>())
    private var awake: PowerManager.WakeLock? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isGoing(thread: Long) = thread > 0 && going.values.any { it.thread == thread }

    /** Whether exactly these words are on their way to this chat. */
    fun isGoing(thread: Long, text: String) = going.values.any { it.thread == thread && it.text == text.trim() }

    /** Send was tapped. Call on the main thread, while the app is on screen. */
    fun begin(context: Context, id: String, thread: Long, title: String, text: String, undoSeconds: Int) {
        val app = context.applicationContext
        val note = JSONObject().put(KEY_THREAD, thread).put(KEY_TITLE, title).put(KEY_TEXT, text)
        synchronized(this) {
            going = going + (id to Going(thread, text))
            // written straight away: it's there even if the app is closed the next moment
            prefs(app).edit().putString(id, note.toString()).commit()
        }
        try {
            awake?.takeIf { it.isHeld }?.release()
            awake = app.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScooterTexts:send")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(undoSeconds * MILLIS + AWAKE_MILLIS)
                }
            app.startService(Intent(app, SendKeeper::class.java))
        } catch (_: RuntimeException) {
            // it still goes as long as the watch lets the app run
        }
    }

    /** It went, was undone, or the user was told it may not have gone. */
    fun end(context: Context, id: String) {
        val app = context.applicationContext
        synchronized(this) {
            going = going - id
            prefs(app).edit().remove(id).commit()
            if (going.isNotEmpty()) return
        }
        try {
            awake?.takeIf { it.isHeld }?.release()
            awake = null
            app.stopService(Intent(app, SendKeeper::class.java))
        } catch (_: RuntimeException) {
            // it lets go by itself
        }
    }

    /** Texts the watch closed the app on before the phone answered: a card for each, never sent again by itself. */
    fun tellLeftovers(context: Context) {
        val app = context.applicationContext
        val left = synchronized(this) {
            prefs(app).all.filterKeys { it !in going }.also { found ->
                if (found.isNotEmpty()) prefs(app).edit().apply { found.keys.forEach { remove(it) } }.commit()
            }
        }
        left.values.forEach { value ->
            try {
                val note = JSONObject(value as String)
                tellNotSure(app, note.optLong(KEY_THREAD), note.optString(KEY_TITLE), note.optString(KEY_TEXT))
            } catch (_: Exception) {
                // nothing to tell
            }
        }
    }

    /** A card with the words, so they aren't lost: the phone never said this text went. */
    fun tellNotSure(context: Context, thread: Long, title: String, text: String) {
        val card = JSONObject().put("thread", thread).put("title", title)
        TextNotifications.showNotSent(context, card, context.getString(R.string.not_sure_sent_words, text))
    }
}
