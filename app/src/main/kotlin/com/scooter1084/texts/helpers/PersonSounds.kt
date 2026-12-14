package com.scooter1084.texts.helpers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import org.fossify.commons.extensions.notificationManager
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config

/**
 * A chat's own notification sound and buzz, so you know who it is without looking. Each choice gets its own
 * Android notification channel, because Android does not let an app change a channel's sound once it exists.
 */
class PersonSounds(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The channel this chat's notifications use, or null for the normal one. */
    fun channelFor(threadId: Long): String? {
        val id = prefs.getString(KEY_CHANNEL + threadId, null) ?: return null
        return id.takeIf { context.notificationManager.getNotificationChannel(it) != null }
    }

    fun hasOwn(threadId: Long) = channelFor(threadId) != null

    /** The chosen sound: null for the phone's normal text sound, [Uri.EMPTY] for silent. */
    fun soundFor(threadId: Long): Uri? = prefs.getString(KEY_SOUND + threadId, null)?.let { if (it.isEmpty()) Uri.EMPTY else Uri.parse(it) }

    fun buzzFor(threadId: Long): Int = prefs.getInt(KEY_BUZZ + threadId, BUZZ_NORMAL)

    /** The sound's name as the phone calls it, like "Chime". */
    fun soundName(threadId: Long): String {
        val sound = soundFor(threadId) ?: return context.getString(R.string.sound_normal)
        if (sound == Uri.EMPTY) return context.getString(R.string.sound_silent)
        return try {
            RingtoneManager.getRingtone(context, sound)?.getTitle(context) ?: context.getString(R.string.sound_own)
        } catch (_: Exception) {
            context.getString(R.string.sound_own)
        }
    }

    fun setSound(threadId: Long, sound: Uri?, chatName: String) {
        val editor = prefs.edit()
        if (sound == null) editor.remove(KEY_SOUND + threadId) else editor.putString(KEY_SOUND + threadId, if (sound == Uri.EMPTY) "" else sound.toString())
        editor.apply()
        rebuild(threadId, chatName)
    }

    fun setBuzz(threadId: Long, buzz: Int, chatName: String) {
        prefs.edit().putInt(KEY_BUZZ + threadId, buzz).apply()
        rebuild(threadId, chatName)
    }

    /** Back to the normal sound and buzz. */
    fun clear(threadId: Long) {
        prefs.getString(KEY_CHANNEL + threadId, null)?.let { context.notificationManager.deleteNotificationChannel(it) }
        prefs.edit().remove(KEY_CHANNEL + threadId).remove(KEY_SOUND + threadId).remove(KEY_BUZZ + threadId).apply()
    }

    /** Replaces this chat's channel with a fresh one that has the chosen sound and buzz. */
    private fun rebuild(threadId: Long, chatName: String) {
        val manager = context.notificationManager
        prefs.getString(KEY_CHANNEL + threadId, null)?.let { manager.deleteNotificationChannel(it) }
        val version = prefs.getInt(KEY_VERSION + threadId, 0) + 1
        val id = "person_${threadId}_$version"
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_NOTIFICATION)
            .build()
        // a locked or hidden chat's channel never shows its name in the phone's settings
        val shownName = if (ChatFlags(context).isLocked(threadId)) context.getString(R.string.hidden_chat_sender) else chatName
        val channel = NotificationChannel(id, context.getString(R.string.sound_channel_name, shownName), NotificationManager.IMPORTANCE_HIGH).apply {
            // the lock screen shows only what Settings allows (see NotificationHelper.setLockScreenCopy)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            enableLights(true)
            setBypassDnd(false)
            when (val sound = soundFor(threadId)) {
                null -> setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), attributes)
                Uri.EMPTY -> setSound(null, null)
                else -> setSound(sound, attributes)
            }
            val pattern = PATTERNS[buzzFor(threadId)]
            if (pattern == null) {
                enableVibration(false)
            } else {
                enableVibration(true)
                if (pattern.isNotEmpty()) vibrationPattern = pattern
            }
        }
        manager.createNotificationChannel(channel)
        prefs.edit().putString(KEY_CHANNEL + threadId, id).putInt(KEY_VERSION + threadId, version).apply()
    }

    /** Each chat's own channel made before texts' channels were private on the lock screen: made again, the same. */
    private fun makeOwnChannelsPrivate() {
        val manager = context.notificationManager
        prefs.all.keys.filter { it.startsWith(KEY_CHANNEL) }.forEach { key ->
            val threadId = key.removePrefix(KEY_CHANNEL).toLongOrNull() ?: return@forEach
            val oldId = prefs.getString(key, null) ?: return@forEach
            val old = manager.getNotificationChannel(oldId) ?: return@forEach
            if (old.lockscreenVisibility == Notification.VISIBILITY_PRIVATE) return@forEach
            val version = prefs.getInt(KEY_VERSION + threadId, 0) + 1
            val id = "person_${threadId}_$version"
            manager.createNotificationChannel(privateCopy(old, id))
            manager.deleteNotificationChannel(oldId)
            prefs.edit().putString(key, id).putInt(KEY_VERSION + threadId, version).apply()
        }
    }

    companion object {
        /** The normal channel for texts, and the start of the ones for another buzz. */
        const val TEXTS_CHANNEL = "texts_private"
        const val BUZZ_PREFIX = "texts_private_buzz_"
        /** The channels before they were private on the lock screen (taken away once, see [makePrivateOnce]). */
        private const val OLD_BUZZ_PREFIX = "texts_buzz_"

        fun isTextsChannel(id: String) = id == TEXTS_CHANNEL || id.startsWith(BUZZ_PREFIX)

        fun patternFor(buzz: Int): LongArray? = PATTERNS[buzz] ?: if (buzz == BUZZ_NONE) null else longArrayOf()

        /**
         * The channel for chats without their own sound. A buzz other than Normal needs its own channel,
         * because Android does not let an app change a channel's buzz once it exists.
         */
        fun defaultChannel(context: Context): String {
            val buzz = context.config.defaultBuzz
            return if (buzz == BUZZ_NORMAL) TEXTS_CHANNEL else BUZZ_PREFIX + buzz
        }

        /** After the normal buzz changes: removes the channels of the buzzes no longer used. */
        fun forgetOldDefaults(context: Context) {
            val keep = defaultChannel(context)
            val manager = context.notificationManager
            manager.notificationChannels.filter { isTextsChannel(it.id) && it.id != keep }
                .forEach { manager.deleteNotificationChannel(it.id) }
        }

        /**
         * Once, after the update: the texts' channels made before were left to the phone's own lock screen
         * setting, which can show the whole text there. Android only takes "private on the lock screen" when a
         * channel is first made, so each one is made again under a new name, keeping its sound, buzz and
         * importance (the ones changed in the phone's settings too), and the old one goes.
         */
        fun makePrivateOnce(context: Context) {
            val done = context.getSharedPreferences(PRIVATE_PREFS, Context.MODE_PRIVATE)
            if (done.getBoolean(KEY_PRIVATE_DONE, false)) return
            try {
                val manager = context.notificationManager
                val buzz = context.config.defaultBuzz
                val oldId = if (buzz == BUZZ_NORMAL) NOTIFICATION_CHANNEL_ID else OLD_BUZZ_PREFIX + buzz
                val newId = defaultChannel(context)
                val old = manager.getNotificationChannel(oldId)
                if (old != null && manager.getNotificationChannel(newId) == null) {
                    manager.createNotificationChannel(privateCopy(old, newId))
                }
                manager.notificationChannels
                    .filter { it.id == NOTIFICATION_CHANNEL_ID || it.id.startsWith(OLD_BUZZ_PREFIX) }
                    .forEach { manager.deleteNotificationChannel(it.id) }
                PersonSounds(context).makeOwnChannelsPrivate()
                done.edit().putBoolean(KEY_PRIVATE_DONE, true).apply()
            } catch (_: Exception) {
                // tried again next time the app starts
            }
        }

        private fun privateCopy(old: NotificationChannel, id: String) = NotificationChannel(id, old.name, old.importance).apply {
            description = old.description
            setSound(old.sound, old.audioAttributes)
            enableLights(old.shouldShowLights())
            lightColor = old.lightColor
            enableVibration(old.shouldVibrate())
            vibrationPattern = old.vibrationPattern
            setShowBadge(old.canShowBadge())
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        private const val PRIVATE_PREFS = "text_channels"
        private const val KEY_PRIVATE_DONE = "private_on_lock_screen"

        private const val PREFS = "person_sounds"
        private const val KEY_CHANNEL = "channel_"
        private const val KEY_SOUND = "sound_"
        private const val KEY_BUZZ = "buzz_"
        private const val KEY_VERSION = "version_"

        const val BUZZ_NORMAL = 0
        const val BUZZ_SHORT = 1
        const val BUZZ_LONG = 2
        const val BUZZ_HEARTBEAT = 3
        const val BUZZ_NONE = 4
        const val BUZZ_DOUBLE = 5
        const val BUZZ_TRIPLE = 6
        const val BUZZ_SOS = 7
        const val BUZZ_WAVE = 8

        // shown in this order; the numbers above are what is saved, so they never change
        val BUZZES = listOf(BUZZ_NORMAL, BUZZ_SHORT, BUZZ_DOUBLE, BUZZ_TRIPLE, BUZZ_LONG, BUZZ_HEARTBEAT, BUZZ_SOS, BUZZ_WAVE, BUZZ_NONE)
        val BUZZ_NAMES = listOf(
            R.string.buzz_normal, R.string.buzz_short, R.string.buzz_double, R.string.buzz_triple, R.string.buzz_long,
            R.string.buzz_heartbeat, R.string.buzz_sos, R.string.buzz_wave, R.string.buzz_none,
        )

        /** What "Normal" feels like when tried out: the phone's own pattern is close to this. */
        private val NORMAL_FEEL = longArrayOf(0, 300, 200, 300)

        /** Plays a buzz once, so it can be felt before it is picked. */
        fun tryOut(context: Context, buzz: Int) {
            val pattern = patternFor(buzz) ?: return
            val timings = if (pattern.isEmpty()) NORMAL_FEEL else pattern
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
            }
            if (!vibrator.hasVibrator()) return
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            vibrator.cancel()
            @Suppress("DEPRECATION")
            vibrator.vibrate(android.os.VibrationEffect.createWaveform(timings, -1), attributes)
        }

        // empty means the phone's own pattern, null means no buzz
        private val PATTERNS: Map<Int, LongArray?> = mapOf(
            BUZZ_NORMAL to longArrayOf(),
            BUZZ_SHORT to longArrayOf(0, 120),
            BUZZ_LONG to longArrayOf(0, 900),
            BUZZ_HEARTBEAT to longArrayOf(0, 120, 120, 120, 500, 120, 120, 120),
            BUZZ_DOUBLE to longArrayOf(0, 150, 120, 150),
            BUZZ_TRIPLE to longArrayOf(0, 120, 100, 120, 100, 120),
            BUZZ_SOS to longArrayOf(0, 100, 100, 100, 100, 100, 250, 350, 120, 350, 120, 350, 250, 100, 100, 100, 100, 100),
            BUZZ_WAVE to longArrayOf(0, 100, 80, 200, 80, 350, 80, 200, 80, 100),
            BUZZ_NONE to null,
        )
    }
}
