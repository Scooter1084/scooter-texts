package com.scooter1084.texts.activities

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.helpers.AutoBackup
import com.scooter1084.texts.helpers.ChatFlags
import com.scooter1084.texts.helpers.LOCK_SCREEN_SENDER_MESSAGE
import com.scooter1084.texts.helpers.PillUi
import java.util.concurrent.TimeUnit

/** One friendly page that shows, at a glance, how well the app and the phone are keeping texts private. */
class SecurityCheckupActivity : PillScreenActivity() {
    override val screenTitle = R.string.security_checkup

    /** One line of the check-up. [good] null means it's a matter of taste, not a problem. */
    private class Check(val label: Int, val detail: String, val good: Boolean?, val value: String, val open: (() -> Unit)?)


    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()

        val checks = gatherChecks()
        val problems = checks.count { it.good == false }
        holder.addView(TextView(this).apply {
            text = if (problems == 0) getString(R.string.checkup_all_good) else resources.getQuantityString(R.plurals.checkup_problems, problems, problems)
            textSize = SUMMARY_SP
            gravity = Gravity.CENTER
            setTextColor(ui.text)
            val pad = (SUMMARY_PADDING_DP * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val needsLook = checks.filter { it.good == false }
        val fine = checks.filter { it.good != false }
        if (needsLook.isNotEmpty()) {
            val card = ui.card(holder, getString(R.string.checkup_look_at))
            needsLook.forEach { addCheck(ui, card, it) }
        }
        val card = ui.card(holder, getString(R.string.checkup_fine))
        fine.forEach { addCheck(ui, card, it) }
        ui.note(holder, getString(R.string.checkup_note))
    }

    private fun addCheck(ui: PillUi, card: LinearLayout, check: Check) {
        val mark = when (check.good) {
            true -> "✅ "
            false -> "⚠️ "
            null -> "ℹ️ "
        }
        ui.row(card, mark + getString(check.label), check.detail, check.value, onClick = check.open)
    }

    private fun gatherChecks(): List<Check> {
        val checks = ArrayList<Check>()
        val on = getString(R.string.setting_on)
        val off = getString(R.string.setting_off)
        val yes = getString(R.string.checkup_yes)
        val no = getString(R.string.checkup_no)

        // Android's role check is the reliable one; the older lookup can come back empty on Samsung phones
        val roles = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) getSystemService(android.app.role.RoleManager::class.java) else null
        val isDefault = (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
            roles?.isRoleAvailable(android.app.role.RoleManager.ROLE_SMS) == true &&
            roles.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)) ||
            Telephony.Sms.getDefaultSmsPackage(this) == packageName
        checks += Check(R.string.checkup_default_app, getString(R.string.checkup_default_app_detail), isDefault, if (isDefault) yes else no, null)

        val phoneLocked = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
        checks += Check(R.string.checkup_phone_lock, getString(R.string.checkup_phone_lock_detail), phoneLocked, if (phoneLocked) yes else no) {
            openSystem(Settings.ACTION_SECURITY_SETTINGS)
        }

        val noInternet = !requestsInternet()
        checks += Check(R.string.checkup_no_internet, getString(R.string.checkup_no_internet_detail), noInternet, if (noInternet) yes else no, null)

        val lockScreenShowsText = config.lockScreenVisibilitySetting == LOCK_SCREEN_SENDER_MESSAGE
        checks += Check(
            R.string.checkup_lock_screen,
            getString(if (lockScreenShowsText) R.string.checkup_lock_screen_shows else R.string.checkup_lock_screen_hides),
            if (lockScreenShowsText) null else true,
            getString(if (lockScreenShowsText) R.string.checkup_shows_texts else R.string.checkup_hidden),
        ) { openSettings(SettingsActivity.SECTION_NOTIFICATIONS) }

        val backup = AutoBackup(applicationContext)
        val backupFresh = backup.isOn && !backup.lastFailed && System.currentTimeMillis() - backup.lastBackupAt < TimeUnit.DAYS.toMillis(BACKUP_FRESH_DAYS)
        val backupDetail = when {
            !backup.isOn -> getString(R.string.checkup_backup_off)
            backup.lastFailed -> getString(R.string.weekly_backup_failed)
            backup.lastBackupAt == 0L -> getString(R.string.weekly_backup_never)
            else -> getString(R.string.checkup_backup_last, android.text.format.DateUtils.getRelativeTimeSpanString(backup.lastBackupAt))
        }
        checks += Check(R.string.weekly_backup, backupDetail, backupFresh, if (backup.isOn) on else off) {
            startActivity(Intent(this, AutoBackupActivity::class.java))
        }

        checks += Check(R.string.checkup_scam, getString(R.string.checkup_scam_detail), true, on, null)
        checks += Check(R.string.checkup_links, getString(R.string.checkup_links_detail), true, on, null)
        checks += Check(R.string.filter_spam, getString(R.string.filter_spam_detail), if (config.filterSpam) true else null, if (config.filterSpam) on else off) {
            openSettings(SettingsActivity.SECTION_PRIVACY)
        }
        checks += Check(R.string.clean_up_codes, getString(R.string.clean_up_codes_detail), if (config.cleanUpCodes) true else null, if (config.cleanUpCodes) on else off) {
            startActivity(Intent(this, CleanUpActivity::class.java))
        }

        val appLock = config.isAppPasswordProtectionOn
        checks += Check(R.string.lock_whole_app, getString(R.string.lock_whole_app_detail), if (appLock) true else null, if (appLock) on else off) {
            openSettings(SettingsActivity.SECTION_PRIVACY)
        }

        val flags = ChatFlags(applicationContext)
        val hidden = flags.hiddenThreads.size
        val locked = flags.lockedThreads.size - hidden
        checks += Check(R.string.checkup_private_chats, getString(R.string.checkup_private_chats_detail, locked, hidden), null, (locked + hidden).toString(), null)

        val typing = config.privateTypingEverywhere
        checks += Check(R.string.private_typing, getString(R.string.private_typing_detail), null, getString(if (typing) R.string.private_typing_everywhere else R.string.private_typing_locked_only)) {
            openSettings(SettingsActivity.SECTION_PRIVACY)
        }
        return checks
    }

    private fun requestsInternet(): Boolean = try {
        @Suppress("DEPRECATION")
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        info.requestedPermissions?.contains(Manifest.permission.INTERNET) == true
    } catch (_: Exception) {
        false
    }

    private fun openSystem(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    companion object {
        private const val SUMMARY_SP = 22f
        private const val SUMMARY_PADDING_DP = 16
        private const val BACKUP_FRESH_DAYS = 8L
    }

    /** Opens the Settings page that holds the setting, not the Settings start page. */
    private fun openSettings(section: String) {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_SECTION, section))
    }
}
