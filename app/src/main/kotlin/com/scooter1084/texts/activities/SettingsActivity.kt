package com.scooter1084.texts.activities

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.activities.ManageBlockedNumbersActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.SecurityDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getBlockedNumbers
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.DATE_FORMAT_EIGHT
import org.fossify.commons.helpers.DATE_FORMAT_FIVE
import org.fossify.commons.helpers.DATE_FORMAT_FOUR
import org.fossify.commons.helpers.DATE_FORMAT_ONE
import org.fossify.commons.helpers.DATE_FORMAT_SEVEN
import org.fossify.commons.helpers.DATE_FORMAT_SIX
import org.fossify.commons.helpers.DATE_FORMAT_THREE
import org.fossify.commons.helpers.DATE_FORMAT_TWO
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PROTECTION_FINGERPRINT
import org.fossify.commons.helpers.SHOW_ALL_TABS
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isQPlus
import org.fossify.commons.helpers.isTiramisuPlus
import com.scooter1084.texts.helpers.AutoBackup
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.dialogs.ExportMessagesDialog
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.emptyMessagesRecycleBin
import com.scooter1084.texts.extensions.launchChatLook
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.helpers.AutoReply
import com.scooter1084.texts.helpers.Bedtime
import com.scooter1084.texts.helpers.FILE_SIZE_100_KB
import com.scooter1084.texts.helpers.FILE_SIZE_1_MB
import com.scooter1084.texts.helpers.FILE_SIZE_200_KB
import com.scooter1084.texts.helpers.FILE_SIZE_2_MB
import com.scooter1084.texts.helpers.FILE_SIZE_300_KB
import com.scooter1084.texts.helpers.FILE_SIZE_600_KB
import com.scooter1084.texts.helpers.FILE_SIZE_NONE
import com.scooter1084.texts.helpers.LOCK_SCREEN_NOTHING
import com.scooter1084.texts.helpers.LOCK_SCREEN_SENDER
import com.scooter1084.texts.helpers.LOCK_SCREEN_SENDER_MESSAGE
import com.scooter1084.texts.helpers.PersonSounds
import com.scooter1084.texts.helpers.MessagesImporter
import com.scooter1084.texts.helpers.PillSheet
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.Reactions
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.showScooterWhatsNew
import java.util.Calendar
import java.util.Locale

/**
 * Settings, as friendly cards of big rows and pills. Every change is saved straight away.
 * Groups: Look, Sending, Notifications, Helpers, Privacy and spam, Archive and bin, Backup, About.
 */
class SettingsActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private var blockedNumbersAtPause = -1
    private var recycleBinMessages = -1
    private val messagesFileType = "application/json"
    private val messageImportFileTypes = buildList {
        add("application/json")
        add("application/xml")
        add("text/xml")
        if (!isQPlus()) {
            add("application/octet-stream")
        }
    }

    private val getContent =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                MessagesImporter(this).importMessages(uri)
            }
        }

    private var exportMessagesDialog: ExportMessagesDialog? = null

    private val saveDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument(messagesFileType)) { uri ->
            if (uri != null) {
                toast(org.fossify.commons.R.string.exporting)
                exportMessagesDialog?.exportMessages(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.settings_title)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
        build()
        countRecycleBin()

        if (blockedNumbersAtPause != -1 && blockedNumbersAtPause != getBlockedNumbers().hashCode()) {
            refreshConversations()
        }
    }

    override fun onPause() {
        super.onPause()
        blockedNumbersAtPause = getBlockedNumbers().hashCode()
    }

    /** Which settings page this is: null for the home page of big pills, or one of the SECTION_ names. */
    private val section by lazy { intent.getStringExtra(EXTRA_SECTION) }

    private fun openSection(name: String) {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(EXTRA_SECTION, name))
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        val name = section
        // an unknown page name (say, from an older version) just shows the start page
        if (name == null || (SECTIONS.none { it.name == name } && name != SECTION_SENDING_MORE)) buildHome(ui, holder) else buildSection(ui, holder, name)
    }

    /** The home page: one big pill per part of the settings, each opening its own short page. */
    private fun buildHome(ui: PillUi, holder: LinearLayout) {
        binding.scooterCardsToolbar.title = getString(R.string.settings_title)
        val top = ui.card(holder)
        ui.row(top, getString(R.string.security_checkup), getString(R.string.security_checkup_detail)) {
            startActivity(Intent(this, SecurityCheckupActivity::class.java))
        }
        val parts = ui.card(holder)
        SECTIONS.forEach { part ->
            ui.row(parts, getString(part.title), getString(part.detail)) { openSection(part.name) }
        }
    }

    private fun buildSection(ui: PillUi, holder: LinearLayout, name: String) {
        val title = SECTIONS.firstOrNull { it.name == name }?.title ?: R.string.sending_more
        binding.scooterCardsToolbar.title = getString(title)

        fun onOff(card: LinearLayout, label: Int, detail: Int?, isOn: Boolean, change: (Boolean) -> Unit) =
            ui.toggle(
                parent = card,
                label = getString(label),
                detail = detail?.let { getString(it) },
                isOn = isOn,
                onText = getString(R.string.setting_on),
                offText = getString(R.string.setting_off),
            ) {
                change(it)
                build()
            }

        val card = ui.card(holder)
        when (name) {
            SECTION_LOOK -> {
                ui.row(card, getString(R.string.chat_look_all_chats), getString(R.string.chat_look_all_chats_detail)) { launchChatLook(0L) }
                ui.row(card, getString(R.string.app_colors), getString(R.string.app_colors_detail)) {
                    startActivity(Intent(this, AppColorsActivity::class.java))
                }
                ui.caption(card, getString(R.string.app_text_size))
                val sizes = listOf(FONT_SIZE_SMALL, FONT_SIZE_MEDIUM, FONT_SIZE_LARGE, FONT_SIZE_EXTRA_LARGE)
                val sizeNames = listOf(
                    org.fossify.commons.R.string.small,
                    org.fossify.commons.R.string.medium,
                    org.fossify.commons.R.string.large,
                    org.fossify.commons.R.string.extra_large,
                ).map { getString(it) }
                ui.choices(card, sizeNames, sizes.indexOf(config.fontSize)) {
                    config.fontSize = sizes[it]
                    build()
                }
                // each pill shows the same sample day and time the way it would look
                val sample = Calendar.getInstance().apply {
                    set(Calendar.MONTH, Calendar.FEBRUARY)
                    set(Calendar.DAY_OF_MONTH, SAMPLE_DAY)
                    set(Calendar.HOUR_OF_DAY, SAMPLE_HOUR)
                    set(Calendar.MINUTE, SAMPLE_MINUTE)
                }
                ui.caption(card, getString(R.string.dates_look_like))
                ui.choices(card, DATE_CHOICES.map { DateFormat.format(it, sample).toString() }, DATE_CHOICES.indexOf(config.dateFormat)) {
                    config.dateFormat = DATE_CHOICES[it]
                    refreshConversations()
                    build()
                }
                ui.caption(card, getString(R.string.times_look_like))
                val clocks = listOf(TIME_12_HOUR, TIME_24_HOUR).map { DateFormat.format(it, sample).toString() }
                ui.choices(card, clocks, if (config.use24HourFormat) 1 else 0) {
                    config.use24HourFormat = it == 1
                    refreshConversations()
                    build()
                }
                if (isTiramisuPlus()) {
                    ui.row(card, getString(org.fossify.commons.R.string.language), value = Locale.getDefault().displayLanguage) {
                        launchChangeAppLanguageIntent()
                    }
                }
            }

            SECTION_SENDING -> {
                ui.caption(card, getString(R.string.undo_send_title), getString(R.string.undo_send_detail))
                fun undoLabel(seconds: Int) = if (seconds <= 0) getString(R.string.undo_send_off) else getString(R.string.undo_send_seconds, seconds)
                ui.choices(card, UNDO_SEND_CHOICES.map { undoLabel(it) }, UNDO_SEND_CHOICES.indexOf(config.undoSendSeconds)) {
                    config.undoSendSeconds = UNDO_SEND_CHOICES[it]
                    build()
                }
                // the emoji go on their own line under the label, so a long set is never cut off
                val reactions = listOf(getString(R.string.quick_reactions_detail), config.quickReactions).filter { it.isNotBlank() }
                ui.row(card, getString(R.string.quick_reactions_title), reactions.joinToString("\n")) {
                    askQuickReactions()
                }
                onOff(card, R.string.send_on_enter_short, null, config.sendOnEnter) { config.sendOnEnter = it }
                onOff(card, R.string.show_counter_short, null, config.showCharacterCounter) { config.showCharacterCounter = it }
                ui.row(card, getString(R.string.picture_size_short), value = getMMSFileLimitText()) { pickMmsLimit() }
                onOff(card, R.string.household_may_send, R.string.household_may_send_detail, config.householdMaySend) {
                    config.householdMaySend = it
                }
                ui.row(card, getString(R.string.sending_more), getString(R.string.sending_more_detail)) { openSection(SECTION_SENDING_MORE) }
            }

            SECTION_SENDING_MORE -> {
                onOff(card, R.string.simple_letters_short, R.string.simple_letters_detail, config.useSimpleCharacters) { config.useSimpleCharacters = it }
                onOff(card, R.string.delivery_reports_short, null, config.enableDeliveryReports) { config.enableDeliveryReports = it }
                onOff(card, R.string.long_as_mms_short, R.string.long_as_mms_detail, config.sendLongMessageMMS) { config.sendLongMessageMMS = it }
                onOff(card, R.string.group_as_mms_short, R.string.group_as_mms_detail, config.sendGroupMessageMMS) { config.sendGroupMessageMMS = it }
            }

            SECTION_NOTIFICATIONS -> {
                ui.row(card, getString(R.string.notification_sound_short), getString(R.string.notification_sound_detail)) {
                    launchCustomizeNotificationsIntent()
                }
                ui.caption(card, getString(R.string.default_buzz))
                val buzzes = PersonSounds.choices(this)
                // tapping a buzz plays it, so you can feel it, and picks it. Its channel is made straight away, with the
                // sound and the rest picked in "Sound, vibration and pop-ups", and the old one goes (see PersonSounds)
                ui.choices(card, buzzes.map { it.second }, buzzes.indexOfFirst { it.first == config.defaultBuzz }) {
                    PersonSounds.tryOut(this, buzzes[it].first)
                    config.defaultBuzz = buzzes[it].first
                    PersonSounds.forgetOldDefaults(applicationContext)
                    build()
                }
                ui.button(card, getString(R.string.make_buzz_open)) { startActivity(BuzzMakerActivity.forAllTexts(this)) }
                ui.note(card, getString(R.string.own_buzz_hint))
                ui.caption(card, getString(R.string.lock_screen_show))
                val lockChoices = listOf(LOCK_SCREEN_SENDER_MESSAGE, LOCK_SCREEN_SENDER, LOCK_SCREEN_NOTHING)
                val lockNames = listOf(R.string.lock_name_and_text, R.string.lock_name_only, R.string.lock_nothing).map { getString(it) }
                ui.choices(card, lockNames, lockChoices.indexOf(config.lockScreenVisibilitySetting)) {
                    config.lockScreenVisibilitySetting = lockChoices[it]
                    build()
                }
                if (config.lockScreenVisibilitySetting != LOCK_SCREEN_SENDER_MESSAGE) {
                    // the app can't hide words on the lock screen by itself: the phone's own setting decides
                    ui.note(card, getString(R.string.lock_screen_show_note))
                    ui.button(card, getString(R.string.open_phone_notification_settings)) { openPhoneNotificationSettings() }
                }
                onOff(card, R.string.open_in_popup, R.string.open_in_popup_detail, config.openTextsInPopup) { config.openTextsInPopup = it }
                // bedtime: texts come in without a sound for a set time each night (pinned chats can still ring)
                onOff(card, R.string.bedtime_quiet, R.string.bedtime_quiet_detail, config.bedtimeQuiet) { config.bedtimeQuiet = it }
                if (config.bedtimeQuiet) {
                    ui.row(card, getString(R.string.bedtime_from), value = Bedtime.label(this, config.bedtimeStart)) { pickBedtime(start = true) }
                    ui.row(card, getString(R.string.bedtime_until), value = Bedtime.label(this, config.bedtimeEnd)) { pickBedtime(start = false) }
                    onOff(card, R.string.bedtime_pinned_ring, R.string.bedtime_pinned_ring_detail, config.bedtimePinnedRing) {
                        config.bedtimePinnedRing = it
                    }
                }
            }

            SECTION_HELPERS -> {
                val autoReply = AutoReply(applicationContext)
                val autoReplyState = getString(if (autoReply.isOn) R.string.setting_on else R.string.setting_off)
                ui.row(card, getString(R.string.auto_reply), getString(R.string.auto_reply_detail), value = autoReplyState) {
                    startActivity(Intent(this, AutoReplyActivity::class.java))
                }
                ui.row(card, getString(R.string.read_it_voice), getString(R.string.read_it_voice_detail)) {
                    startActivity(Intent(this, ReadItVoiceActivity::class.java))
                }
                ui.row(card, getString(R.string.watch), getString(R.string.watch_detail)) {
                    startActivity(Intent(this, WatchActivity::class.java))
                }
            }

            SECTION_CHAT_LIST -> {
                onOff(card, R.string.favourites_row, R.string.favourites_row_detail, config.showFavourites) { config.showFavourites = it }
                if (config.showFavourites) {
                    ui.caption(card, getString(R.string.favourites_hand))
                    ui.choices(card, listOf(getString(R.string.favourites_right_hand), getString(R.string.favourites_left_hand)), if (config.favouritesLeftHand) 1 else 0) {
                        config.favouritesLeftHand = it == 1
                        build()
                    }
                }
                ui.row(card, getString(R.string.swipes), getString(R.string.swipes_detail)) {
                    startActivity(Intent(this, SwipesActivity::class.java))
                }
            }

            SECTION_PRIVACY -> {
                ui.toggle(
                    parent = card,
                    label = getString(R.string.lock_whole_app),
                    detail = getString(R.string.lock_whole_app_detail),
                    isOn = config.isAppPasswordProtectionOn,
                    onText = getString(R.string.setting_on),
                    offText = getString(R.string.setting_off),
                ) { changeAppLock() }
                onOff(card, R.string.filter_spam, R.string.filter_spam_detail, config.filterSpam) { config.filterSpam = it }
                onOff(card, R.string.auto_copy_codes, R.string.auto_copy_codes_detail, config.autoCopyCodes) { config.autoCopyCodes = it }
                ui.caption(card, getString(R.string.private_typing), getString(R.string.private_typing_detail))
                val typingNames = listOf(R.string.private_typing_locked_only, R.string.private_typing_everywhere).map { getString(it) }
                ui.choices(card, typingNames, if (config.privateTypingEverywhere) 1 else 0) {
                    config.privateTypingEverywhere = it == 1
                    build()
                }
                ui.row(card, getString(R.string.blocked_numbers_short)) {
                    startActivity(Intent(this, ManageBlockedNumbersActivity::class.java))
                }
                ui.row(card, getString(R.string.blocked_words_short), getString(R.string.blocked_words_detail)) {
                    startActivity(Intent(this, ManageBlockedKeywordsActivity::class.java))
                }
            }

            SECTION_OLD -> {
                onOff(card, R.string.keep_archived_short, R.string.keep_archived_detail, config.keepConversationsArchived) {
                    config.keepConversationsArchived = it
                }
                onOff(card, R.string.recycle_bin_short, R.string.recycle_bin_detail, config.useRecycleBin) { config.useRecycleBin = it }
                // switched off, the bin only stops taking texts deleted from now on: what is in it can still be emptied
                if (config.useRecycleBin || recycleBinMessages > 0) {
                    val count = if (recycleBinMessages < 0) null else recycleBinMessages.toString()
                    ui.row(card, getString(R.string.empty_bin), value = count) { emptyRecycleBin() }
                }
            }

            SECTION_BACKUP -> {
                ui.row(card, getString(R.string.save_backup), getString(R.string.save_backup_detail)) {
                    exportMessagesDialog = ExportMessagesDialog(this) { fileName ->
                        saveDocument.launch("$fileName.json")
                    }
                }
                ui.row(card, getString(R.string.restore_backup), getString(R.string.restore_backup_detail)) {
                    getContent.launch(messageImportFileTypes.toTypedArray())
                }
                val weekly = AutoBackup(applicationContext).isOn
                ui.row(
                    card,
                    getString(R.string.weekly_backup),
                    getString(R.string.weekly_backup_detail),
                    getString(if (weekly) R.string.setting_on else R.string.setting_off),
                ) { startActivity(Intent(this, AutoBackupActivity::class.java)) }
                ui.row(card, getString(R.string.storage_saver), getString(R.string.storage_saver_detail)) {
                    startActivity(Intent(this, StorageSaverActivity::class.java))
                }
                // beside Storage saver: both make room by clearing out old things
                ui.row(card, getString(R.string.clean_up_title), getString(R.string.clean_up_row_detail), getString(if (config.cleanUpOld) R.string.setting_on else R.string.setting_off)) {
                    startActivity(Intent(this, CleanUpActivity::class.java))
                }
            }

            SECTION_ABOUT -> {
                ui.row(card, getString(R.string.scooter_whats_new)) { showScooterWhatsNew(all = true) }
                ui.row(card, getString(R.string.about_title)) { startActivity(Intent(this, AboutScooterActivity::class.java)) }
            }
        }
    }

    /** Bedtime quiet's start ([start]) or end time, on the phone's own clock picker. */
    private fun pickBedtime(start: Boolean) {
        val current = if (start) config.bedtimeStart else config.bedtimeEnd
        android.app.TimePickerDialog(
            this,
            { _, hour, minute ->
                if (start) config.bedtimeStart = hour * 60 + minute else config.bedtimeEnd = hour * 60 + minute
                build()
            },
            current / 60, current % 60, DateFormat.is24HourFormat(this),
        ).show()
    }

    /** Counts what is in the recycle bin, also with the bin switched off (its Empty row shows while it has anything). */
    private fun countRecycleBin() {
        ensureBackgroundThread {
            val count = try {
                messagesDB.getRecycleBinCount()
            } catch (_: Exception) {
                return@ensureBackgroundThread
            }
            runOnUiThread {
                if (isDestroyed || count == recycleBinMessages) return@runOnUiThread
                recycleBinMessages = count
                build()
            }
        }
    }

    private fun emptyRecycleBin() {
        if (recycleBinMessages == 0) {
            toast(org.fossify.commons.R.string.recycle_bin_empty)
            return
        }
        ConfirmationDialog(
            activity = this,
            message = "",
            messageId = R.string.empty_recycle_bin_messages_confirmation,
            positive = org.fossify.commons.R.string.yes,
            negative = org.fossify.commons.R.string.no
        ) {
            ensureBackgroundThread { emptyMessagesRecycleBin() }
            recycleBinMessages = 0
            build()
        }
    }

    private fun askQuickReactions() {
        val input = AppCompatEditText(this).apply {
            setText(config.quickReactions)
            hint = getString(R.string.quick_reactions_hint)
        }
        val margin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(this).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                config.quickReactions = Reactions.quickSet(input.text?.toString().orEmpty()).joinToString(" ")
                build()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(holder, this, R.string.quick_reactions_title) { alertDialog ->
                    alertDialog.showKeyboard(input)
                }
            }
    }

    private fun pickMmsLimit() {
        val sizes = listOf(
            R.string.mms_file_size_limit_none to FILE_SIZE_NONE,
            R.string.mms_file_size_limit_2mb to FILE_SIZE_2_MB,
            R.string.mms_file_size_limit_1mb to FILE_SIZE_1_MB,
            R.string.mms_file_size_limit_600kb to FILE_SIZE_600_KB,
            R.string.mms_file_size_limit_300kb to FILE_SIZE_300_KB,
            R.string.mms_file_size_limit_200kb to FILE_SIZE_200_KB,
            R.string.mms_file_size_limit_100kb to FILE_SIZE_100_KB,
        )
        val chosen = sizes.indexOfFirst { it.second == config.mmsFileSizeLimit }
        PillSheet.pickRow(this, getString(R.string.picture_size_short), sizes.map { getString(it.first) }, chosen) {
            config.mmsFileSizeLimit = sizes[it].second
            build()
        }
    }

    private fun changeAppLock() {
        val tabToShow = if (config.isAppPasswordProtectionOn) config.appProtectionType else SHOW_ALL_TABS
        SecurityDialog(
            activity = this,
            requiredHash = config.appPasswordHash,
            showTabIndex = tabToShow
        ) { hash, type, success ->
            if (!success) return@SecurityDialog
            val wasOn = config.isAppPasswordProtectionOn
            config.isAppPasswordProtectionOn = !wasOn
            config.appPasswordHash = if (wasOn) "" else hash
            config.appProtectionType = type
            build()

            if (config.isAppPasswordProtectionOn) {
                val confirmationTextId = if (config.appProtectionType == PROTECTION_FINGERPRINT) {
                    org.fossify.commons.R.string.fingerprint_setup_successfully
                } else {
                    org.fossify.commons.R.string.protection_setup_successfully
                }
                ConfirmationDialog(
                    activity = this,
                    message = "",
                    messageId = confirmationTextId,
                    positive = org.fossify.commons.R.string.ok,
                    negative = 0
                ) { }
            }
        }
    }

    private fun getMMSFileLimitText() = getString(
        when (config.mmsFileSizeLimit) {
            FILE_SIZE_100_KB -> R.string.mms_file_size_limit_100kb
            FILE_SIZE_200_KB -> R.string.mms_file_size_limit_200kb
            FILE_SIZE_300_KB -> R.string.mms_file_size_limit_300kb
            FILE_SIZE_600_KB -> R.string.mms_file_size_limit_600kb
            FILE_SIZE_1_MB -> R.string.mms_file_size_limit_1mb
            FILE_SIZE_2_MB -> R.string.mms_file_size_limit_2mb
            else -> R.string.mms_file_size_limit_none
        }
    )

    /** One part of the settings on the home page. */
    private data class Section(val name: String, val title: Int, val detail: Int)

    companion object {
        const val EXTRA_SECTION = "settings_section"
        const val SECTION_LOOK = "look"
        const val SECTION_SENDING = "sending"
        const val SECTION_SENDING_MORE = "sending_more"
        const val SECTION_NOTIFICATIONS = "notifications"
        const val SECTION_HELPERS = "helpers"
        const val SECTION_CHAT_LIST = "chat_list"
        const val SECTION_PRIVACY = "privacy"
        const val SECTION_OLD = "old"
        const val SECTION_BACKUP = "backup"
        const val SECTION_ABOUT = "about"

        private val SECTIONS = listOf(
            // in the order people look for things: how it looks, the chat list, texting, being told
            Section(SECTION_LOOK, R.string.settings_card_look, R.string.settings_home_look),
            Section(SECTION_CHAT_LIST, R.string.settings_card_chat_list, R.string.settings_home_chat_list),
            Section(SECTION_SENDING, R.string.settings_card_sending, R.string.settings_home_sending),
            Section(SECTION_NOTIFICATIONS, R.string.settings_card_notifications, R.string.settings_home_notifications),
            Section(SECTION_HELPERS, R.string.settings_card_helpers, R.string.settings_home_helpers),
            Section(SECTION_PRIVACY, R.string.settings_card_privacy, R.string.settings_home_privacy),
            Section(SECTION_BACKUP, R.string.settings_card_backup, R.string.settings_home_backup),
            Section(SECTION_OLD, R.string.settings_card_old_chats, R.string.settings_home_old),
            Section(SECTION_ABOUT, R.string.settings_card_about, R.string.settings_home_about),
        )
    }
}

private val UNDO_SEND_CHOICES = listOf(0, 3, 5, 10)

// American ways first; the sample day is February 15, so it's clear which number is the day
private val DATE_CHOICES = listOf(
    DATE_FORMAT_THREE, DATE_FORMAT_SIX, DATE_FORMAT_SEVEN, DATE_FORMAT_FOUR,
    DATE_FORMAT_TWO, DATE_FORMAT_ONE, DATE_FORMAT_FIVE, DATE_FORMAT_EIGHT,
)
private const val SAMPLE_DAY = 15
private const val SAMPLE_HOUR = 13
private const val SAMPLE_MINUTE = 30
private const val TIME_12_HOUR = "h:mm a"
private const val TIME_24_HOUR = "HH:mm"
private const val PHONE_NOTIFICATION_SETTINGS = "android.settings.NOTIFICATION_SETTINGS"

/**
 * Opens the phone's own notification settings. Only there can the lock screen be told to hide what
 * texts say ("Hide content" on Samsung); the app can't do that by itself.
 */
fun Activity.openPhoneNotificationSettings() {
    try {
        startActivity(Intent(PHONE_NOTIFICATION_SETTINGS))
    } catch (_: Exception) {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            toast(org.fossify.commons.R.string.no_app_found)
        }
    }
}
