package com.scooter1084.texts.activities

import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.activities.ManageBlockedNumbersActivity
import org.fossify.commons.dialogs.ChangeDateTimeFormatDialog
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.dialogs.SecurityDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getBlockedNumbers
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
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
import org.fossify.commons.models.RadioItem
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.dialogs.ExportMessagesDialog
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.emptyMessagesRecycleBin
import com.scooter1084.texts.extensions.launchChatLook
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.helpers.AutoReply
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
import com.scooter1084.texts.helpers.MessagesImporter
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.Reactions
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.showScooterWhatsNew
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

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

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

        // ---------------------------------------------------------------- look
        val look = ui.card(holder, getString(R.string.settings_card_look))
        ui.row(look, getString(R.string.chat_look_all_chats), getString(R.string.chat_look_all_chats_detail)) { launchChatLook(0L) }
        ui.row(look, getString(R.string.app_colors), getString(R.string.app_colors_detail)) { startCustomizationActivity() }
        ui.row(look, getString(R.string.app_text_size))
        val sizes = listOf(FONT_SIZE_SMALL, FONT_SIZE_MEDIUM, FONT_SIZE_LARGE, FONT_SIZE_EXTRA_LARGE)
        val sizeNames = listOf(
            org.fossify.commons.R.string.small,
            org.fossify.commons.R.string.medium,
            org.fossify.commons.R.string.large,
            org.fossify.commons.R.string.extra_large,
        ).map { getString(it) }
        ui.choices(look, sizeNames, sizes.indexOf(config.fontSize)) {
            config.fontSize = sizes[it]
            build()
        }
        ui.row(look, getString(R.string.date_time_format)) {
            ChangeDateTimeFormatDialog(this) { refreshConversations() }
        }

        // ---------------------------------------------------------------- sending
        val sending = ui.card(holder, getString(R.string.settings_card_sending))
        ui.row(sending, getString(R.string.undo_send_title), getString(R.string.undo_send_detail))
        fun undoLabel(seconds: Int) = if (seconds <= 0) getString(R.string.undo_send_off) else getString(R.string.undo_send_seconds, seconds)
        ui.choices(sending, UNDO_SEND_CHOICES.map { undoLabel(it) }, UNDO_SEND_CHOICES.indexOf(config.undoSendSeconds)) {
            config.undoSendSeconds = UNDO_SEND_CHOICES[it]
            build()
        }
        ui.row(sending, getString(R.string.quick_reactions_title), getString(R.string.quick_reactions_detail), value = config.quickReactions) {
            askQuickReactions()
        }
        onOff(sending, R.string.send_on_enter_short, null, config.sendOnEnter) { config.sendOnEnter = it }
        onOff(sending, R.string.show_counter_short, null, config.showCharacterCounter) { config.showCharacterCounter = it }
        onOff(sending, R.string.simple_letters_short, R.string.simple_letters_detail, config.useSimpleCharacters) { config.useSimpleCharacters = it }
        onOff(sending, R.string.delivery_reports_short, null, config.enableDeliveryReports) { config.enableDeliveryReports = it }
        onOff(sending, R.string.long_as_mms_short, R.string.long_as_mms_detail, config.sendLongMessageMMS) { config.sendLongMessageMMS = it }
        onOff(sending, R.string.group_as_mms_short, R.string.group_as_mms_detail, config.sendGroupMessageMMS) { config.sendGroupMessageMMS = it }
        ui.row(sending, getString(R.string.picture_size_short), value = getMMSFileLimitText()) { pickMmsLimit() }

        // ---------------------------------------------------------------- notifications
        val notifications = ui.card(holder, getString(R.string.settings_card_notifications))
        ui.row(notifications, getString(R.string.notification_sound_short), getString(R.string.notification_sound_detail)) {
            launchCustomizeNotificationsIntent()
        }
        ui.row(notifications, getString(R.string.lock_screen_show))
        val lockChoices = listOf(LOCK_SCREEN_SENDER_MESSAGE, LOCK_SCREEN_SENDER, LOCK_SCREEN_NOTHING)
        val lockNames = listOf(R.string.lock_name_and_text, R.string.lock_name_only, R.string.lock_nothing).map { getString(it) }
        ui.choices(notifications, lockNames, lockChoices.indexOf(config.lockScreenVisibilitySetting)) {
            config.lockScreenVisibilitySetting = lockChoices[it]
            build()
        }
        onOff(notifications, R.string.open_in_popup, R.string.open_in_popup_detail, config.openTextsInPopup) { config.openTextsInPopup = it }
        onOff(notifications, R.string.auto_copy_codes, R.string.auto_copy_codes_detail, config.autoCopyCodes) { config.autoCopyCodes = it }

        // ---------------------------------------------------------------- helpers
        val helpers = ui.card(holder, getString(R.string.settings_card_helpers))
        val autoReply = AutoReply(applicationContext)
        val autoReplyState = getString(if (autoReply.isOn) R.string.setting_on else R.string.setting_off)
        ui.row(helpers, getString(R.string.auto_reply), getString(R.string.auto_reply_detail), value = autoReplyState) {
            startActivity(Intent(this, AutoReplyActivity::class.java))
        }
        ui.row(helpers, getString(R.string.read_it_voice), getString(R.string.read_it_voice_detail)) {
            startActivity(Intent(this, ReadItVoiceActivity::class.java))
        }
        ui.row(helpers, getString(R.string.swipes), getString(R.string.swipes_detail)) {
            startActivity(Intent(this, SwipesActivity::class.java))
        }
        ui.row(helpers, getString(R.string.watch), getString(R.string.watch_detail)) {
            startActivity(Intent(this, WatchActivity::class.java))
        }

        // ---------------------------------------------------------------- privacy
        val privacy = ui.card(holder, getString(R.string.settings_card_privacy))
        ui.row(privacy, getString(R.string.security_checkup), getString(R.string.security_checkup_detail)) {
            startActivity(Intent(this, SecurityCheckupActivity::class.java))
        }
        ui.toggle(
            parent = privacy,
            label = getString(R.string.lock_whole_app),
            detail = getString(R.string.lock_whole_app_detail),
            isOn = config.isAppPasswordProtectionOn,
            onText = getString(R.string.setting_on),
            offText = getString(R.string.setting_off),
        ) { changeAppLock() }
        onOff(privacy, R.string.filter_spam, R.string.filter_spam_detail, config.filterSpam) { config.filterSpam = it }
        ui.row(privacy, getString(R.string.private_typing), getString(R.string.private_typing_detail))
        val typingNames = listOf(R.string.private_typing_locked_only, R.string.private_typing_everywhere).map { getString(it) }
        ui.choices(privacy, typingNames, if (config.privateTypingEverywhere) 1 else 0) {
            config.privateTypingEverywhere = it == 1
            build()
        }
        ui.row(privacy, getString(R.string.blocked_numbers_short)) {
            startActivity(Intent(this, ManageBlockedNumbersActivity::class.java))
        }
        ui.row(privacy, getString(R.string.blocked_words_short), getString(R.string.blocked_words_detail)) {
            startActivity(Intent(this, ManageBlockedKeywordsActivity::class.java))
        }

        // ---------------------------------------------------------------- archive and bin
        val old = ui.card(holder, getString(R.string.settings_card_old_chats))
        onOff(old, R.string.keep_archived_short, R.string.keep_archived_detail, config.keepConversationsArchived) {
            config.keepConversationsArchived = it
        }
        onOff(old, R.string.recycle_bin_short, R.string.recycle_bin_detail, config.useRecycleBin) { config.useRecycleBin = it }
        ui.row(old, getString(R.string.clean_up_title), getString(R.string.clean_up_row_detail), getString(if (config.cleanUpOld) R.string.setting_on else R.string.setting_off)) {
            startActivity(Intent(this, CleanUpActivity::class.java))
        }
        if (config.useRecycleBin) {
            val count = if (recycleBinMessages < 0) null else recycleBinMessages.toString()
            ui.row(old, getString(R.string.empty_bin), value = count) { emptyRecycleBin() }
        }

        // ---------------------------------------------------------------- backup
        val backup = ui.card(holder, getString(R.string.settings_card_backup))
        ui.row(backup, getString(R.string.save_backup), getString(R.string.save_backup_detail)) {
            exportMessagesDialog = ExportMessagesDialog(this) { fileName ->
                saveDocument.launch("$fileName.json")
            }
        }
        ui.row(backup, getString(R.string.restore_backup), getString(R.string.restore_backup_detail)) {
            getContent.launch(messageImportFileTypes.toTypedArray())
        }
        val weekly = com.scooter1084.texts.helpers.AutoBackup(applicationContext).isOn
        ui.row(
            backup,
            getString(R.string.weekly_backup),
            getString(R.string.weekly_backup_detail),
            getString(if (weekly) R.string.setting_on else R.string.setting_off),
        ) { startActivity(android.content.Intent(this, AutoBackupActivity::class.java)) }

        // ---------------------------------------------------------------- about
        val about = ui.card(holder, getString(R.string.settings_card_about))
        ui.row(about, getString(R.string.scooter_whats_new)) { showScooterWhatsNew(all = true) }
        if (isTiramisuPlus()) {
            ui.row(about, getString(org.fossify.commons.R.string.language), value = Locale.getDefault().displayLanguage) {
                launchChangeAppLanguageIntent()
            }
        }
    }

    private fun countRecycleBin() {
        if (!config.useRecycleBin) return
        ensureBackgroundThread {
            val count = messagesDB.getArchivedCount()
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
        val items = arrayListOf(
            RadioItem(7, getString(R.string.mms_file_size_limit_none), FILE_SIZE_NONE),
            RadioItem(6, getString(R.string.mms_file_size_limit_2mb), FILE_SIZE_2_MB),
            RadioItem(5, getString(R.string.mms_file_size_limit_1mb), FILE_SIZE_1_MB),
            RadioItem(4, getString(R.string.mms_file_size_limit_600kb), FILE_SIZE_600_KB),
            RadioItem(3, getString(R.string.mms_file_size_limit_300kb), FILE_SIZE_300_KB),
            RadioItem(2, getString(R.string.mms_file_size_limit_200kb), FILE_SIZE_200_KB),
            RadioItem(1, getString(R.string.mms_file_size_limit_100kb), FILE_SIZE_100_KB),
        )
        val checkedItemId = items.find { it.value == config.mmsFileSizeLimit }?.id ?: 7
        RadioGroupDialog(this, items, checkedItemId) {
            config.mmsFileSizeLimit = it as Long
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
}

private val UNDO_SEND_CHOICES = listOf(0, 3, 5, 10)
