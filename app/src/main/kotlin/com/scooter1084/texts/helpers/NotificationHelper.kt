package com.scooter1084.texts.helpers

import android.annotation.SuppressLint
import android.widget.RemoteViews
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.util.Base64
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.PowerManager
import android.provider.BaseColumns
import android.provider.Telephony
import android.view.View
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
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getNameAndPhotoFromPhoneNumber
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.models.Message
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import com.scooter1084.texts.receivers.CopyCodeReceiver
import com.scooter1084.texts.receivers.DeleteSmsReceiver
import com.scooter1084.texts.receivers.DirectReplyReceiver
import com.scooter1084.texts.receivers.MarkAsReadReceiver
import com.scooter1084.texts.activities.RemindPickerActivity
import com.scooter1084.texts.watch.WatchLink
import com.scooter1084.texts.watch.WatchText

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
        groupLabel: String? = null,
        card: CardLookup? = null,
    ) {
        // "On pop-ups and the lock screen, show": with "Who only" or "Nothing" the pop-up banner gets its own
        // small layout that never has the words, and it goes after about 2 seconds (endBannerSoon). The
        // pull-down and the watch get every text in the chat not read yet, oldest first, with the user's own
        // replies in between (CardTexts); texts already read never come back (never the words for a locked or
        // hidden chat). The lock screen gets its own copy (setLockScreenCopy), which Android uses only when the
        // phone's own lock screen setting hides content.
        val bannerShows = context.config.lockScreenVisibilitySetting
        val privateBanner = bannerShows != LOCK_SCREEN_SENDER_MESSAGE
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
        // A group text says so: the group's name ([groupLabel]: its own name, or everyone's first names) and who
        // in it wrote, by first name. A hidden chat names no one.
        val groupName = if (isHidden) null else groupLabel?.takeIf { it.isNotBlank() }
        val shownSender = if (groupName != null && sender != null) GroupNames.firstName(sender) else sender
        val newMessage = context.getString(R.string.new_message)
        val whatCame = if (groupName != null) context.getString(R.string.new_message_in_group, groupName) else newMessage
        // the channel for texts first, made if need be (with the sound and settings picked for texts in the phone's
        // settings): after the buzz for all texts changed, that also makes again the channels of chats that have
        // only their own sound, so they buzz the new way too (see PersonSounds)
        val textsChannel = PersonSounds.defaultChannel(context)
        // a chat with its own sound uses its own channel (or an old per-chat one from before), but only while
        // that channel is still there: Android quietly drops a notification sent to a channel that's gone
        val customChannel = (PersonSounds(context).channelFor(threadId)
            ?: threadId.toString().takeIf { context.config.customNotifications.contains(it) })
            ?.takeIf { notificationManager.getNotificationChannel(it) != null }
        val notificationChannelId = customChannel ?: textsChannel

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
            // in a group, the box says the reply goes to everyone (it does: see DirectReplyReceiver)
            val remoteInput = RemoteInput.Builder(REPLY)
                .setLabel(if (groupName != null) context.getString(R.string.reply_to_everyone) else replyLabel)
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
        // A locked or hidden chat never shows its words: not in the banner, the pull-down or on the watch,
        // whatever is picked in Settings. Otherwise the notification always has the whole text, and the
        // banner and the lock screen get their own copies (below).
        val hideText = flags.isLocked(threadId) || isHidden
        val lockShows = lockScreenShows(threadId, flags, notificationLook)
        val shownBody = if (hideText) context.getString(R.string.new_message) else body
        val photosAllowed = isMms && !isHidden && notificationLook.photoPreviews != false && !hideText
        // The picture (or a still from the video): small on the right, full width when opened up. It goes in
        // as a link to the app's own copy, which the watch most likely can't open: there it probably shows
        // only the words that stand in for the picture.
        val bigPicture = if (photosAllowed) NotificationPictures.find(context, messageId) else null
        val bigIsVideo = bigPicture != null && NotificationPictures.isVideo(context, messageId)
        // more pictures or videos in the same text: the first shows, and "+2 more" says there are others
        val moreMedia = if (bigPicture != null) NotificationPictures.moreCount(context, messageId) else 0
        // with the picture shown big, the round icon is the person again, not a tiny copy of the picture
        val showPhoto = photosAllowed && bitmap != null && bigPicture == null
        // the chat's picture is made once and used for both the icon and the person
        val chatPicture = if (isHidden) null else notificationLooks.roundPicture(notificationLook, threadId)
        // pictures may show in this chat's notifications (the earlier texts' too)
        val picturesAllowed = !isHidden && notificationLook.photoPreviews != false && !hideText
        // the chat's other texts not read yet (and the user's replies since the first of them), oldest first: they
        // show before the new one, on the phone and on the watch. Never for a locked or hidden chat.
        // ([card]: already looked up off the main thread, when it could be)
        val (earlier, newestStored) = when {
            hideText -> emptyList<Message>() to null
            card != null -> card.earlier to card.newest
            else -> cardTexts(threadId, messageId, isMms, body)
        }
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
            setStyle(
                getMessagesStyle(
                    // in a group, the chat's own picture is not the writer's: Android gives each writer their letter
                    if (isHidden) "" else address, shownBody, notificationId, shownSender,
                    if (groupName != null) null else chatPicture, bigPicture, bigIsVideo,
                    moreMedia = moreMedia, groupName = groupName,
                    earlier = earlier, earlierPictures = picturesAllowed,
                )
            )

            color = context.getProperPrimaryColor()
            if (statusBarIcon != null && !isHidden) setSmallIcon(statusBarIcon) else setSmallIcon(R.drawable.ic_messenger)
            setContentIntent(contentPendingIntent)
            priority = NotificationCompat.PRIORITY_MAX
            setDefaults(Notification.DEFAULT_LIGHTS)
            setCategory(Notification.CATEGORY_MESSAGE)
            setAutoCancel(true)
            setOnlyAlertOnce(alertOnlyOnce)
            setSound(soundUri, AudioManager.STREAM_NOTIFICATION)
            // its own group from the start, so the quiet re-post that ends the banner changes nothing else
            setGroup(bannerGroup(notificationId))
        }

        builder.setChannelId(notificationChannelId)
        // bedtime quiet: the text still shows in the pull-down, without a sound, a buzz or a banner (pinned chats
        // can still ring)
        if (Bedtime.silences(context, threadId)) builder.setSilent(true)
        if (privateBanner) {
            // the banner that pops up: "Who only" shows who, "Nothing" (and a hidden chat) just "New message"
            builder.setCustomHeadsUpContentView(bannerView(bannerShows, if (isHidden) null else shownSender ?: address, whatCame, newMessage))
        }
        // the first button: copy a sign-in code when there is one, otherwise "remind me" (picks when)
        val code = VerificationCodes.find(if (hideText) "" else body)
        if (code == null && !isNoReplySms) {
            val laterIntent = RemindPickerActivity.intent(
                context, threadId, sender ?: address, if (hideText) "" else body, messageId, isMms, address, groupLabel,
            )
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
        // New texts also go to the Scooter Texts watch app, which shows them in its own notification with Reply
        // (Send, then Undo, on the watch). Once it has said it does, this copy stays off the watch so a text
        // doesn't buzz there twice. If it can't show one, this copy goes to the watch after all (sendToWatchApp).
        val keptOffWatch = WatchLink.watchAppShowsTexts(context)
        if (keptOffWatch) builder.setLocalOnly(true)

        // a text that can't be answered gets a Delete button, but only while deleted texts go to the recycle bin:
        // with the bin off it would be gone for good at one tap, without being asked
        if (isNoReplySms && context.config.useRecycleBin) {
            builder.addAction(
                org.fossify.commons.R.drawable.ic_delete_vector,
                context.getString(org.fossify.commons.R.string.delete),
                deleteSmsPendingIntent
            ).setChannelId(notificationChannelId)
        }

        setLockScreenCopy(builder, notificationChannelId, lockShows, shownSender ?: address, whatCame, newMessage)

        try {
            val isLocked = flags.isLocked(threadId)
            val appLock = context.config.isAppPasswordProtectionOn
            // a picture text with no words says what came: the picture's kind, or "Attachment"
            val media = if (isMms && body.isBlank() && !hideText) bigPicture ?: NotificationPictures.find(context, messageId) else null
            val mediaWord = when {
                !isMms -> null
                media == null -> context.getString(R.string.watch_attachment)
                bigIsVideo || NotificationPictures.isVideo(context, messageId) -> context.getString(R.string.watch_video)
                else -> context.getString(R.string.watch_photo)
            }
            val wordsAllowed = !appLock || WatchLink.watchLocked(context)
            // the same texts as on the phone's card; none at all when the words can't go to the watch
            val items = if (hideText || !wordsAllowed) {
                emptyList()
            } else {
                watchItems(earlier, newestStored, body, mediaWord, shownSender ?: address, groupName != null, picturesAllowed)
            }
            val watchText = WatchText(
                threadId = threadId,
                title = groupName ?: sender ?: address,
                sender = shownSender ?: address,
                words = WatchText.shownWords(body, hideText, wordsAllowed, newMessage, mediaWord),
                group = groupName != null,
                locked = isLocked,
                hidden = isHidden,
                canReply = WatchText.canReplyOnWatch(isNoReplySms, isLocked, isHidden),
                silent = alertOnlyOnce || Bedtime.silences(context, threadId) || phoneInUse(),
                appLock = appLock,
                time = System.currentTimeMillis(),
                // the watch buzzes the same way as the phone: this chat's own buzz, or the one for all texts
                buzz = PersonSounds(context).let { sounds ->
                    PersonSounds.patternFor(context, if (sounds.hasOwn(threadId)) sounds.buzzFor(threadId) else context.config.defaultBuzz)
                },
                items = items,
                // the person's picture too, only where their words may show
                photo = if (hideText || !wordsAllowed) {
                    ""
                } else {
                    watchPhoto(chatPicture, bitmap, isMms, groupName ?: shownSender ?: address, groupName != null) {
                        if (card != null) card.contactPhoto else contactPhoto(address)
                    }
                },
            )
            sendToWatchApp(builder, notificationId, keptOffWatch, watchText)
        } catch (e: Throwable) {
            // the watch app just doesn't hear about this one; the phone's own notification is unchanged
            ReceiveProblems.note(context, "notification-watch", e)
        }

        UnreadWidget.update(context)
        // a quiet re-post still waiting for this chat's last text must not cover up this one
        bannerTokens.remove(notificationId)
        // a hidden chat gets no conversation shortcut, because that would show its name
        if (isHidden) {
            notificationManager.notify(notificationId, builder.build())
            endBannerSoon(notificationId, builder, threadId)
            return
        }

        // a shortcut made before the chat was loaded may be named with the chat's inner number, and a group's
        // may still have everyone's whole names: make it again (Android shows its name on the notification)
        val shortcut = context.shortcutHelper.getShortcut(threadId)
            ?.takeUnless { it.shortLabel.toString() == threadId.toString() }
            ?.takeUnless { groupName != null && it.shortLabel.toString() != groupName }
        if (shortcut == null) {
            // Making the shortcut happens off the main thread, where nothing would catch a problem (it would
            // close the app). So nothing here may stop the text getting a notification: without the shortcut
            // if need be, and the plain one as a last resort.
            ensureBackgroundThread {
                // the buzz for all texts may have changed meanwhile, which replaces the channel: Android would drop
                // a notification sent to the one that's gone
                keepChannel(builder, notificationChannelId, threadId)
                val posted = try {
                    try {
                        builder.setShortcutInfo(context.shortcutHelper.createOrUpdateShortcut(threadId))
                        notificationManager.notify(notificationId, builder.build())
                    } catch (e: Throwable) {
                        ReceiveProblems.note(context, "notification-shortcut", e)
                        builder.setShortcutId(null)
                        builder.setLocusId(null)
                        notificationManager.notify(notificationId, builder.build())
                    }
                    endBannerSoon(notificationId, builder, threadId)
                    true
                } catch (e: Throwable) {
                    ReceiveProblems.note(context, "notification", e)
                    try {
                        showPlainMessageNotification(threadId, sender ?: address, body, groupLabel)
                    } catch (e2: Throwable) {
                        ReceiveProblems.note(context, "notification-plain", e2)
                    }
                    false
                }
                if (posted) reportReceivedUsage(threadId)
            }
        } else {
            builder.setShortcutInfo(shortcut)
            notificationManager.notify(notificationId, builder.build())
            endBannerSoon(notificationId, builder, threadId)
            ensureBackgroundThread {
                reportReceivedUsage(threadId)
            }
        }
    }

    /**
     * When [channelId] is no longer there (the buzz for all texts changed after it was picked, which makes the
     * channels again), [builder] goes to the channel this chat uses now. Never fatal.
     */
    private fun keepChannel(builder: NotificationCompat.Builder, channelId: String, threadId: Long) {
        try {
            if (notificationManager.getNotificationChannel(channelId) != null) return
            builder.setChannelId(PersonSounds(context).channelFor(threadId) ?: PersonSounds.defaultChannel(context))
        } catch (e: Throwable) {
            ReceiveProblems.note(context, "notification-channel", e)
        }
    }

    /** Tells Android this chat just had a text (for its share sheet and conversation lists); never fatal. */
    private fun reportReceivedUsage(threadId: Long) {
        try {
            context.shortcutHelper.reportReceiveMessageUsage(threadId)
        } catch (e: Throwable) {
            ReceiveProblems.note(context, "notification-shortcut-usage", e)
        }
    }

    /**
     * How much of a chat's text notification the lock screen may show: what was picked in Settings, at most
     * "Who only" for a locked chat or one set to hide its text there, and "Nothing" for a hidden chat.
     */
    internal fun lockScreenShows(
        threadId: Long,
        flags: ChatFlags = ChatFlags(context),
        look: NotificationLook = NotificationLooks(context).resolve(threadId),
    ): Int {
        val picked = context.config.lockScreenVisibilitySetting
        return when {
            flags.isHidden(threadId) -> LOCK_SCREEN_NOTHING
            flags.isLocked(threadId) || look.hideOnLockScreen == true -> maxOf(picked, LOCK_SCREEN_SENDER)
            else -> picked
        }
    }

    /**
     * The pop-up banner's own small layout, for when "Who only" or "Nothing" is picked: it never has the words.
     * "Who only" shows [who] and [what] ("Mom", "New message"); "Nothing", or no [who] (a hidden chat), shows
     * just [nothing].
     */
    internal fun bannerView(
        bannerShows: Int,
        who: String?,
        what: String = context.getString(R.string.new_message),
        nothing: String = what,
    ): RemoteViews {
        val banner = RemoteViews(context.packageName, R.layout.notification_banner)
        val title = if (bannerShows == LOCK_SCREEN_SENDER) who else null
        banner.setTextViewText(R.id.banner_title, title ?: nothing)
        if (title != null) {
            // the name in Scooter orange (the app's color) and bold, "New message" plain on the line under it
            banner.setTextColor(R.id.banner_title, context.getProperPrimaryColor())
            banner.setTextViewText(R.id.banner_text, what)
        } else {
            banner.setViewVisibility(R.id.banner_text, View.GONE)
        }
        return banner
    }

    /**
     * The lock screen's copy: only [lockShows] ("Who only": [who] and [what], like "Mom" and "New message";
     * "Nothing": just [nothing]), while the pull-down of an unlocked phone shows the whole notification.
     * "Who and text" makes it a full copy.
     * Android uses this copy only when the phone's own lock screen setting hides content (on Samsung phones:
     * Lock screen notifications, "Hide content"); with content shown there, the lock screen shows the whole
     * notification. An app can't make its channels private on the lock screen: Android resets that.
     */
    internal fun setLockScreenCopy(
        builder: NotificationCompat.Builder,
        channelId: String,
        lockShows: Int,
        who: String,
        what: String = context.getString(R.string.new_message),
        nothing: String = what,
    ) {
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
                        setContentTitle(orangeName(who))
                        setContentText(what)
                    } else {
                        setContentTitle(nothing)
                    }
                }
                .build()
        }
        builder.setPublicVersion(copy)
    }

    /**
     * The pop-up banner stays about [BANNER_MILLIS], not Android's usual five seconds or so. Then the same
     * notification (same number, no tag) is posted again, quietly (only alert once, silent), in the group it
     * was in from the start ([bannerGroup]): Android never pops a quiet group member up, nor sounds or buzzes for it, so it takes the
     * banner away. While Android still counts a text as popped up, the pull-down can keep showing the
     * banner's private layout ("Who only"), so this is also what makes the whole text show there. The
     * private layout is kept in the quiet copy, so even a phone that left the banner up would never show
     * the words in it.
     * Nothing is posted when, in the meantime, the notification was swiped away or cancelled, a newer text
     * or a reply came, or the chat [threadId] was read anywhere (the phone's message store has no unread
     * text left in it). A null [threadId] (a reminder) skips that last check.
     */
    /**
     * The group a notification with the 2-second banner is in from its first post. Ending the banner needs a
     * silent re-post, and Android only silences a re-post by making it a group member that leaves alerts to
     * its group. Moving a showing notification into a group then (rather than having it there from the start)
     * left it unable to be swiped away on Android 15.
     */
    internal fun bannerGroup(notificationId: Int) = QUIET_GROUP_PREFIX + notificationId

    /**
     * Hands a new text to the Scooter Texts watch app. If the watch app can't show it (it isn't on the watch or
     * nearby, or its notifications are off) and the phone's own notification was kept off the watch, that one
     * goes to the watch after all (without sounding again on the phone).
     */
    private fun sendToWatchApp(builder: NotificationCompat.Builder, notificationId: Int, keptOffWatch: Boolean, text: WatchText) {
        WatchLink.sendNewText(context, text) {
            if (!keptOffWatch || context.config.isAppPasswordProtectionOn) return@sendNewText
            builder.setLocalOnly(false)
            builder.setOnlyAlertOnce(true)
            // the watch app keeps the phone's copies off the watch; this tag lets this one through
            builder.extend(NotificationCompat.WearableExtender(builder.build()).setBridgeTag(WatchLink.FALLBACK_TAG))
            ensureBackgroundThread {
                try {
                    if (notificationManager.activeNotifications.any { it.id == notificationId && it.tag == null }) {
                        notificationManager.notify(notificationId, builder.build())
                    }
                } catch (_: Throwable) {
                    // it stays on the phone only
                }
            }
        }
    }

    /** The phone's screen is on and unlocked: a new text then doesn't buzz the watch (like the watch's own default). */
    private fun phoneInUse(): Boolean = try {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        power?.isInteractive == true && keyguard?.isKeyguardLocked == false
    } catch (_: Throwable) {
        false
    }

    internal fun endBannerSoon(notificationId: Int, builder: NotificationCompat.Builder, threadId: Long? = null) {
        val token = Any()
        bannerTokens[notificationId] = token
        mainHandler.postDelayed({
            if (bannerTokens[notificationId] !== token) return@postDelayed
            // the message store is asked off the main thread
            ensureBackgroundThread {
                try {
                    // "still showing" first: where a chat is marked read and then its notification cancelled, a
                    // cancel still on its way is then caught by the unread check (the token is taken last, so
                    // a read in the app itself, which takes it, is caught right up to the re-post)
                    val stillShowing = notificationManager.activeNotifications.any { it.id == notificationId && it.tag == null }
                    if (stillShowing && (threadId == null || hasUnread(threadId)) && bannerTokens.remove(notificationId, token)) {
                        builder.setOnlyAlertOnce(true)
                        builder.setSilent(true)
                        builder.setGroup(bannerGroup(notificationId))
                        notificationManager.notify(notificationId, builder.build())
                    }
                } catch (_: Throwable) {
                    // the banner just stays its usual time; the text is still in the notification
                } finally {
                    bannerTokens.remove(notificationId, token)
                }
            }
        }, BANNER_MILLIS)
    }

    /** True while the chat still has an unread text in the phone's message store (true when that can't be told). */
    private fun hasUnread(threadId: Long): Boolean {
        val resolver = context.contentResolver
        val id = arrayOf(threadId.toString())
        val projection = arrayOf(BaseColumns._ID)
        return try {
            val unreadSms = resolver.query(
                Telephony.Sms.CONTENT_URI, projection, "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0", id, null
            )?.use { it.count > 0 } ?: true
            unreadSms || resolver.query(
                Telephony.Mms.CONTENT_URI, projection, "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0", id, null
            )?.use { it.count > 0 } ?: true
        } catch (_: Exception) {
            true
        }
    }

    /**
     * The simplest notification for a text, used only when the full one couldn't be made. It keeps the same
     * rules: a locked or hidden chat's words never show, the banner is the private one unless "Who and text"
     * is picked and goes after about 2 seconds, and the lock screen gets its own copy.
     */
    fun showPlainMessageNotification(threadId: Long, sender: String, body: String, groupLabel: String? = null) {
        val flags = ChatFlags(context)
        if (flags.isMuted(threadId)) return
        // made if need be, with the sound and settings picked for texts (see PersonSounds)
        val channelId = PersonSounds.defaultChannel(context)
        val notificationId = threadId.hashCode()
        // tapping it opens the chat in the pop-up window too (unless that is switched off), like the full one
        val chatScreen = if (context.config.openTextsInPopup) PopupChatActivity::class.java else ThreadActivity::class.java
        val open = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, chatScreen).putExtra(THREAD_ID, threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val isHidden = flags.isHidden(threadId)
        val hideWords = flags.isLocked(threadId) || isHidden
        val groupName = if (isHidden) null else groupLabel?.takeIf { it.isNotBlank() }
        val who = if (isHidden) context.getString(R.string.hidden_chat_sender) else if (groupName != null) GroupNames.firstName(sender) else sender
        val newMessage = context.getString(R.string.new_message)
        val whatCame = if (groupName != null) context.getString(R.string.new_message_in_group, groupName) else newMessage
        val words = if (hideWords) newMessage else body
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(orangeName(who))
            .setContentText(words)
            .setStyle(NotificationCompat.BigTextStyle().bigText(words))
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setGroup(bannerGroup(notificationId))
        val bannerShows = context.config.lockScreenVisibilitySetting
        // a group text: the group's name next to the app's name (only when the banner may show names and words:
        // Android puts its own header, with this in it, around the private banner too)
        if (groupName != null && bannerShows == LOCK_SCREEN_SENDER_MESSAGE) builder.setSubText(groupName)
        if (bannerShows != LOCK_SCREEN_SENDER_MESSAGE) {
            builder.setCustomHeadsUpContentView(bannerView(bannerShows, if (isHidden) null else who, whatCame, newMessage))
        }
        // with the app lock on, texts stay off the watch (it can't ask for the lock)
        if (context.config.isAppPasswordProtectionOn) builder.setLocalOnly(true)
        setLockScreenCopy(builder, channelId, lockScreenShows(threadId, flags), who, whatCame, newMessage)
        bannerTokens.remove(notificationId)
        notificationManager.notify(notificationId, builder.build())
        endBannerSoon(notificationId, builder, threadId)
    }

    @SuppressLint("NewApi")
    fun showSendingFailedNotification(recipientName: String, threadId: Long) {
        // the watch app shows its own card for it (the phone's stays off the watch while it shows texts)
        WatchLink.textNotSent(context, threadId, recipientName)
        // an old per-chat channel only while it is still there (a notification sent to a missing one is dropped)
        val customChannel = threadId.toString().takeIf {
            context.config.customNotifications.contains(it) && notificationManager.getNotificationChannel(it) != null
        }
        val notificationChannelId = customChannel ?: NOT_SENT_CHANNEL
        if (customChannel == null) {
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

    /**
     * The "Message not sent" channel. (The channel for texts is made by PersonSounds.defaultChannel, which keeps
     * what was set on it in the phone's settings when the buzz for all texts changes.)
     */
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
            // the phone's own buzz
            enableVibration(true)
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
        moreMedia: Int = 0,
        groupName: String? = null,
        earlier: List<Message> = emptyList(),
        earlierPictures: Boolean = false,
    ): NotificationCompat.MessagingStyle {
        val sender = if (name != null) {
            Person.Builder()
                .setName(orangeName(name))
                .setKey(address)
                .apply { if (picture != null) setIcon(IconCompat.createWithBitmap(picture)) }
                .build()
        } else {
            null
        }

        return NotificationCompat.MessagingStyle(user).also { style ->
            // a group chat: its name on top, and each text with who wrote it
            if (groupName != null) {
                style.setConversationTitle(orangeName(groupName))
                style.setGroupConversation(true)
            }
            // the chat's other unread texts first, with the user's replies in between, oldest first (texts already
            // read never show here); then the new one
            earlier.forEach { addEarlier(style, it, sender, groupName != null, earlierPictures) }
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
                if (moreMedia > 0) {
                    val more = context.resources.getQuantityString(R.plurals.notification_more_media, moreMedia, moreMedia)
                    style.addMessage(NotificationCompat.MessagingStyle.Message(more, now, sender))
                }
            } else {
                style.addMessage(NotificationCompat.MessagingStyle.Message(body, now, sender))
            }
            remember(notificationId, style.messages)
        }
    }

    /** What a new text's card needs from the message store and contacts, looked up off the main thread. */
    class CardLookup(val earlier: List<Message>, val newest: Message?, val contactPhoto: Bitmap?)

    /** Looks up [CardLookup] for a new text. Not on the main thread. Nothing for a locked or hidden chat. */
    fun lookUpCard(threadId: Long, messageId: Long, isMms: Boolean, body: String, address: String, group: Boolean): CardLookup {
        val flags = ChatFlags(context)
        if (flags.isLocked(threadId) || flags.isHidden(threadId)) return CardLookup(emptyList(), null, null)
        val (earlier, newest) = cardTexts(threadId, messageId, isMms, body)
        val photo = if (group) null else contactPhoto(address)?.let { full -> smallPhoto(full) }
        return CardLookup(earlier, newest, photo)
    }

    /** A contact photo shrunk to a little more than the watch needs (they can be big). */
    private fun smallPhoto(full: Bitmap): Bitmap {
        val side = minOf(full.width, full.height)
        if (side <= WATCH_PHOTO_SIZE * 2) return full
        val scale = WATCH_PHOTO_SIZE * 2f / side
        return Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true)
    }

    /**
     * The chat's texts that go on the card before the new one ([messageId]): its other unread texts and the user's own
     * texts since the first of them, oldest first (see [CardTexts]), and the phone's stored copy of the new text, if it
     * has one yet. Nothing more when the phone's store can't be read.
     */
    private fun cardTexts(threadId: Long, messageId: Long, isMms: Boolean, body: String): Pair<List<Message>, Message?> = try {
        val texts = context.getMessages(threadId, includeScheduledMessages = false, limit = CardTexts.LOOK_BACK).sortedBy { it.date }
        val picked = CardTexts.pick(texts, { CardTexts.isMine(it.type) }, { it.read })
        // the new text itself goes last, on its own; a copy stored under another number is found by its words
        val newest = picked.lastOrNull { it.id == messageId && it.isMMS == isMms }
            ?: picked.lastOrNull { !isMms && !it.isMMS && !CardTexts.isMine(it.type) && it.body == body }
        picked.filter { it !== newest }.takeLast(CardTexts.MOST - 1) to newest
    } catch (e: Throwable) {
        ReceiveProblems.note(context, "notification-earlier", e)
        emptyList<Message>() to null
    }

    /** One of the chat's earlier texts on the card: its words, or its picture when pictures may show. */
    private fun addEarlier(style: NotificationCompat.MessagingStyle, text: Message, sender: Person?, group: Boolean, pictures: Boolean) {
        val mine = CardTexts.isMine(text.type)
        val who = when {
            mine -> null
            group -> Person.Builder()
                .setName(orangeName(GroupNames.firstName(writerName(text))))
                .setKey(text.senderPhoneNumber)
                .build()
            else -> sender
        }
        val time = text.millis()
        val kind = CardTexts.mediaKind(text)
        val isPicture = kind == CardTexts.PHOTO || kind == CardTexts.VIDEO
        val picture = if (pictures && !mine && text.isMMS && isPicture) NotificationPictures.find(context, text.id) else null
        if (picture != null) {
            if (text.body.isNotBlank()) style.addMessage(NotificationCompat.MessagingStyle.Message(text.body, time, who))
            val standIn = context.getString(if (kind == CardTexts.VIDEO) R.string.video_text_words else R.string.picture_text_words)
            style.addMessage(NotificationCompat.MessagingStyle.Message(standIn, time, who).setData("image/jpeg", picture))
        } else {
            val words = text.body.ifBlank { phoneMediaWord(kind) }
            if (words.isNotBlank()) style.addMessage(NotificationCompat.MessagingStyle.Message(words, time, who))
        }
    }

    /** Who wrote a text in a group: the nickname, the contact's name, or the number. */
    private fun writerName(text: Message): String =
        Nicknames(context).get(text.senderPhoneNumber) ?: text.senderName.ifBlank { text.senderPhoneNumber }

    private fun phoneMediaWord(kind: String): String = when (kind) {
        CardTexts.PHOTO -> context.getString(R.string.picture_text_words)
        CardTexts.VIDEO -> context.getString(R.string.video_text_words)
        CardTexts.VOICE -> context.getString(R.string.watch_voice_note)
        CardTexts.FILE -> context.getString(R.string.watch_attachment)
        else -> ""
    }

    private fun watchMediaWord(kind: String): String = when (kind) {
        CardTexts.PHOTO -> context.getString(R.string.watch_photo)
        CardTexts.VIDEO -> context.getString(R.string.watch_video)
        CardTexts.VOICE -> context.getString(R.string.watch_voice_note)
        CardTexts.FILE -> context.getString(R.string.watch_attachment)
        else -> ""
    }

    /** The card's texts for the watch, oldest first, ending with the new one. */
    private fun watchItems(
        earlier: List<Message>,
        newest: Message?,
        body: String,
        newestMediaWord: String?,
        sender: String,
        group: Boolean,
        pictures: Boolean,
    ): List<WatchText.Item> {
        val items = earlier.map { text ->
            val mine = CardTexts.isMine(text.type)
            val kind = CardTexts.mediaKind(text)
            WatchText.Item(
                id = text.getStableId(),
                sender = when {
                    mine -> ""
                    group -> GroupNames.firstName(writerName(text))
                    else -> sender
                },
                words = text.body.ifBlank { watchMediaWord(kind) }.take(WATCH_WORDS_MOST),
                time = text.millis(),
                mine = mine,
                media = kind,
                picture = pictures && !mine && (kind == CardTexts.PHOTO || kind == CardTexts.VIDEO),
            )
        }
        val kind = newest?.let { CardTexts.mediaKind(it) } ?: ""
        return items + WatchText.Item(
            id = newest?.getStableId() ?: 0L,
            sender = sender,
            words = body.ifBlank { newestMediaWord ?: watchMediaWord(kind) }.take(WATCH_WORDS_MOST),
            time = System.currentTimeMillis(),
            mine = false,
            media = kind,
            picture = pictures && newest != null && (kind == CardTexts.PHOTO || kind == CardTexts.VIDEO),
        )
    }

    /** The person's or group's picture (or their letter) for the watch's card, small, as a Base64 PNG; "" for none. */
    private fun watchPhoto(chatPicture: Bitmap?, bitmap: Bitmap?, isMms: Boolean, name: String, group: Boolean, contact: () -> Bitmap?): String {
        return try {
            val picture = chatPicture
                ?: (if (!isMms) bitmap else null)
                ?: (if (!group) contact() else null)
                ?: SimpleContactsHelper(context).getContactLetterIcon(name)
            val side = minOf(picture.width, picture.height)
            val square = if (picture.width == picture.height) {
                picture
            } else {
                Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side)
            }
            val small = Bitmap.createScaledBitmap(square, WATCH_PHOTO_SIZE, WATCH_PHOTO_SIZE, true)
            val out = java.io.ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.PNG, 100, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun contactPhoto(address: String): Bitmap? {
        try {
            val uri = context.getNameAndPhotoFromPhoneNumber(address).photoUri?.takeIf { it.isNotBlank() } ?: return null
            return context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * The user answered from the notification: the user's reply shows in it for a moment (Android expects this, and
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
                    .setGroup(bannerGroup(notificationId))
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
        // a moment later it goes, once Android has taken the update, unless a new text's notification took its
        // place meanwhile: that one stays
        val shownAt = System.currentTimeMillis()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                val now = notificationManager.activeNotifications.find { it.id == notificationId }
                if (now == null || now.postTime <= shownAt) notificationManager.cancel(notificationId)
            } catch (_: Exception) {
                notificationManager.cancel(notificationId)
            }
        }, REPLY_SHOWN_MILLIS)
    }

    /**
     * A name in the app's color (Scooter orange) and bold, so each chat's start stands out. Android draws some
     * titles itself (a one-to-one chat's comes from its shortcut) and may show those in its own color.
     */
    internal fun orangeName(name: CharSequence): CharSequence = SpannableString(name).apply {
        setSpan(ForegroundColorSpan(context.getProperPrimaryColor()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** The user read the chat: what was kept for a reply typed in its notification is let go. */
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
        /** The person's picture on the watch's card is this many dots across. */
        private const val WATCH_PHOTO_SIZE = 96
        /** A text on a watch card is cut to this many letters (the link to the watch only takes so much). */
        private const val WATCH_WORDS_MOST = 1000
        private const val HISTORY_MAX_AGE_MILLIS = 12 * 60 * 60 * 1000L
        private val history = java.util.concurrent.ConcurrentHashMap<Int, List<NotificationCompat.MessagingStyle.Message>>()
    }
}

