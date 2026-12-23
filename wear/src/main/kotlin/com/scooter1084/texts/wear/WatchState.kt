package com.scooter1084.texts.wear

import android.content.ComponentName
import android.content.Context
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

/** What the watch remembers between visits: how many chats have unread texts, and the phone's Undo time. */
object WatchState {
    private const val PREFS = "watch_state"
    private const val KEY_UNREAD = "unread"
    private const val KEY_UNDO = "undo_seconds"

    /** The phone's Undo time as last heard (0 is Off), or [unknown] when the phone hasn't said yet. */
    fun undoSeconds(context: Context, unknown: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_UNDO, unknown)

    fun setUndoSeconds(context: Context, seconds: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_UNDO, seconds).apply()

    fun unread(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_UNREAD, 0)

    /** Saves the count and redraws the tile and the watch face shortcut. */
    fun setUnread(context: Context, unread: Int) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_UNREAD, -1) == unread) return
        prefs.edit().putInt(KEY_UNREAD, unread).apply()
        try {
            TileService.getUpdater(app).requestUpdate(UnreadTileService::class.java)
            ComplicationDataSourceUpdateRequester
                .create(app, ComponentName(app, UnreadComplicationService::class.java))
                .requestUpdateAll()
        } catch (_: Exception) {
            // nothing is showing the count right now
        }
    }
}
