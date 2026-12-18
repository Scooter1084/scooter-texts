package com.scooter1084.texts.helpers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import org.fossify.commons.extensions.notificationManager
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config

/**
 * A chat's own notification sound and buzz, so you know who it is without looking. Each choice gets its own
 * Android notification channel, because Android does not let an app change a channel's sound once it exists.
 * A new channel takes along what was set on the one it replaces in the phone's settings (see [makeChannel]).
 */
class PersonSounds(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The channel this chat's notifications use, or null for the normal one. */
    fun channelFor(threadId: Long): String? {
        val id = prefs.getString(KEY_CHANNEL + threadId, null) ?: return null
        return id.takeIf { context.notificationManager.getNotificationChannel(it) != null }
    }

    fun hasOwn(threadId: Long) = channelFor(threadId) != null

    /** The chosen sound: null for the sound all texts have, [Uri.EMPTY] for silent. */
    fun soundFor(threadId: Long): Uri? = prefs.getString(KEY_SOUND + threadId, null)?.let { if (it.isEmpty()) Uri.EMPTY else Uri.parse(it) }

    /** This chat's own buzz; a chat with only its own sound picked buzzes like all texts. */
    fun buzzFor(threadId: Long): Int =
        if (prefs.contains(KEY_BUZZ + threadId)) prefs.getInt(KEY_BUZZ + threadId, BUZZ_NORMAL) else context.config.defaultBuzz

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
        rebuild(threadId, chatName, keepSound = false)
    }

    fun setBuzz(threadId: Long, buzz: Int, chatName: String) {
        prefs.edit().putInt(KEY_BUZZ + threadId, buzz).apply()
        rebuild(threadId, chatName, keepSound = true)
    }

    /** Back to the normal sound and buzz. */
    fun clear(threadId: Long) {
        prefs.getString(KEY_CHANNEL + threadId, null)?.let { context.notificationManager.deleteNotificationChannel(it) }
        prefs.edit().remove(KEY_CHANNEL + threadId).remove(KEY_SOUND + threadId).remove(KEY_BUZZ + threadId).remove(KEY_MADE + threadId).apply()
    }

    /**
     * After the buzz for all texts changed: each chat with its own sound but not its own buzz gets its channel made
     * again with the new buzz, keeping its sound and the rest of what was set on it.
     */
    internal fun followDefaultBuzz() {
        val manager = context.notificationManager
        prefs.all.keys.filter { it.startsWith(KEY_CHANNEL) }.forEach { key ->
            val threadId = key.removePrefix(KEY_CHANNEL).toLongOrNull() ?: return@forEach
            if (prefs.contains(KEY_BUZZ + threadId)) return@forEach
            val id = prefs.getString(key, null) ?: return@forEach
            if (manager.getNotificationChannel(id) == null) return@forEach
            // a channel made before the buzz it was made with was noted had the normal buzz
            if (prefs.getInt(KEY_MADE + threadId, BUZZ_NORMAL) == buzzFor(threadId)) return@forEach
            try {
                rebuild(threadId, null, keepSound = true)
            } catch (e: Exception) {
                ReceiveProblems.note(context, "chat-channel-buzz", e)
            }
        }
    }

    /**
     * Replaces this chat's channel with a fresh one that has the chosen sound and buzz. [keepSound]: the sound its
     * channel has now stays (it may have been changed in the phone's settings); otherwise the one picked here.
     * [chatName]: null keeps the channel's name.
     */
    private fun rebuild(threadId: Long, chatName: String?, keepSound: Boolean) {
        synchronized(LOCK) {
            // the channel for texts first: sorting it out can make this chat's channel again (a chat with only its
            // own sound follows the buzz for all texts), so this chat's channel is read only after it
            defaultChannel(context)
            val manager = context.notificationManager
            val oldId = prefs.getString(KEY_CHANNEL + threadId, null)
            val old = oldId?.let { manager.getNotificationChannel(it) }
            val version = prefs.getInt(KEY_VERSION + threadId, 0) + 1
            val id = "person_${threadId}_$version"
            val buzz = buzzFor(threadId)
            // a locked or hidden chat's channel never shows its name in the phone's settings
            val hiddenName = context.getString(R.string.sound_channel_name, context.getString(R.string.hidden_chat_sender))
            val name: CharSequence = when {
                ChatFlags(context).isLocked(threadId) -> hiddenName
                chatName != null -> context.getString(R.string.sound_channel_name, chatName)
                else -> old?.name ?: hiddenName
            }
            val picked = soundFor(threadId)
            val chosen: Pair<Uri?, AudioAttributes?> = when {
                keepSound && old != null -> old.sound to old.audioAttributes
                picked == null -> textsSound(context)
                picked == Uri.EMPTY -> null to null
                else -> picked to null
            }
            makeChannel(context, id, name, buzz, old, chosen.first, chosen.second)
            prefs.edit().putString(KEY_CHANNEL + threadId, id).putInt(KEY_VERSION + threadId, version).putInt(KEY_MADE + threadId, buzz).apply()
            // the old one goes only now, so a text arriving meanwhile always has a channel to go to
            if (oldId != null) manager.deleteNotificationChannel(oldId)
        }
    }

    companion object {
        /** The old channels for texts, one per buzz (before the channel's settings came along to a new one). */
        const val DEFAULT_PREFIX = "texts_buzz_"

        fun patternFor(buzz: Int): LongArray? = PATTERNS[buzz] ?: if (buzz == BUZZ_NONE) null else longArrayOf()

        /** A buzz's pattern, made ones too: empty means the phone's own pattern, null means no buzz. */
        fun patternFor(context: Context, buzz: Int): LongArray? =
            if (MyBuzzes.isMine(buzz)) MyBuzzes(context).find(buzz)?.pattern ?: longArrayOf() else patternFor(buzz)

        /** Every buzz to pick from, with its name: the built-in ones, the ones you made, then No buzz. */
        fun choices(context: Context): List<Pair<Int, String>> {
            val builtIn = BUZZES.zip(BUZZ_NAMES.map { context.getString(it) })
            val mine = MyBuzzes(context).all().map { it.id to it.name }
            return builtIn.filter { it.first != BUZZ_NONE } + mine + builtIn.filter { it.first == BUZZ_NONE }
        }

        /**
         * The channel for chats without their own sound, made first if need be. A buzz other than Normal needs a
         * channel of its own, because Android does not let an app change a channel's buzz once it exists. When the
         * buzz for all texts changes, the new channel takes along the sound and the rest of what was set on the old
         * one in the phone's settings, and then the old one goes: the phone's settings list one channel for texts.
         * Never fails: at worst it gives the plain old channel.
         */
        fun defaultChannel(context: Context): String = try {
            settleTextsChannel(context)
        } catch (e: Exception) {
            ReceiveProblems.note(context, "texts-channel", e)
            fallbackTextsChannel(context)
        }

        /**
         * After the buzz for all texts changes: its channel is made now (see [defaultChannel]), with what was set on
         * the old one, which then goes, so the phone's settings show the right one straight away.
         */
        fun forgetOldDefaults(context: Context) {
            defaultChannel(context)
        }

        private fun settleTextsChannel(context: Context): String {
            synchronized(LOCK) {
                val manager = context.notificationManager
                val saved = textsPrefs(context)
                val buzz = context.config.defaultBuzz
                val savedId = saved.getString(KEY_TEXTS_ID, null)
                val savedBuzz = saved.getInt(KEY_TEXTS_BUZZ, BUZZ_NORMAL)
                // the usual case: the channel made for this buzz is there
                if (savedId != null && savedBuzz == buzz && manager.getNotificationChannel(savedId) != null) return savedId

                // the channels for texts there now (not a conversation's own one, which Android makes from one of them)
                val existing = manager.notificationChannels.filter { isTextsChannel(it) }
                // The one in use until now: the one noted. Before one was noted (the first time after an update), the
                // old way's: the buzz's own, else the plain one, else the first. But one with the user's own sound comes
                // first: the old way made a buzz's own channel with the phone's sound and left the user's sound on the
                // plain one, which would otherwise be lost.
                val oldOrder = existing.filter { it.id.startsWith(DEFAULT_PREFIX) } +
                    existing.filter { it.id == NOTIFICATION_CHANNEL_ID } +
                    existing.filter { !it.id.startsWith(DEFAULT_PREFIX) && it.id != NOTIFICATION_CHANNEL_ID }
                val current = existing.firstOrNull { it.id == savedId }
                    ?: oldOrder.firstOrNull { hasOwnSound(it) }
                    ?: oldOrder.firstOrNull()
                val currentBuzz = current?.let { channel ->
                    when {
                        channel.id == savedId -> savedBuzz
                        channel.id == NOTIFICATION_CHANNEL_ID -> BUZZ_NORMAL
                        channel.id.startsWith(DEFAULT_PREFIX) -> channel.id.removePrefix(DEFAULT_PREFIX).toIntOrNull()
                        else -> null
                    }
                }
                val keep = if (current != null && currentBuzz == buzz) current.id else makeTextsChannel(context, buzz, current)
                saved.edit().putString(KEY_TEXTS_ID, keep).putInt(KEY_TEXTS_BUZZ, buzz).apply()
                // one channel for texts in the phone's settings: the others go, now that what was set on them came along
                existing.filter { it.id != keep }.forEach { manager.deleteNotificationChannel(it.id) }
                // chats with their own sound but not their own buzz buzz like all texts
                try {
                    PersonSounds(context).followDefaultBuzz()
                } catch (e: Exception) {
                    ReceiveProblems.note(context, "chat-channels-buzz", e)
                }
                return keep
            }
        }

        /** A new channel for texts with [buzz], taking along what was set on [from]. */
        private fun makeTextsChannel(context: Context, buzz: Int, from: NotificationChannel?): String {
            val prefs = textsPrefs(context)
            // a name never used before: Android brings back a deleted channel's old settings when its name is used again
            val number = maxOf(System.currentTimeMillis(), prefs.getLong(KEY_TEXTS_LAST, 0L) + 1)
            prefs.edit().putLong(KEY_TEXTS_LAST, number).apply()
            val id = TEXTS_PREFIX + number
            val chosen: Pair<Uri?, AudioAttributes?> = if (from != null) {
                from.sound to from.audioAttributes
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) to null
            }
            makeChannel(context, id, context.getString(R.string.channel_received_sms), buzz, from, chosen.first, chosen.second)
            return id
        }

        /** When the channel for texts couldn't be sorted out: the one noted if it is there, else the plain old one. */
        private fun fallbackTextsChannel(context: Context): String {
            return try {
                val manager = context.notificationManager
                val saved = textsPrefs(context).getString(KEY_TEXTS_ID, null)
                if (saved != null && manager.getNotificationChannel(saved) != null) return saved
                if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                    val usual = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    val name = context.getString(R.string.channel_received_sms)
                    manager.createNotificationChannel(newChannel(context, NOTIFICATION_CHANNEL_ID, name, BUZZ_NORMAL, null, usual, null))
                }
                NOTIFICATION_CHANNEL_ID
            } catch (_: Exception) {
                NOTIFICATION_CHANNEL_ID
            }
        }

        /** A sound the user picked in the phone's settings: not the phone's own notification sound, and not silent. */
        private fun hasOwnSound(channel: NotificationChannel): Boolean {
            val sound = channel.sound ?: return false
            return sound != android.provider.Settings.System.DEFAULT_NOTIFICATION_URI &&
                sound != RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }

        /** One of the channels for texts from chats without their own sound (old ones too), not a conversation's own. */
        private fun isTextsChannel(channel: NotificationChannel): Boolean {
            val id: String = channel.id ?: return false
            val forTexts = id == NOTIFICATION_CHANNEL_ID || id.startsWith(DEFAULT_PREFIX) || id.startsWith(TEXTS_PREFIX)
            val conversation = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && channel.conversationId != null
            return forTexts && !conversation
        }

        /** The sound texts have now (it may have been changed in the phone's settings), else the phone's own. */
        private fun textsSound(context: Context): Pair<Uri?, AudioAttributes?> {
            val texts = try {
                context.notificationManager.getNotificationChannel(defaultChannel(context))
            } catch (_: Exception) {
                null
            }
            return if (texts != null) {
                texts.sound to texts.audioAttributes
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) to null
            }
        }

        /**
         * Makes notification channel [id], called [name], with [buzz]'s pattern and [tone] (null: silent; [audio]:
         * how it plays, the usual way for a notification when null). What was set on [from] in the phone's settings
         * comes along where Android lets an app set it: how much it may interrupt, the light, the lock screen, Do Not
         * Disturb and the dot on the app icon. If the phone won't take the channel with all that, it gets one with the
         * usual settings, so texts never go to a channel that isn't there.
         */
        private fun makeChannel(
            context: Context,
            id: String,
            name: CharSequence,
            buzz: Int,
            from: NotificationChannel?,
            tone: Uri?,
            audio: AudioAttributes?,
        ) {
            val manager = context.notificationManager
            try {
                manager.createNotificationChannel(newChannel(context, id, name, buzz, from, tone, audio))
            } catch (e: Exception) {
                ReceiveProblems.note(context, "channel-copy", e)
                val usual = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                manager.createNotificationChannel(newChannel(context, id, name, buzz, null, usual, null))
            }
        }

        private fun newChannel(
            context: Context,
            id: String,
            name: CharSequence,
            buzz: Int,
            from: NotificationChannel?,
            tone: Uri?,
            audio: AudioAttributes?,
        ): NotificationChannel {
            val importance = from?.importance?.takeIf { it in NotificationManager.IMPORTANCE_NONE..NotificationManager.IMPORTANCE_MAX }
                ?: NotificationManager.IMPORTANCE_HIGH
            return NotificationChannel(id, name, importance).apply {
                if (from != null) {
                    description = from.description
                    enableLights(from.shouldShowLights())
                    if (from.lightColor != 0) lightColor = from.lightColor
                    lockscreenVisibility = from.lockscreenVisibility
                    setBypassDnd(from.canBypassDnd())
                    setShowBadge(from.canShowBadge())
                } else {
                    enableLights(true)
                    setBypassDnd(false)
                }
                if (tone == null) setSound(null, null) else setSound(tone, audio ?: notificationAudio())
                // the buzz is the one thing a new channel is made for: always the one picked
                val pattern = patternFor(context, buzz)
                if (pattern == null) {
                    enableVibration(false)
                } else {
                    enableVibration(true)
                    if (pattern.isNotEmpty()) vibrationPattern = pattern
                }
            }
        }

        private fun notificationAudio(): AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_NOTIFICATION)
            .build()

        private fun textsPrefs(context: Context) = context.applicationContext.getSharedPreferences(TEXTS_PREFS, Context.MODE_PRIVATE)

        /** Keeps a chat's channel and the channel for texts from being made twice at once (a text arriving, a setting changing). */
        private val LOCK = Any()

        private const val PREFS = "person_sounds"
        private const val KEY_CHANNEL = "channel_"
        private const val KEY_SOUND = "sound_"
        private const val KEY_BUZZ = "buzz_"
        private const val KEY_VERSION = "version_"
        /** The buzz a chat's channel was made with. */
        private const val KEY_MADE = "made_"

        /** The channel for texts from chats without their own sound: which one, and the buzz it was made for. */
        private const val TEXTS_PREFS = "texts_channel"
        private const val KEY_TEXTS_ID = "id"
        private const val KEY_TEXTS_BUZZ = "buzz"
        private const val KEY_TEXTS_LAST = "last"
        private const val TEXTS_PREFIX = "texts_received_"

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
            val pattern = patternFor(context, buzz) ?: return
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
