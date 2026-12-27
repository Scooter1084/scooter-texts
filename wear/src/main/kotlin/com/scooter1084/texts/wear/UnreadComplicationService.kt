package com.scooter1084.texts.wear

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/** The watch face shortcut: shows how many chats have new texts. A tap opens the watch app. */
class UnreadComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        if (type == ComplicationType.SHORT_TEXT) build(PREVIEW_COUNT) else null

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        if (request.complicationType == ComplicationType.SHORT_TEXT) build(WatchState.unread(this)) else null

    private fun build(unread: Int): ComplicationData {
        val description = if (unread == 0) {
            getString(R.string.no_new_texts)
        } else {
            resources.getQuantityString(R.plurals.unread_chats, unread, unread)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return ShortTextComplicationData.Builder(
            PlainComplicationText.Builder(unread.toString()).build(),
            PlainComplicationText.Builder(description).build(),
        )
            .setMonochromaticImage(
                MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_scooter_chat)).build()
            )
            .setTapAction(open)
            .build()
    }

    companion object {
        private const val PREVIEW_COUNT = 3
    }
}
