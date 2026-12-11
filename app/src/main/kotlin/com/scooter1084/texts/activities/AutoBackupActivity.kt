package com.scooter1084.texts.activities

import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityScooterCardsBinding
import com.scooter1084.texts.databinding.DialogAutoBackupPasswordBinding
import com.scooter1084.texts.helpers.AutoBackup
import com.scooter1084.texts.helpers.PillUi

/** Settings for the weekly automatic backup: on/off, folder, password, and "back up now". */
class AutoBackupActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityScooterCardsBinding::inflate)
    private val backup by lazy { AutoBackup(applicationContext) }
    private var isBackingUp = false

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            backup.setFolder(uri)
            build()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.scooterCardsScrollview))
        setupMaterialScrollListener(scrollingView = binding.scooterCardsScrollview, topAppBar = binding.scooterCardsAppbar)
        binding.scooterCardsToolbar.title = getString(R.string.weekly_backup)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.scooterCardsAppbar, NavigationIcon.Arrow)
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        val card = ui.card(holder)
        ui.toggle(
            parent = card,
            label = getString(R.string.weekly_backup),
            detail = getString(R.string.weekly_backup_detail),
            isOn = backup.isOn,
            onText = getString(R.string.setting_on),
            offText = getString(R.string.setting_off),
        ) { on ->
            if (on && !backup.setOn(true)) toast(R.string.weekly_backup_needs_setup)
            if (!on) backup.setOn(false)
            build()
        }

        val folderName = backup.folderName()
        ui.row(
            card,
            getString(R.string.weekly_backup_folder),
            if (backup.folder != null && folderName == null) getString(R.string.weekly_backup_folder_lost) else null,
            folderName ?: getString(R.string.weekly_backup_pick),
        ) { pickFolder.launch(null) }

        ui.row(
            card,
            getString(R.string.weekly_backup_password),
            getString(R.string.weekly_backup_password_detail),
            if (backup.hasPassword) getString(R.string.weekly_backup_password_set) else getString(R.string.weekly_backup_pick),
        ) { askPassword() }

        val last = when {
            isBackingUp -> getString(R.string.weekly_backup_running)
            backup.lastBackupAt == 0L -> getString(R.string.weekly_backup_never)
            else -> DateUtils.getRelativeTimeSpanString(backup.lastBackupAt).toString()
        }
        ui.row(card, getString(R.string.weekly_backup_now), if (backup.lastFailed) getString(R.string.weekly_backup_failed) else null, last) {
            backUpNow()
        }

        ui.note(holder, getString(R.string.weekly_backup_note))
    }

    private fun askPassword() {
        val view = DialogAutoBackupPasswordBinding.inflate(layoutInflater)
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(view.root, this, R.string.weekly_backup_password) { dialog ->
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val first = view.autoBackupPassword.text?.toString().orEmpty()
                        val second = view.autoBackupPasswordAgain.text?.toString().orEmpty()
                        when {
                            first.length < MIN_PASSWORD -> toast(getString(R.string.weekly_backup_password_short, MIN_PASSWORD))
                            first != second -> toast(R.string.weekly_backup_password_mismatch)
                            else -> {
                                backup.setPassword(first)
                                toast(R.string.weekly_backup_password_saved)
                                dialog.dismiss()
                                build()
                            }
                        }
                    }
                }
            }
    }

    private fun backUpNow() {
        if (isBackingUp) return
        if (backup.folder == null || !backup.hasPassword) {
            toast(R.string.weekly_backup_needs_setup)
            return
        }
        isBackingUp = true
        build()
        ensureBackgroundThread {
            val ok = backup.backUpNow()
            runOnUiThread {
                isBackingUp = false
                toast(if (ok) R.string.weekly_backup_saved else R.string.weekly_backup_failed)
                if (!isDestroyed) build()
            }
        }
    }

    companion object {
        private const val MIN_PASSWORD = 6
    }
}
