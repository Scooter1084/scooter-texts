package com.scooter1084.texts.helpers

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import org.fossify.commons.helpers.FONT_TYPE_CUSTOM
import org.fossify.commons.helpers.FontHelper
import com.scooter1084.texts.extensions.config
import java.io.File

/**
 * The update number of the newest note in assets/whats-new/whatsnew.html. The card no longer depends
 * on bumping it (any change to the notes shows the card), but new notes should still use the next number
 * so Settings › What's new groups them as "Latest update".
 */
const val WHATS_NEW_VERSION = 12

private const val SCOOTER_FONT = "scooter_nunito.ttf"
private const val WHATS_NEW_LOAD_TIMEOUT_MS = 4000L
private const val WHATS_NEW_PAGE = "whats-new/whatsnew.html"

/**
 * The Scooter look (same as Household, Weather and Alarm): the orange, cream and navy colors are the defaults in
 * commons/res/values/colors.xml; this turns on the Nunito font once, on the first run.
 * If Scooter later picks another font in the colors settings, that choice stays.
 */
fun Context.applyScooterLookOnce() {
    if (config.scooterLookApplied) return
    try {
        val target = File(FontHelper.getFontsDir(this), SCOOTER_FONT)
        if (!target.exists()) {
            assets.open("fonts/$SCOOTER_FONT").use { input -> target.outputStream().use { input.copyTo(it) } }
        }
        config.fontType = FONT_TYPE_CUSTOM
        config.fontName = SCOOTER_FONT
        FontHelper.clearCache()
        config.scooterLookApplied = true
    } catch (_: Exception) {
        // Storage not ready yet (for example before the first unlock); try again next start.
    }
}

/**
 * The shared Scooter "What's new" card, shown in a see-through WebView over the screen.
 * The page decides by itself whether there's anything new; [all] shows every note (the Settings link).
 * A fresh install shows nothing; after that each note shows once.
 *
 * The WebView covers the whole screen and takes every tap while it is there, so it is only created when
 * there may be something to show, and it always removes itself: when the page says it is done, when the
 * page fails to load, or when it has not put anything on screen after [WHATS_NEW_LOAD_TIMEOUT_MS].
 */
@SuppressLint("SetJavaScriptEnabled")
fun Activity.showScooterWhatsNew(all: Boolean = false) {
    val root = findViewById<ViewGroup>(android.R.id.content) ?: return
    // the notes page itself is the "version": any new note changes it, so the card can never be
    // forgotten by not bumping a number (the page still shows each note only once)
    val notesStamp = try {
        assets.open(WHATS_NEW_PAGE).use { it.readBytes().contentHashCode().toString() }
    } catch (_: Exception) {
        return
    }
    val seenVersion = config.whatsNewSeenVersion
    val seenStamp = config.whatsNewSeenNotes
    if (!all && seenStamp == notesStamp) return // nothing new since the last card
    val existing = all || seenVersion > 0 || seenStamp.isNotEmpty()
    config.whatsNewSeenVersion = WHATS_NEW_VERSION
    config.whatsNewSeenNotes = notesStamp

    val web = try {
        WebView(this)
    } catch (_: Exception) {
        return // no WebView on this phone right now (for example while it is updating)
    }
    var back: OnBackPressedCallback? = null
    var closed = false
    var loaded = false
    fun close() {
        if (closed) return
        closed = true
        back?.remove()
        back = null
        if (web.parent != null) root.removeView(web)
        root.post { web.destroy() } // not inside the WebView's own callback
    }

    web.setBackgroundColor(Color.TRANSPARENT)
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.settings.allowFileAccess = true
    web.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.scheme != "whatsnew") return false
            close()
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            loaded = true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) close()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            close()
            return true // handled: without this the whole app is closed
        }
    }
    root.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    if (this is ComponentActivity) {
        back = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = close()
        }.also { onBackPressedDispatcher.addCallback(this, it) }
    }
    root.postDelayed({ if (!loaded) close() }, WHATS_NEW_LOAD_TIMEOUT_MS)

    val query = buildList {
        if (existing) add("existing=1")
        if (all) add("all=1")
    }.joinToString("&")
    web.loadUrl("file:///android_asset/$WHATS_NEW_PAGE" + if (query.isEmpty()) "" else "?$query")
}
