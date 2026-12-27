package com.scooter1084.texts.helpers

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.MainActivity
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.conversationsDB

/**
 * Home-screen widget: the chats with unread texts, newest first. It shows names only, never the
 * text itself, and leaves out spam and hidden chats. Tapping a name opens that chat.
 */
class UnreadWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    companion object {
        private val ROWS = intArrayOf(R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3, R.id.widget_row_4)
        private const val REQUEST_BASE = 950_000

        fun update(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = try {
                manager.getAppWidgetIds(ComponentName(app, UnreadWidget::class.java))
            } catch (_: Exception) {
                return
            }
            if (ids.isEmpty()) return
            ensureBackgroundThread {
                try {
                    val skip = app.chatFlags.spamThreads + app.chatFlags.hiddenThreads
                    val unread = app.conversationsDB.getUnreadConversations()
                        .filterNot { it.threadId in skip || it.isArchived }
                        .sortedByDescending { it.date }
                    val views = RemoteViews(app.packageName, R.layout.widget_unread)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    val openApp = PendingIntent.getActivity(app, REQUEST_BASE, Intent(app, MainActivity::class.java), flags)
                    views.setOnClickPendingIntent(R.id.widget_title, openApp)
                    views.setTextViewText(
                        R.id.widget_title,
                        if (unread.isEmpty()) app.getString(R.string.widget_all_read) else app.getString(R.string.widget_unread_count, unread.size)
                    )
                    ROWS.forEachIndexed { index, rowId ->
                        val chat = unread.getOrNull(index)
                        if (chat == null) {
                            views.setViewVisibility(rowId, View.GONE)
                        } else {
                            views.setViewVisibility(rowId, View.VISIBLE)
                            views.setTextViewText(rowId, chat.title)
                            val open = Intent(app, ThreadActivity::class.java)
                                .putExtra(THREAD_ID, chat.threadId)
                                .putExtra(THREAD_TITLE, chat.title)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            views.setOnClickPendingIntent(rowId, PendingIntent.getActivity(app, REQUEST_BASE + 1 + index, open, flags))
                        }
                    }
                    val more = unread.size - ROWS.size
                    views.setViewVisibility(R.id.widget_more, if (more > 0) View.VISIBLE else View.GONE)
                    if (more > 0) views.setTextViewText(R.id.widget_more, app.getString(R.string.widget_more, more))
                    views.setOnClickPendingIntent(R.id.widget_more, openApp)
                    manager.updateAppWidget(ids, views)
                } catch (_: Exception) {
                    // the widget just keeps what it showed before
                }
            }
        }
    }
}
