package com.scooter1084.texts.helpers

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.scooter1084.texts.extensions.messagesDB
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Photos, videos and files of a text that has to outlast the chat screen: a text still waiting its Undo time,
 * a scheduled text, or a draft. A photo picked from the gallery can only be read while the chat that picked it is
 * open, so each one is copied into the app's own storage, and the copy is what gets sent or put back in the
 * message box. Once nothing uses a copy any more (the text went, or was deleted), [letGo] or [tidy] takes it away.
 */
object KeptFiles {
    private const val DIR = "kept"
    private const val TIDY_AFTER_MILLIS = 2 * 24 * 60 * 60 * 1000L

    /** One attachment: where it is now, what it is, and where it was first picked from. */
    data class Kept(val uri: String, val mimetype: String, val filename: String, val source: String = uri)

    private fun authority(context: Context) = "${context.packageName}.provider"

    fun isKept(context: Context, uri: String): Boolean {
        val parsed = Uri.parse(uri)
        return parsed.authority == authority(context) && parsed.pathSegments.firstOrNull() == "kept_files"
    }

    /** Copies each one that isn't a copy already. One that can't be read stays as it was. Not on the screen's thread. */
    fun keep(context: Context, items: List<Kept>): List<Kept> = items.map { item ->
        if (isKept(context, item.uri)) return@map item
        try {
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            // the name comes from whoever made the file: only plain letters and digits of it are used
            val fromName = item.filename.substringAfterLast('.', "")
                .filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
                .takeIf { it.length in 1..5 }
            val ext = fromName ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(item.mimetype) ?: "bin"
            val file = File(dir, "${UUID.randomUUID()}.$ext")
            val input = context.contentResolver.openInputStream(Uri.parse(item.uri)) ?: return@map item
            input.use { from -> file.outputStream().use { from.copyTo(it) } }
            item.copy(uri = FileProvider.getUriForFile(context, authority(context), file).toString())
        } catch (_: Exception) {
            item
        }
    }

    fun toJson(items: List<Kept>): JSONArray = JSONArray().apply {
        items.forEach {
            put(JSONObject().put("uri", it.uri).put("mime", it.mimetype).put("name", it.filename).put("source", it.source))
        }
    }

    fun fromJson(array: JSONArray?): List<Kept> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val uri = o.optString("uri").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Kept(uri, o.optString("mime"), o.optString("name"), o.optString("source").ifEmpty { uri })
        }
    }

    /**
     * Takes away copies nothing needs any more: a couple of days old and not in a draft, a waiting text or a
     * scheduled text (which can be weeks away). If any of those can't be read, nothing is taken away.
     */
    fun tidy(context: Context) {
        try {
            val inUse = inUse(context)
            val cutoff = System.currentTimeMillis() - TIDY_AFTER_MILLIS
            File(context.filesDir, DIR).listFiles()?.forEach { file ->
                if (file.name !in inUse && file.lastModified() < cutoff) file.delete()
            }
        } catch (_: Exception) {
            // tried again next time
        }
    }

    /**
     * A scheduled text went or was deleted in the chat: its copies are taken away now, unless something still uses
     * them (a draft, a waiting text, another scheduled text, or [stillShown]: what is in the chat's message box, as
     * while the text is being changed). Call it inside [DraftFiles.later], so a draft save asked for before it is
     * written first. Only copies of this app's own are taken away; a problem leaves them for [tidy].
     */
    fun letGo(context: Context, uris: Collection<String>, stillShown: Collection<String>) {
        try {
            val names = uris.filter { isKept(context, it) }.mapNotNull { Uri.parse(it).lastPathSegment }
            if (names.isEmpty()) return
            val inUse = inUse(context) + stillShown.mapNotNull { Uri.parse(it).lastPathSegment }
            val dir = File(context.filesDir, DIR)
            names.filter { it !in inUse && isPlainName(it) }.forEach { File(dir, it).delete() }
        } catch (_: Exception) {
            // left for tidy
        }
    }

    /**
     * The names of the copies a draft, a waiting text or a scheduled text (which can be weeks away) still uses.
     * Throws if any of those can't be read.
     */
    private fun inUse(context: Context): Set<String> {
        val scheduled = context.messagesDB.getAllScheduledMessages()
            .flatMap { it.attachment?.attachments.orEmpty() }
            .map { it.uriString }
        return (DraftFiles.allUris(context) + ChatSends.allUris(context) + scheduled)
            .mapNotNull { Uri.parse(it).lastPathSegment }.toSet()
    }

    /** A name as [keep] makes it (letters, digits, dashes and dots, not starting with a dot): only ever a file in the copies' folder. */
    private fun isPlainName(name: String): Boolean =
        name.isNotEmpty() && !name.startsWith(".") && name.all { it.isLetterOrDigit() || it == '-' || it == '.' }
}

/**
 * The photos, videos and files left in a chat's message box, kept with its draft (the words are in the drafts
 * list as before), so coming back to the chat brings them back too.
 */
object DraftFiles {
    private const val PREFS = "draft_files"
    private const val KEY = "thread_"
    private const val NOW_WAIT_SECONDS = 20L

    @Volatile
    private var queueThread: Thread? = null

    /**
     * Every change to a chat's draft (its words and its files) is made here, one at a time, in the order asked for.
     * A slow copy of a photo can never land after a newer save (which would bring back photos already sent).
     */
    private val queue = Executors.newSingleThreadExecutor { task -> Thread(task, "scooter-drafts").also { queueThread = it } }

    /** Runs [block] after every draft change asked for before it, off the screen's thread. A problem in it is ignored. */
    fun later(block: () -> Unit) {
        try {
            queue.execute {
                try {
                    block()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
            // the queue is never shut down
        }
    }

    /**
     * Like [later], but waits until it is done (at most [NOW_WAIT_SECONDS]), for a caller that must know the draft
     * is kept before going on. Never from the screen's thread. True when it finished in that time.
     */
    fun now(block: () -> Unit): Boolean {
        if (Thread.currentThread() === queueThread) {
            try {
                block()
            } catch (_: Throwable) {
            }
            return true
        }
        val done = CountDownLatch(1)
        later {
            try {
                block()
            } finally {
                done.countDown()
            }
        }
        return try {
            done.await(NOW_WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            false
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context, threadId: Long): List<KeptFiles.Kept> = try {
        KeptFiles.fromJson(prefs(context).getString(KEY + threadId, null)?.let { JSONArray(it) })
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * What is in the box now; an empty list clears it. Each new one is copied. Call it inside [later] or [now],
     * so saves can't overtake each other.
     */
    fun save(context: Context, threadId: Long, items: List<KeptFiles.Kept>) {
        if (items.isEmpty()) {
            if (prefs(context).contains(KEY + threadId)) prefs(context).edit().remove(KEY + threadId).commit()
            return
        }
        // the same photo saved again (the chat paused twice) uses the copy made the first time
        val before = load(context, threadId)
        val reused = items.map { item -> before.firstOrNull { it.source == item.source || it.uri == item.uri } ?: item }
        val kept = KeptFiles.keep(context, reused)
        prefs(context).edit().putString(KEY + threadId, KeptFiles.toJson(kept).toString()).commit()
    }

    /** Adds to what is already kept for this chat (a text that couldn't go is put back with its photos). */
    fun add(context: Context, threadId: Long, items: List<KeptFiles.Kept>) {
        if (items.isEmpty()) return
        val before = load(context, threadId)
        val extra = items.filter { item -> before.none { it.uri == item.uri || it.source == item.source } }
        save(context, threadId, before + extra)
    }

    fun clear(context: Context, threadId: Long) = save(context, threadId, emptyList())

    /** Chats with photos or files waiting in their draft. */
    fun threads(context: Context): Set<Long> =
        prefs(context).all.keys.mapNotNull { it.removePrefix(KEY).toLongOrNull() }.toSet()

    fun allUris(context: Context): List<String> =
        threads(context).flatMap { load(context, it) }.map { it.uri }
}
