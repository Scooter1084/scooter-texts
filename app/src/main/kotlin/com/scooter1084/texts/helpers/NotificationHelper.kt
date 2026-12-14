package com.scooter1084.texts.helpers

import android.annotation.SuppressLint
import android.widget.RemoteViews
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
        // "When a text pops up, show": only the pop-up banner is kept to that much (its own small layout);
        // the pull-down and the watch show the whole text straight away
        val bannerShows = context.config.lockScreenVisibilitySetting
        val privateBanner = !fullNow && bannerShows != LOCK_SCREEN_SENDER_MESSAGE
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
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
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
        // a locked chat is answered inside the app, behind its lock
        if (!isNoReplySms && !flags.isLocked(threadId)) {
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
        // a locked chat never shows its text; a hidden chat's words stay out of the pull-down too.
        // Otherwise the notification always has the whole text: the lock screen gets its own copy (below).
        val hideText = flags.isLocked(threadId) || (isHidden && privateBanner)
        // What the lock screen shows: what was picked in Settings, or less for a chat set to hide its text
        // there, a locked chat or a hidden chat. The pull-down of an unlocked phone shows the whole text.
        val lockShows = when {
            isHidden -> LOCK_SCREEN_NOTHING
            flags.isLocked(threadId) || notificationLook.hideOnLockScreen == true -> maxOf(bannerShows, LOCK_SCREEN_SENDER)
            else -> bannerShows
        }
        val shownBody = if (hideText) context.getString(R.string.new_message) else body
        val photosAllowed = isMms && !isHidden && notificationLook.photoPreviews != false && !hideText
        // the picture (or a still from the video): small on the right, full width when opened up (and on the watch)
        val bigPicture = if (photosAllowed) NotificationPictures.find(context, messageId) else null
        val bigIsVideo = bigPicture != null && NotificationPictures.isVideo(context, messageId)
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
            setLargeIcon(largeIcon)
            setStyle(getMessagesStyle(if (isHidden) "" else address, shownBody, notificationId, sender, chatPicture, bigPicture, bigIsVideo))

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
        if (privateBanner) {
            // the banner that pops up: "Who only" shows who, "Nothing" just "New message"
            val banner = RemoteViews(context.packageName, R.layout.notification_banner)
            val bannerWho = if (bannerShows == LOCK_SCREEN_SENDER && !isHidden) sender ?: address
            else context.getString(R.string.new_message)
            banner.setTextViewText(R.id.banner_title, bannerWho)
            banner.setTextViewText(R.id.banner_text, if (bannerShows == LOCK_SCREEN_SENDER) context.getString(R.string.new_message) else "")
            builder.setCustomHeadsUpContentView(banner)
        }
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
            builder.addAction(org.fossify.commons.R.drawable.ic_clock_vector, context.getString(R.string.remind_me_short), laterPendingIntent)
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
            // the private banner keeps the code to itself; the full notification may show it
            val label = if (!hideText && !privateBanner) {
                context.getString(R.string.copy_code_with_number, code)
            } else {
                context.getString(R.string.copy_code)
            }
            builder.addAction(org.fossify.commons.R.drawable.ic_copy_vector, label, copyPendingIntent)
        }

        // Reply comes before Mark as read
        if (replyAction != null) {
            builder.addAction(replyAction)
        }

        builder.addAction(
            org.fossify.commons.R.drawable.ic_check_vector,
            context.getString(R.string.mark_as_read),
            markAsReadPendingIntent
        )
        // On the watch: only Mark as read. Replies there go through the Scooter watch app, which shows
        // the text first with a Send button and an Undo wait (a bridged Reply would send at once).
        builder.extend(
            NotificationCompat.WearableExtender().addAction(
                NotificationCompat.Action.Builder(
                    org.fossify.commons.R.drawable.ic_check_vector,
                    context.getString(R.string.mark_as_read),
                    markAsReadPendingIntent
                ).build()
            )
        )
        // with the app lock on, texts stay off the watch (it can't ask for the lock)
        if (context.config.isAppPasswordProtectionOn) builder.setLocalOnly(true)

        if (isNoReplySms) {
            builder.addAction(
                org.fossify.commons.R.drawable.ic_delete_vector,
                context.getString(org.fossify.commons.R.string.delete),
                deleteSmsPendingIntent
            ).setChannelId(notificationChannelId)
        }

        setLockScreenCopy(builder, notificationChannelId, lockShows, sender ?: address)

        UnreadWidget.update(context)
        // a hidden chat gets no conversation shortcut, because that would show its name
        if (isHidden) {
            notificationManager.notify(notificationId, builder.build())
            endBannerSoon(notificationId, builder)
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
                endBannerSoon(notificationId, builder)
                context.shortcutHelper.reportReceiveMessageUsage(threadId)
            }
        } else {
            builder.setShortcutInfo(shortcut)
            notificationManager.notify(notificationId, builder.build())
            endBannerSoon(notificationId, builder)
            ensureBackgroundThread {
                context.shortcutHelper.reportReceiveMessageUsage(threadId)
            }
        }
    }

    /**
     * The same every time, locked or not: the lock screen shows only [lockShows] ("Who only": who and "New
     * message"; "Nothing": just "New message"), and once the phone is unlocked the pull-down shows the whole
     * text. Texts' channels are made "private on the lock screen", so Android always uses this copy there,
     * whatever the phone's own lock screen setting is; "Who and text" makes it a full copy.
     */
    private fun setLockScreenCopy(builder: NotificationCompat.Builder, channelId: String, lockShows: Int, who: String) {
        builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        builder.setPublicVersion(null)
        val copy = if (lockShows == LOCK_SCREEN_SENDER_MESSAGE) {
            builder.build()
        } else {
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_messenger)
                .setColor(context.getProperPrimaryColor())
                .setCategory(Notification.CATEGORY_MESSAGE)
                .apply {
                    if (lockShows == LOCK_SCREEN_SENDER) {
                        setContentTitle(who)
                        setContentText(context.getString(R.string.new_message))
                    } else {
                        setContentTitle(context.getString(R.string.new_message))
                    }
                }
                .build()
        }
        builder.setPublicVersion(copy)
    }

    /**
     * The pop-up banner stays about [BANNER_MILLIS], not Android's usual five seconds or so. Then the same
     * notification is posted again, quietly, in a group of its own: Android never pops a quiet group member
     * up, nor sounds or buzzes for it, so it takes the banner away. While Android still counts a text as
     * popped up, the pull-down can keep showing the banner's private layout ("Who only"), so this is also
     * what makes the whole text show there. The private layout is kept in the quiet copy, so even a phone
     * that left the banner up would never show the words in it.
     * A newer text in the chat, a reply, or the notification being read or swiped away in the meantime
     * leaves it alone.
     */
    private fun endBannerSoon(notificationId: Int, builder: NotificationCompat.Builder) {
        val token = Any()
        bannerTokens[notificationId] = token
        mainHandler.postDelayed({
            if (!bannerTokens.remove(notificationId, token)) return@postDelayed
            try {
                if (notificationManager.activeNotifications.none { it.id == notificationId }) return@postDelayed
                builder.setOnlyAlertOnce(true)
                builder.setGroup(QUIET_GROUP_PREFIX + notificationId)
                builder.setSilent(true)
                notificationManager.notify(notificationId, builder.build())
            } catch (_: Exception) {
                // the banner just stays its usual time; the text is still in the notification
            }
        }, BANNER_MILLIS)
    }

    /** The simplest notification for a text, used only when the full one couldn't be made. */
    fun showPlainMessageNotification(threadId: Long, sender: String, body: String) {
        val flags = ChatFlags(context)
        if (flags.isMuted(threadId)) return
        val channelId = PersonSounds.defaultChannel(context)
        createChannel(channelId, context.getString(R.string.channel_received_sms))
        val notificationId = threadId.hashCode()
        val open = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, ThreadActivity::class.java).putExtra(THREAD_ID, threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hideWords = flags.isLocked(threadId) || flags.isHidden(threadId)
        val who = if (flags.isHidden(threadId)) context.getString(R.string.hidden_chat_sender) else sender
        val words = if (hideWords) context.getString(R.string.new_message) else body
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(who)
            .setContentText(words)
            .setStyle(NotificationCompat.BigTextStyle().bigText(words))
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
        val lockShows = if (flags.isHidden(threadId)) LOCK_SCREEN_NOTHING else context.config.lockScreenVisibilitySetting
        setLockScreenCopy(builder, channelId, lockShows, who)
        notificationManager.notify(notificationId, builder.build())
    }

    @SuppressLint("NewApi")
    fun showSendingFailedNotification(recipientName: String, threadId: Long) {
        val hasCustomNotifications =
            context.config.customNotifications.contains(threadId.toString())
        val notificationChannelId =
            if (hasCustomNotifications) threadId.toString() else NOT_SENT_CHANNEL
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
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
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
            val isTexts = PersonSounds.isTextsChannel(id)
            val pattern = if (isTexts) {
                PersonSounds.patternFor(context.config.defaultBuzz)
            } else {
                longArrayOf()
            }
            // a text's words only go on the lock screen when "Who and text" is picked (see setLockScreenCopy)
            if (isTexts) lockscreenVisibility = Notification.VISIBILITY_PRIVATE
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
        bigIsVideo: Boolean = false,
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
            getOldMessages(notificationId).forEach {
                style.addMessage(it)
            }
            val now = System.currentTimeMillis()
            if (bigPicture != null) {
                // Android shows a picture message as just the picture (in a small box on the right, big
                // when the notification is opened up); its words only stand in when it can't be shown.
                // So words sent with it go first, as a text of their own, and a video says it is one.
                val words = when {
                    bigIsVideo && body.isBlank() -> context.getString(R.string.video_text_words)
                    bigIsVideo -> "🎥 $body"
                    else -> body
                }
                if (words.isNotBlank()) {
                    style.addMessage(NotificationCompat.MessagingStyle.Message(words, now, sender))
                }
                val standIn = context.getString(if (bigIsVideo) R.string.video_text_words else R.string.picture_text_words)
                style.addMessage(
                    NotificationCompat.MessagingStyle.Message(standIn, now, sender).setData("image/jpeg", bigPicture)
                )
            } else {
                style.addMessage(NotificationCompat.MessagingStyle.Message(body, now, sender))
            }
            remember(notificationId, style.messages)
        }
    }

    /**
     * He answered from the notification: his reply shows in it for a moment (Android expects this, and
     * otherwise keeps the old notification up), then it goes away. The next text in this chat shows it too.
     */
    fun showReplyThenClear(threadId: Long, reply: String) {
        val notificationId = threadId.hashCode()
        // the banner's quiet re-post must not bring back the notification without this reply
        bannerTokens.remove(notificationId)
        val mine = NotificationCompat.MessagingStyle.Message(reply, System.currentTimeMillis(), null as Person?)
        val earlier = getOldMessages(notificationId)
        remember(notificationId, earlier + mine)
        val active = notificationManager.activeNotifications.find { it.id == notificationId }
        if (active != null) {
            try {
                val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(active.notification)
                    ?: NotificationCompat.MessagingStyle(user)
                style.addMessage(mine)
                val updated = NotificationCompat.Builder(context, active.notification.channelId)
                    .setSmallIcon(R.drawable.ic_messenger)
                    .setColor(context.getProperPrimaryColor())
                    .setStyle(style)
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setVisibility(active.notification.visibility)
                    .setPublicVersion(active.notification.publicVersion)
                    .setContentIntent(active.notification.contentIntent)
                    .setAutoCancel(true)
                    .build()
                notificationManager.notify(notificationId, updated)
            } catch (_: Exception) {
                // the clear below still happens
            }
        }
        // a moment later it goes, once Android has taken the update
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            notificationManager.cancel(notificationId)
        }, REPLY_SHOWN_MILLIS)
    }

    /** He read the chat: the earlier texts are no longer carried into its next notification. */
    fun forgetChat(threadId: Long) {
        history.remove(threadId.hashCode())
        bannerTokens.remove(threadId.hashCode())
    }

    private fun remember(notificationId: Int, messages: List<NotificationCompat.MessagingStyle.Message>) {
        val cutoff = System.currentTimeMillis() - HISTORY_MAX_AGE_MILLIS
        history[notificationId] = messages.filter { it.timestamp >= cutoff }.takeLast(HISTORY_MAX_MESSAGES)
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
        // after a reply cleared the notification, the conversation so far is kept here
        val cutoff = System.currentTimeMillis() - HISTORY_MAX_AGE_MILLIS
        return shown.ifEmpty { history[notificationId].orEmpty().filter { it.timestamp >= cutoff } }
    }

    companion object {
        /** How long a text's pop-up banner stays before it is quietly taken away (the text stays in the pull-down). */
        private const val BANNER_MILLIS = 2_000L
        /** "Message not sent" notices (they used to share the texts' channel). */
        const val NOT_SENT_CHANNEL = "texts_not_sent"
        private const val QUIET_GROUP_PREFIX = "scooter_quiet_"
        /** The latest text waiting to have its banner taken away, per notification. */
        private val bannerTokens = java.util.concurrent.ConcurrentHashMap<Int, Any>()
        private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
        private const val REPLY_SHOWN_MILLIS = 1_500L
        private const val HISTORY_MAX_MESSAGES = 8
        private const val HISTORY_MAX_AGE_MILLIS = 12 * 60 * 60 * 1000L
        private val history = java.util.concurrent.ConcurrentHashMap<Int, List<NotificationCompat.MessagingStyle.Message>>()
    }
}

