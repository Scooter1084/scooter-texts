package com.scooter1084.texts.helpers

import android.app.Activity
import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.provider.Telephony
import androidx.core.app.NotificationManagerCompat
import org.fossify.commons.extensions.toast

/**
 * What could make new texts go missing: the app isn't the phone's texting app, its notifications are off, or the
 * phone's battery saving holds it back. The chat list shows a card for the first of these, the most serious first.
 */
object MissedTexts {
    enum class Problem { NOT_TEXTING_APP, NOTIFICATIONS_OFF, BATTERY_RESTRICTED, BATTERY_OPTIMIZED }

    fun firstProblem(context: Context): Problem? {
        // the texting-app role first (Android 10 and up), as the rest of the app asks: on some phones the
        // older question below names another app even when this one holds the role, a false alarm
        val isTextingApp = try {
            val roles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) context.getSystemService(RoleManager::class.java) else null
            val holdsRole = roles != null && roles.isRoleAvailable(RoleManager.ROLE_SMS) && roles.isRoleHeld(RoleManager.ROLE_SMS)
            holdsRole || Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
        } catch (_: Exception) {
            true
        }
        if (!isTextingApp) return Problem.NOT_TEXTING_APP
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return Problem.NOTIFICATIONS_OFF
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
        ) return Problem.BATTERY_RESTRICTED
        val power = context.getSystemService(PowerManager::class.java)
        if (power != null && !power.isIgnoringBatteryOptimizations(context.packageName)) {
            return if (isSnoozed(context)) null else Problem.BATTERY_OPTIMIZED
        }
        return null
    }

    /** Opens the place to fix it: the texting-app choice, the app's notification settings, or its App info page. */
    fun fix(activity: Activity, problem: Problem) {
        val pkg = activity.packageName
        try {
            when (problem) {
                Problem.NOT_TEXTING_APP -> {
                    val roles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) activity.getSystemService(RoleManager::class.java) else null
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && roles != null && roles.isRoleAvailable(RoleManager.ROLE_SMS)) {
                        activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_SMS), ASK_TEXTING_APP)
                    } else {
                        activity.startActivity(Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, pkg))
                    }
                }
                Problem.NOTIFICATIONS_OFF -> activity.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                )
                // the phone asks "let it always run in the background?": one tap on Allow
                Problem.BATTERY_OPTIMIZED -> try {
                    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg"))
                    activity.startActivity(ask)
                } catch (_: Exception) {
                    activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
                }
                Problem.BATTERY_RESTRICTED -> activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                )
            }
        } catch (_: Exception) {
            activity.toast(org.fossify.commons.R.string.no_app_found)
        }
    }

    /** "Not now" on the battery tip: it stays away for a month. */
    fun snooze(context: Context) {
        prefs(context).edit().putLong(SNOOZED_UNTIL, System.currentTimeMillis() + SNOOZE_MILLIS).apply()
    }

    private fun isSnoozed(context: Context) = prefs(context).getLong(SNOOZED_UNTIL, 0L) > System.currentTimeMillis()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "missed_texts"
    private const val SNOOZED_UNTIL = "battery_tip_snoozed_until"
    private const val SNOOZE_MILLIS = 30L * 24 * 60 * 60 * 1000
    private const val ASK_TEXTING_APP = 9071
}
