package com.scooter1084.texts.receivers

import android.content.Context
import android.net.Uri
import com.bumptech.glide.Glide
import com.klinker.android.send_message.MmsReceivedReceiver
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getMMS
import com.scooter1084.texts.extensions.getLatestMMS
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.shouldUnarchive
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.showReceivedMessageNotification
import com.scooter1084.texts.helpers.AutoReply
import com.scooter1084.texts.extensions.updateConversationArchivedStatus
import com.scooter1084.texts.helpers.ReceiverUtils.isMessageFilteredOut
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.models.Message

/** How big the notification's copy of a received picture is, at most, on its longest side. */
private const val NOTIFICATION_PICTURE_PX = 1080

class MmsReceiver : MmsReceivedReceiver() {

    override fun isAddressBlocked(context: Context, address: String): Boolean {
        if (context.isNumberBlocked(address)) return true
        if (context.baseConfig.blockUnknownNumbers) {
            val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            val result = SimpleContactsHelper(context).existsSync(address, privateCursor)
            return result == ContactLookupResult.NotFound
        }

        return false
    }

    override fun isContentBlocked(context: Context, content: String): Boolean {
        return isMessageFilteredOut(context, content)
    }

    override fun onMessageReceived(context: Context, messageUri: Uri?) {
        val mms = if (messageUri != null) {
            context.getMMS(messageUri)
        } else {
            context.getLatestMMS()
        } ?: return

        val address = mms.getSender()?.phoneNumbers?.firstOrNull()?.normalizedNumber ?: mms.senderPhoneNumber
        val size = context.resources.getDimension(R.dimen.notification_large_icon_size).toInt()
        ensureBackgroundThread {
            handleMmsMessage(context, mms, size, address)
        }
    }

    override fun onError(context: Context, error: String) {
        context.showErrorToast(context.getString(R.string.couldnt_download_mms))
    }

    private fun handleMmsMessage(
        context: Context,
        mms: Message,
        size: Int,
        address: String
    ) {
        val glideBitmap = try {
            Glide.with(context)
                .asBitmap()
                .load(mms.attachment!!.attachments.first().getUri())
                .centerCrop()
                .into(size, size)
                .get()
        } catch (e: Exception) {
            null
        }
        // the first picture (or a still from the first video), screen-sized and uncut, so the notification
        // can show it small and, opened up, big (and the watch too). Glide takes the still from a video.
        try {
            val shown = mms.attachment?.attachments?.firstOrNull {
                it.mimetype.startsWith("image/") || it.mimetype.startsWith("video/")
            }
            if (shown != null) {
                val big = Glide.with(context)
                    .asBitmap()
                    .load(shown.getUri())
                    .fitCenter()
                    .into(NOTIFICATION_PICTURE_PX, NOTIFICATION_PICTURE_PX)
                    .get()
                com.scooter1084.texts.helpers.NotificationPictures.save(
                    context, mms.id, big, isVideo = shown.mimetype.startsWith("video/")
                )
            }
        } catch (_: Exception) {
        }

        val senderName = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
            context.getNameFromAddress(address, it)
        }

        if (!context.chatFlags.isSpam(mms.threadId) && mms.participants.size == 1) {
            // a picture text from one person; group chats never get the automatic reply
            AutoReply(context).replyIfNeeded(address, mms.threadId, null)
        }
        if (!context.chatFlags.isSpam(mms.threadId)) context.showReceivedMessageNotification(
            messageId = mms.id,
            isMms = true,
            address = address,
            senderName = senderName,
            body = mms.body,
            threadId = mms.threadId,
            bitmap = glideBitmap
        )

        val conversation = context.getConversations(mms.threadId).firstOrNull() ?: return
        runCatching { context.insertOrUpdateConversation(conversation) }
        if (context.shouldUnarchive()) {
            context.updateConversationArchivedStatus(mms.threadId, false)
        }
        refreshMessages()
        refreshConversations()
        com.scooter1084.texts.watch.WatchLink.unreadChanged(context)
    }
}
