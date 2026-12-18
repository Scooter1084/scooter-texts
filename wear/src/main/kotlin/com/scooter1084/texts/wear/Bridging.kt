package com.scooter1084.texts.wear

import android.content.Context
import android.util.Log
import java.util.concurrent.Executors
import androidx.wear.phone.interactions.notifications.BridgingConfig
import androidx.wear.phone.interactions.notifications.BridgingManager

/**
 * Keeps the phone's own copy of a text off the watch while this app shows texts itself, so a text buzzes once.
 * The phone already marks its copy "this phone only"; this is the watch's side of the same thing (Google's
 * recommended way, December 2026: a Galaxy Watch still showed the phone's copy as well).
 */
object Bridging {
    /** The phone's copy carries this when this app couldn't show a text, so it comes to the watch after all. */
    const val FALLBACK_TAG = "scooter_fallback"
    private const val TAG = "ScooterWatch"
    private val worker = Executors.newSingleThreadExecutor()

    /** Done in the background: it asks Scooter Alerts whether it can show texts. */
    fun update(context: Context) {
        val app = context.applicationContext
        worker.execute { applyNow(app) }
    }

    private fun applyNow(context: Context) {
        val showsTexts = TextNotifications.canShow(context, fresh = true)
        try {
            val config = if (showsTexts) {
                BridgingConfig.Builder(context, false).addExcludedTag(FALLBACK_TAG).build()
            } else {
                // this app can't show texts: the phone's copies come to the watch as usual
                BridgingConfig.Builder(context, true).build()
            }
            BridgingManager.fromContext(context).setConfig(config)
            Log.i(TAG, "phone copies on the watch: ${if (showsTexts) "off" else "on"}")
        } catch (e: Throwable) {
            // a watch without Wear OS's own app: the phone's "this phone only" still counts
            Log.w(TAG, "could not set which phone notifications come to the watch", e)
        }
    }
}
