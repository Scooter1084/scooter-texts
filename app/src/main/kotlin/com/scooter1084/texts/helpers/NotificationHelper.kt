package com.scooter1084.texts.helpers

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import androidx.core.app.RemoteInput
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.ThreadActivity
import com.scooter1084.texts.activities.PopupChatActivity
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.receivers.CopyCodeReceiver
import com.scooter1084.texts.receivers.DeleteSmsReceiver
import com.scooter1084.texts.receivers.DirectReplyReceiver
import com.scooter1084.texts.receivers.MarkAsReadReceiver
import com.scooter1084.texts.activities.RemindPickerActivity

class NotificationHelper(private val context: Context) {

    private val notificationManager = context.notificationManager
    private val soundUri get() = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    private val user = Person.Builder()
        .setName(context.getString(R.string.me))
        .build()

    @SuppressLint("NewApi")
    fun showMessageNotification(
        messageId: Long,
        isMms: Boolean,
        address: String,
        body: String,
        threadId: Long,
        bitmap: Bitmap?,
        sender: String?,
        alertOnlyOnce: Boolean = false,
        fullNow: Boolean = false,
    ) {
        // "When a text pops up, show": the pop-up banner shows only that much; a few seconds later,
        // once the banner is gone, the notification quietly shows the whole text in the pull-down
        val shows = if (fullNow) LOCK_SCREEN_SENDER_MESSAGE else context.config.lockScreenVisibilitySetting
        val flags = ChatFlags(context)
        // a muted chat still gets its texts, just without a notification
        if (flags.isMuted(threadId)) {
            UnreadWidget.update(context)
            return
        }
        // a hidden chat's notification never says who it is from
        val isHidden = flags.isHidden(threadId)
        @Suppress("NAME_SHADOWING")
        val sender = if (isHidden) context.getString(R.string.hidden_chat_sender) else Nicknames(context).get(address) ?: sender
        @Suppress("NAME_SHADOWING")
        val bitmap = if (isHidden) null else bitmap
        // a chat with its own sound uses its own channel
        val ownChannel = PersonSounds(context).channelFor(threadId)
        val hasCustomNotifications =
            ownChannel != null || context.config.customNotifications.contains(threadId.toString())
        val notificationChannelId =
            ownChannel ?: if (hasCustomNotifications) threadId.toString() else PersonSounds.defaultChannel(context)
        if (!hasCustomNotifications) {
            createChannel(notificationChannelId, context.getString(R.string.channel_received_sms))
        }

        val notificationId = threadId.hashCode()
        // tapping the notification opens the chat in a pop-up window, unless that is switched off
        val chatScreen = if (context.config.openTextsInPopup) PopupChatActivity::class.java else ThreadActivity::class.java
        val contentIntent = Intent(context, chatScreen).apply {
            putExtra(THREAD_ID, threadId)
        }
        val contentPendingIntent =
            PendingIntent.getActivity(
                context,
                notificationId,
                contentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )

        val markAsReadIntent = Intent(context, MarkAsReadReceiver::class.java).apply {
            action = MARK_AS_READ
            putExtra(THREAD_ID, threadId)
        }
        val markAsReadPendingIntent =
            PendingIntent.getBroadcast(
                context,
                notificationId,
                markAsReadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        val deleteSmsIntent = Intent(context, DeleteSmsReceiver::class.java).apply {
            putExtra(THREAD_ID, threadId)
            putExtra(MESSAGE_ID, messageId)
            putExtra(IS_MMS, isMms)
        }
        val deleteSmsPendingIntent =
            PendingIntent.getBroadcast(
                context,
                notificationId,
                deleteSmsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        var replyAction: NotificationCompat.Action? = null
        val isNoReplySms = isShortCodeWithLetters(address)
        if (!isNoReplySms) {
            val replyLabel = context.getString(R.string.reply)
            val remoteInput = RemoteInput.Builder(REPLY)
                .setLabel(replyLabel)
                .build()

            val replyIntent = Intent(context, DirectReplyReceiver::class.java).apply {
                putExtra(THREAD_ID, threadId)
                putExtra(THREAD_NUMBER, address)
            }

            val replyPendingIntent =
                PendingIntent.getBroadcast(
                    context.applicationContext,
                    notificationId,
                    replyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
            replyAction = NotificationCompat.Action.Builder(
                R.drawable.ic_send_vector,
                replyLabel,
                replyPendingIntent
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(false)
                .build()
        }

        // this chat's own notification look: status bar icon, round picture, photo previews
        val notificationLooks = NotificationLooks(context)
        val notificationLook = notificationLooks.resolve(threadId)
        val statusBarIcon = notificationLooks.statusBarIcon(notificationLook, threadId, sender ?: address)
        // a locked chat never shows its text; "hide on lock screen" hides it while the phone is locked
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val hideText = flags.isLocked(threadId) ||
            (notificationLook.hideOnLockScreen == true && keyguard.isKeyguardLocked)
        val shownBody = if (hideText) context.getString(R.string.new_message) else body
        val photosAllowed = isMms && !isHidden && notificationLook.photoPreviews != false && !hideText
        // the picture itself, shown full width in the notification (and on the watch)
        val bigPicture = if (photosAllowed) NotificationPictures.find(context, messageId) else null
        // with the picture shown big, the round icon is the person again, not a tiny copy of the picture
        val showPhoto = photosAllowed && bitmap != null && bigPicture == null
        // the chat's picture is made once and used for both the icon and the person
        val chatPicture = if (isHidden) null else notificationLooks.roundPicture(notificationLook, threadId)
        val largeIcon = (if (showPhoto) bitmap else null)
            ?: chatPicture
            ?: (if (isMms) null else bitmap)
            ?: if (sender != null) {
                SimpleContactsHelper(context).getContactLetterIcon(sender)
            } else {
                null
            }
        val builder = NotificationCompat.Builder(context, notificationChannelId).apply {
            setAllowSystemGeneratedContextualActions(false)
            // "Hide text on lock screen": if the phone is unlocked now, the text is shown, so this
            // notification must not appear on the lock screen at all once the phone locks.
            if (notificationLook.hideOnLockScreen == true && !hideText) {
                setVisibility(NotificationCompat.VISIBILITY_SECRET)
            } else if (fullNow && context.config.lockScreenVisibilitySetting != LOCK_SCREEN_SENDER_MESSAGE) {
                // the whole text is for the pull-down of an unlocked phone; the lock screen keeps
                // showing only what was picked ("Who only" or just "New message")
                setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                setPublicVersion(
                    NotificationCompat.Builder(context, notificationChannelId)
                        .setSmallIcon(R.drawable.ic_messenger)
                        .setColor(context.getProperPrimaryColor())
                        .setContentTitle(
                            if (context.config.lockScreenVisibilitySetting == LOCK_SCREEN_SENDER && !isHidden) sender ?: address
                            else context.getString(R.string.new_message)
                        )
                        .setContentText(context.getString(R.string.new_message))
                        .build()
                )
            }
            when (shows) {
                LOCK_SCREEN_NOTHING -> {
                    setContentTitle(context.getString(R.string.new_message))
                    setLargeIcon(null as Bitmap?)
                }

                LOCK_SCREEN_SENDER_MESSAGE -> {
                    setLargeIcon(largeIcon)
                    setStyle(getMessagesStyle(if (isHidden) "" else address, shownBody, notificationId, sender, chatPicture, bigPicture))
                }

                LOCK_SCREEN_SENDER -> {
                    setContentTitle(if (isHidden) context.getString(R.string.hidden_chat_sender) else sender ?: address)
                    setLargeIcon(largeIcon)
                    setContentText(context.getString(R.string.new_message))
                }
            }

            color = context.getProperPrimaryColor()
            if (statusBarIcon != null && !isHidden) setSmallIcon(statusBarIcon) else setSmallIcon(R.drawable.ic_messenger)
            setContentIntent(contentPendingIntent)
            priority = NotificationCompat.PRIORITY_MAX
            setDefaults(Notification.DEFAULT_LIGHTS)
            setCategory(Notification.CATEGORY_MESSAGE)
            setAutoCancel(true)
            setOnlyAlertOnce(alertOnlyOnce)
            setSound(soundUri, AudioManager.STREAM_NOTIFICATION)
        }

        builder.setChannelId(notificationChannelId)
        // every button, kept so the watch can be given the same ones (see below)
        val shownActions = mutableListOf<NotificationCompat.Action>()
        // the first button: copy a sign-in code when there is one, otherwise "remind me" (picks when)
        val code = VerificationCodes.find(if (hideText) "" else body)
        if (code == null && !isNoReplySms) {
            val laterIntent = RemindPickerActivity.intent(context, threadId, sender ?: address, if (hideText) "" else body)
            val laterPendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                laterIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                NotificationCompat.Action(org.fossify.commons.R.drawable.ic_clock_vector, context.getString(R.string.remind_me_short), laterPendingIntent)
                    .also { shownActions += it }
            )
        }
        // a sign-in code gets its own button, so it can be pasted without opening the text
        code?.let { code ->
            val copyIntent = Intent(context, CopyCodeReceiver::class.java).putExtra(CopyCodeReceiver.CODE, code)
            val copyPendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId,
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val label = if (shows == LOCK_SCREEN_SENDER_MESSAGE) {
                context.getString(R.string.copy_code_with_number, code)
            } else {
                context.getString(R.string.copy_code)
            }
            builder.addAction(NotificationCompat.Action(org.fossify.commons.R.drawable.ic_copy_vector, label, copyPendingIntent).also { shownActions += it })
        }

        builder.addAction(
            NotificationCompat.Action(
                org.fossify.commons.R.drawable.ic_check_vector,
                context.getString(R.string.mark_as_read),
                markAsReadPendingIntent
            ).also { shownActions += it }
        )

        if (replyAction != null) {
            builder.addAction(replyAction)
            shownActions += replyAction
        }

        if (isNoReplySms) {
            builder.addAction(
                NotificationCompat.Action(
                    org.fossify.commons.R.drawable.ic_delete_vector,
                    context.getString(org.fossify.commons.R.string.delete),
                    deleteSmsPendingIntent
                ).also { shownActions += it }
            ).setChannelId(notificationChannelId)
        }

        // On the watch, a picture or video text also gets "See picture" / "Play video", which opens
        // it in the watch app. Buttons given to the watch replace the phone's there, so the phone's
        // come along too. The phone itself never shows this button.
        if (isMms && photosAllowed) {
            val kind = com.scooter1084.texts.watch.WatchMedia.kindOfMms(context, messageId)
            com.scooter1084.texts.watch.WatchMediaReceiver.action(context, notificationId, threadId, messageId, kind)?.let { watchAction ->
                builder.extend(NotificationCompat.WearableExtender().addAction(watchAction).addActions(shownActions))
            }
        }

        UnreadWidget.update(context)
        if (shows != LOCK_SCREEN_SENDER_MESSAGE) {
            // the private banner: no conversation shortcut, which would show the name and picture
            // keep this text with the earlier ones, so a second text during the banner doesn't push it out
            val earlier = getOldMessages(notificationId)
            val who = (if (isHidden) context.getString(R.string.hidden_chat_sender) else sender)?.let {
                Person.Builder().setName(it).setKey(address).build()
            }
            history[notificationId] = earlier + NotificationCompat.MessagingStyle.Message(shownBody, System.currentTimeMillis(), who)
            // the private version stays on the phone; the watch gets the whole text a few seconds
            // later, when the full version replaces it (and buzzes there then)
            builder.setLocalOnly(true)
            notificationManager.notify(notificationId, builder.build())
            // Android wakes the app for this even if it was paused or closed meanwhile
            FullTextJob.schedule(context, BANNER_MILLIS, messageId, isMms, address, body, threadId, sender)
            return
        }
        // a hidden chat gets no conversation shortcut, because that would show its name
        if (isHidden) {
            notificationManager.notify(notificationId, builder.build())
            return
        }

        // a shortcut made before the chat was loaded may be named with the chat's inner number: make it again
        var shortcut = context.shortcutHelper.getShortcut(threadId)
            ?.takeUnless { it.shortLabel.toString() == threadId.toString() }
        if (shortcut == null) {
            ensureBackgroundThread {
                shortcut = context.shortcutHelper.createOrUpdateShortcut(threadId)
                builder.setShortcutInfo(shortcut)
                notificationManager.notify(notificationId, builder.build())
                context.shortcutHelper.reportReceiveMessageUsage(threadId)
            }
        } else {
            builder.setShortcutInfo(shortcut)
            notificationManager.notify(notificationId, builder.build())
            ensureBackgroundThread {
                context.shortcutHelper.reportReceiveMessageUsage(threadId)
            }
        }
    }

    @SuppressLint("NewApi")
    fun showSendingFailedNotification(recipientName: String, threadId: Long) {
        val hasCustomNotifications =
            context.config.customNotifications.contains(threadId.toString())
        val notificationChannelId =
            if (hasCustomNotifications) threadId.toString() else NOTIFICATION_CHANNEL_ID
        if (!hasCustomNotifications) {
            createChannel(notificationChannelId, context.getString(R.string.message_not_sent_short))
        }

        val notificationId = generateRandomId().hashCode()
        val intent = Intent(context, ThreadActivity::class.java).apply {
            putExtra(THREAD_ID, threadId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val summaryText =
            String.format(context.getString(R.string.message_sending_error), recipientName)
        val largeIcon = SimpleContactsHelper(context).getContactLetterIcon(recipientName)
        val builder = NotificationCompat.Builder(context, notificationChannelId)
            .setContentTitle(context.getString(R.string.message_not_sent_short))
            .setContentText(summaryText)
            .setColor(context.getProperPrimaryColor())
            .setSmallIcon(R.drawable.ic_messenger)
            .setLargeIcon(largeIcon)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summaryText))
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setDefaults(Notification.DEFAULT_LIGHTS)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setChannelId(notificationChannelId)

        notificationManager.notify(notificationId, builder.build())
    }

    private fun createChannel(id: String, name: String) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_NOTIFICATION)
            .build()

        val importance = IMPORTANCE_HIGH
        NotificationChannel(id, name, importance).apply {
            setBypassDnd(false)
            enableLights(true)
            setSound(soundUri, audioAttributes)
            // the normal buzz for every chat, picked in Settings
            val pattern = if (id == NOTIFICATION_CHANNEL_ID || id.startsWith(PersonSounds.DEFAULT_PREFIX)) {
                PersonSounds.patternFor(context.config.defaultBuzz)
            } else {
                longArrayOf()
            }
            if (pattern == null) {
                enableVibration(false)
            } else {
                enableVibration(true)
                if (pattern.isNotEmpty()) vibrationPattern = pattern
            }
            notificationManager.createNotificationChannel(this)
        }
    }

    private fun getMessagesStyle(
        address: String,
        body: String,
        notificationId: Int,
        name: String?,
        picture: Bitmap? = null,
        bigPicture: android.net.Uri? = null,
    ): NotificationCompat.MessagingStyle {
        val sender = if (name != null) {
            Person.Builder()
                .setName(name)
                .setKey(address)
                .apply { if (picture != null) setIcon(IconCompat.createWithBitmap(picture)) }
                .build()
        } else {
            null
        }

        return NotificationCompat.MessagingStyle(user).also { style ->
            val old = getOldMessages(notificationId)
            // after a private banner the newest text is already in the kept list: don't show it twice
            val earlier = if (old.lastOrNull()?.text?.toString() == body) old.dropLast(1) else old
            earlier.forEach {
                style.addMessage(it)
            }
            // a picture text with no words still says something if the picture can't be shown
            val words = if (bigPicture != null && body.isBlank()) context.getString(R.string.picture_text_words) else body
            val newMessage =
                NotificationCompat.MessagingStyle.Message(words, System.currentTimeMillis(), sender)
            if (bigPicture != null) newMessage.setData("image/jpeg", bigPicture)
            style.addMessage(newMessage)
        }
    }

    private fun getOldMessages(notificationId: Int): List<NotificationCompat.MessagingStyle.Message> {
        val currentNotification =
            notificationManager.activeNotifications.find { it.id == notificationId }
        val shown = if (currentNotification != null) {
            val activeStyle =
                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(
                    currentNotification.notification
                )
            activeStyle?.messages.orEmpty()
        } else {
            emptyList()
        }
        // while a private banner was showing, the earlier texts were kept aside
        return shown.ifEmpty { if (currentNotification != null) history.remove(notificationId).orEmpty() else emptyList() }
    }

    companion object {
        /** How long the private pop-up banner shows before the pull-down gets the whole text. */
        private const val BANNER_MILLIS = 6_000L
        private val history = java.util.concurrent.ConcurrentHashMap<Int, List<NotificationCompat.MessagingStyle.Message>>()
    }
}

