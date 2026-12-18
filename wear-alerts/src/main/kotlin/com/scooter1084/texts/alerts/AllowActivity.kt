package com.scooter1084.texts.alerts

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings

/**
 * Asks for the watch's OK to show cards. Scooter Alerts has no icon, so the Scooter Texts watch app opens this. When
 * the watch already said no for good, the watch's notification settings for Scooter Alerts open instead, unless
 * this was opened quietly (when the Scooter Texts watch app starts), so it never nags.
 */
class AllowActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        when {
            Cards.canShow(this) -> done()
            needsPermission && saidNoForGood(prefs.getBoolean(KEY_ASKED, false)) -> openSettingsOrDone()
            needsPermission -> {
                prefs.edit().putBoolean(KEY_ASKED, true).apply()
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK)
            }
            // allowed, but switched off in the watch's settings
            else -> openSettingsOrDone()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // a "no" here was just said on this screen: nothing more opens
        done()
    }

    /** Android shows its question at most twice; after that the only way is the watch's settings. */
    private fun saidNoForGood(asked: Boolean) =
        asked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

    private fun openSettingsOrDone() {
        if (!intent.getBooleanExtra(EXTRA_QUIET, false)) {
            try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            } catch (_: ActivityNotFoundException) {
                // this watch has no such screen
            }
        }
        done()
    }

    private fun done() {
        setResult(if (Cards.canShow(this)) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    private companion object {
        const val EXTRA_QUIET = "quiet"
        const val PREFS = "allow"
        const val KEY_ASKED = "asked"
        const val ASK = 1
    }
}
