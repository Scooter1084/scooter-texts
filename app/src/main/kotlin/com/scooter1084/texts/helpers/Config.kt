package com.scooter1084.texts.helpers

import android.content.Context
import org.fossify.commons.helpers.BaseConfig
import com.scooter1084.texts.extensions.getDefaultKeyboardHeight
import com.scooter1084.texts.models.Conversation

class Config(context: Context) : BaseConfig(context) {
    companion object {
        const val DEFAULT_UNDO_SEND_SECONDS = 5
        fun newInstance(context: Context) = Config(context)
    }

    fun saveUseSIMIdAtNumber(number: String, SIMId: Int) {
        prefs.edit().putInt(USE_SIM_ID_PREFIX + number, SIMId).apply()
    }

    fun getUseSIMIdAtNumber(number: String) = prefs.getInt(USE_SIM_ID_PREFIX + number, 0)

    /** Bedtime quiet (see Bedtime): off until switched on. Times are minutes after midnight. */
    var bedtimeQuiet: Boolean
        get() = prefs.getBoolean("scooter_bedtime_quiet", false)
        set(on) = prefs.edit().putBoolean("scooter_bedtime_quiet", on).apply()

    var bedtimeStart: Int
        get() = prefs.getInt("scooter_bedtime_start", Bedtime.DEFAULT_START)
        set(minute) = prefs.edit().putInt("scooter_bedtime_start", minute).apply()

    var bedtimeEnd: Int
        get() = prefs.getInt("scooter_bedtime_end", Bedtime.DEFAULT_END)
        set(minute) = prefs.edit().putInt("scooter_bedtime_end", minute).apply()

    /** At bedtime, pinned chats (the Favorites) still ring. On unless switched off. */
    var bedtimePinnedRing: Boolean
        get() = prefs.getBoolean("scooter_bedtime_pinned_ring", true)
        set(on) = prefs.edit().putBoolean("scooter_bedtime_pinned_ring", on).apply()

    /** The chat list's pills: Unread only (true) or All chats; the app opens on the one last chosen. */
    var chatListUnreadOnly: Boolean
        get() = prefs.getBoolean("chat_list_unread_only", false)
        set(unreadOnly) = prefs.edit().putBoolean("chat_list_unread_only", unreadOnly).apply()

    var showCharacterCounter: Boolean
        get() = prefs.getBoolean(SHOW_CHARACTER_COUNTER, false)
        set(showCharacterCounter) = prefs.edit()
            .putBoolean(SHOW_CHARACTER_COUNTER, showCharacterCounter).apply()

    var useSimpleCharacters: Boolean
        get() = prefs.getBoolean(USE_SIMPLE_CHARACTERS, false)
        set(useSimpleCharacters) = prefs.edit()
            .putBoolean(USE_SIMPLE_CHARACTERS, useSimpleCharacters).apply()

    var sendOnEnter: Boolean
        get() = prefs.getBoolean(SEND_ON_ENTER, false)
        set(sendOnEnter) = prefs.edit().putBoolean(SEND_ON_ENTER, sendOnEnter).apply()

    var enableDeliveryReports: Boolean
        get() = prefs.getBoolean(ENABLE_DELIVERY_REPORTS, false)
        set(enableDeliveryReports) = prefs.edit()
            .putBoolean(ENABLE_DELIVERY_REPORTS, enableDeliveryReports).apply()

    var sendLongMessageMMS: Boolean
        get() = prefs.getBoolean(SEND_LONG_MESSAGE_MMS, false)
        set(sendLongMessageMMS) = prefs.edit().putBoolean(SEND_LONG_MESSAGE_MMS, sendLongMessageMMS)
            .apply()

    var sendGroupMessageMMS: Boolean
        get() = prefs.getBoolean(SEND_GROUP_MESSAGE_MMS, false)
        set(sendGroupMessageMMS) = prefs.edit()
            .putBoolean(SEND_GROUP_MESSAGE_MMS, sendGroupMessageMMS).apply()

    val isGroupMessageMmsPreferenceResolved: Boolean
        get() = prefs.contains(SEND_GROUP_MESSAGE_MMS)

    var lockScreenVisibilitySetting: Int
        get() = prefs.getInt(LOCK_SCREEN_VISIBILITY, LOCK_SCREEN_SENDER_MESSAGE)
        set(lockScreenVisibilitySetting) = prefs.edit()
            .putInt(LOCK_SCREEN_VISIBILITY, lockScreenVisibilitySetting).apply()

    var mmsFileSizeLimit: Long
        get() = prefs.getLong(MMS_FILE_SIZE_LIMIT, FILE_SIZE_200_KB)
        set(mmsFileSizeLimit) = prefs.edit().putLong(MMS_FILE_SIZE_LIMIT, mmsFileSizeLimit).apply()

    var pinnedConversations: Set<String>
        get() = prefs.getStringSet(PINNED_CONVERSATIONS, HashSet<String>())!!
        set(pinnedConversations) = prefs.edit()
            .putStringSet(PINNED_CONVERSATIONS, pinnedConversations).apply()

    fun addPinnedConversationByThreadId(threadId: Long) {
        pinnedConversations = pinnedConversations.plus(threadId.toString())
    }

    fun addPinnedConversations(conversations: List<Conversation>) {
        pinnedConversations = pinnedConversations.plus(conversations.map { it.threadId.toString() })
    }

    fun removePinnedConversationByThreadId(threadId: Long) {
        pinnedConversations = pinnedConversations.minus(threadId.toString())
    }

    fun removePinnedConversations(conversations: List<Conversation>) {
        pinnedConversations =
            pinnedConversations.minus(conversations.map { it.threadId.toString() })
    }

    var blockedKeywords: Set<String>
        get() = prefs.getStringSet(BLOCKED_KEYWORDS, HashSet<String>())!!
        set(blockedKeywords) = prefs.edit().putStringSet(BLOCKED_KEYWORDS, blockedKeywords).apply()

    fun addBlockedKeyword(keyword: String) {
        blockedKeywords = blockedKeywords.plus(keyword)
    }

    fun removeBlockedKeyword(keyword: String) {
        blockedKeywords = blockedKeywords.minus(keyword)
    }

    var exportSms: Boolean
        get() = prefs.getBoolean(EXPORT_SMS, true)
        set(exportSms) = prefs.edit().putBoolean(EXPORT_SMS, exportSms).apply()

    var exportMms: Boolean
        get() = prefs.getBoolean(EXPORT_MMS, true)
        set(exportMms) = prefs.edit().putBoolean(EXPORT_MMS, exportMms).apply()

    var importSms: Boolean
        get() = prefs.getBoolean(IMPORT_SMS, true)
        set(importSms) = prefs.edit().putBoolean(IMPORT_SMS, importSms).apply()

    var importMms: Boolean
        get() = prefs.getBoolean(IMPORT_MMS, true)
        set(importMms) = prefs.edit().putBoolean(IMPORT_MMS, importMms).apply()

    var wasDbCleared: Boolean
        get() = prefs.getBoolean(WAS_DB_CLEARED, false)
        set(wasDbCleared) = prefs.edit().putBoolean(WAS_DB_CLEARED, wasDbCleared).apply()

    var keyboardHeight: Int
        get() = prefs.getInt(SOFT_KEYBOARD_HEIGHT, context.getDefaultKeyboardHeight())
        set(keyboardHeight) = prefs.edit().putInt(SOFT_KEYBOARD_HEIGHT, keyboardHeight).apply()

    var useRecycleBin: Boolean
        get() = prefs.getBoolean(USE_RECYCLE_BIN, true)
        set(useRecycleBin) = prefs.edit().putBoolean(USE_RECYCLE_BIN, useRecycleBin).apply()

    var lastRecycleBinCheck: Long
        get() = prefs.getLong(LAST_RECYCLE_BIN_CHECK, 0L)
        set(lastRecycleBinCheck) = prefs.edit().putLong(LAST_RECYCLE_BIN_CHECK, lastRecycleBinCheck)
            .apply()

    var isArchiveAvailable: Boolean
        get() = prefs.getBoolean(IS_ARCHIVE_AVAILABLE, true)
        set(isArchiveAvailable) = prefs.edit().putBoolean(IS_ARCHIVE_AVAILABLE, isArchiveAvailable)
            .apply()

    var customNotifications: Set<String>
        get() = prefs.getStringSet(CUSTOM_NOTIFICATIONS, HashSet<String>())!!
        set(customNotifications) = prefs.edit()
            .putStringSet(CUSTOM_NOTIFICATIONS, customNotifications).apply()

    fun addCustomNotificationsByThreadId(threadId: Long) {
        customNotifications = customNotifications.plus(threadId.toString())
    }

    fun removeCustomNotificationsByThreadId(threadId: Long) {
        customNotifications = customNotifications.minus(threadId.toString())
    }

    var lastBlockedKeywordExportPath: String
        get() = prefs.getString(LAST_BLOCKED_KEYWORD_EXPORT_PATH, "")!!
        set(lastBlockedNumbersExportPath) = prefs.edit()
            .putString(LAST_BLOCKED_KEYWORD_EXPORT_PATH, lastBlockedNumbersExportPath).apply()

    var keepConversationsArchived: Boolean
        get() = prefs.getBoolean(KEEP_CONVERSATIONS_ARCHIVED, false)
        set(keepConversationsArchived) = prefs.edit()
            .putBoolean(KEEP_CONVERSATIONS_ARCHIVED, keepConversationsArchived).apply()

    // Scooter look (see ScooterLook.kt)
    /** Which version of the starting colours has been put on (see ColorThemes.applyDefaultOnce). */
    var colorLookVersion: Int
        get() = prefs.getInt("scooter_color_look_version", 0)
        set(value) = prefs.edit().putInt("scooter_color_look_version", value).apply()

    var scooterLookApplied: Boolean
        get() = prefs.getBoolean("scooter_look_applied", false)
        set(value) = prefs.edit().putBoolean("scooter_look_applied", value).apply()

    /** Seconds a text waits before it is sent, so it can be taken back. 0 switches this off. */
    /** The "tap the photo to crop or turn it" tip has been shown once. */
    var photoEditHintShown: Boolean
        get() = prefs.getBoolean("scooter_photo_edit_hint_shown", false)
        set(value) = prefs.edit().putBoolean("scooter_photo_edit_hint_shown", value).apply()

    /** Tapping a text's notification opens the chat in a pop-up window instead of the whole app. */
    /** The buzz for chats without their own: one of PersonSounds' BUZZ_ values. */
    var defaultBuzz: Int
        get() = prefs.getInt("scooter_default_buzz", 0)
        set(value) = prefs.edit().putInt("scooter_default_buzz", value).apply()

    var openTextsInPopup: Boolean
        get() = prefs.getBoolean("scooter_open_texts_in_popup", true)
        set(value) = prefs.edit().putBoolean("scooter_open_texts_in_popup", value).apply()

    var undoSendSeconds: Int
        get() = prefs.getInt("scooter_undo_send_seconds", DEFAULT_UNDO_SEND_SECONDS)
        set(value) = prefs.edit().putInt("scooter_undo_send_seconds", value).apply()

    /** The emoji offered when reacting to a text, with a space between each. */
    var quickReactions: String
        get() = prefs.getString("scooter_quick_reactions", Reactions.DEFAULT_QUICK_SET)!!
        set(value) = prefs.edit().putString("scooter_quick_reactions", value).apply()

    /** When a text with a sign-in code arrives, put the code on the clipboard straight away. */
    /** A row of favourite people as big round photos above the chat list. Off until switched on. */
    /** Scooter Household may send texts after a spoken "yes" (it can always save drafts). */
    var householdMaySend: Boolean
        get() = prefs.getBoolean("scooter_household_may_send", true)
        set(value) = prefs.edit().putBoolean("scooter_household_may_send", value).apply()

    var showFavourites: Boolean
        get() = prefs.getBoolean("scooter_show_favourites", false)
        set(value) = prefs.edit().putBoolean("scooter_show_favourites", value).apply()

    /** Favourites row: #1 on the left (left hand) instead of on the right. */
    var favouritesLeftHand: Boolean
        get() = prefs.getBoolean("scooter_favourites_left_hand", false)
        set(value) = prefs.edit().putBoolean("scooter_favourites_left_hand", value).apply()

    var autoCopyCodes: Boolean
        get() = prefs.getBoolean("scooter_auto_copy_codes", true)
        set(value) = prefs.edit().putBoolean("scooter_auto_copy_codes", value).apply()

    /** Texts from strangers that look like junk go to the Spam folder without a notification. */
    var filterSpam: Boolean
        get() = prefs.getBoolean("scooter_filter_spam", true)
        set(value) = prefs.edit().putBoolean("scooter_filter_spam", value).apply()

    /** Sign-in code texts delete themselves a day after they arrive (starred ones are kept). */
    var cleanUpCodes: Boolean
        get() = prefs.getBoolean("scooter_clean_up_codes", true)
        set(value) = prefs.edit().putBoolean("scooter_clean_up_codes", value).apply()

    /** The keyboard is asked not to learn what is typed in every chat, not just locked and hidden ones. */
    var privateTypingEverywhere: Boolean
        get() = prefs.getBoolean("scooter_private_typing_everywhere", false)
        set(value) = prefs.edit().putBoolean("scooter_private_typing_everywhere", value).apply()

    /** Offer to delete texts older than [cleanUpOldMonths] (never on its own: the user always says yes first). */
    var cleanUpOld: Boolean
        get() = prefs.getBoolean("scooter_clean_up_old", false)
        set(value) = prefs.edit().putBoolean("scooter_clean_up_old", value).apply()

    var cleanUpOldMonths: Int
        get() = prefs.getInt("scooter_clean_up_old_months", 12)
        set(value) = prefs.edit().putInt("scooter_clean_up_old_months", value).apply()

    /** A stamp of the What's new notes last checked; a changed page means there may be new notes. */
    var whatsNewSeenNotes: String
        get() = prefs.getString("scooter_whats_new_seen_notes", "").orEmpty()
        set(value) = prefs.edit().putString("scooter_whats_new_seen_notes", value).apply()

    var whatsNewSeenVersion: Int
        get() = prefs.getInt("scooter_whats_new_seen_version", 0)
        set(value) = prefs.edit().putInt("scooter_whats_new_seen_version", value).apply()
}
