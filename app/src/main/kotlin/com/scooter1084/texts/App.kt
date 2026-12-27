package com.scooter1084.texts

import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import org.fossify.commons.FossifyApp
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.extensions.rescheduleAllScheduledMessages
import com.scooter1084.texts.helpers.MessagingCache
import com.scooter1084.texts.helpers.ColorThemes
import com.scooter1084.texts.helpers.ReceiveProblems
import com.scooter1084.texts.helpers.applyScooterLookOnce
import com.scooter1084.texts.receivers.MmsDownloads
import com.scooter1084.texts.receivers.RescuedTexts

/**
 * The app starting. This also runs when a text arrives and the app isn't running yet, so nothing here may crash:
 * that would stop the text's delivery (and every one after it). Each step is on its own; one that fails is noted
 * and the rest still run.
 */
class App : FossifyApp() {
    override val isAppLockFeatureAvailable = true

    override fun onCreate() {
        try {
            super.onCreate()
        } catch (e: Throwable) {
            ReceiveProblems.note(this, "app-start", e)
        }
        step("app-look") { applyScooterLookOnce() }
        step("app-colors") { ColorThemes.applyDefaultOnce(this) }
        step("app-chat-looks-restore") { com.scooter1084.texts.helpers.ChatLooks(this).restoreOldScooterOnce() }
        step("app-chat-looks-adopt") { com.scooter1084.texts.helpers.ChatLooks(this).adoptCurrentAsScooterOnce() }
        step("app-backup-schedule") { com.scooter1084.texts.helpers.AutoBackup(this).keepScheduleUpToDate() }
        step("app-contacts-watch") {
            if (hasPermission(PERMISSION_READ_CONTACTS)) {
                listOf(
                    ContactsContract.Contacts.CONTENT_URI,
                    ContactsContract.Data.CONTENT_URI,
                    ContactsContract.DisplayPhoto.CONTENT_URI
                ).forEach {
                    try {
                        contentResolver.registerContentObserver(it, true, contactsObserver)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        ensureBackgroundThread {
            step("app-reschedule") { rescheduleAllScheduledMessages() }
            // copies of photos from drafts and waiting texts that nothing needs any more
            step("app-tidy-files") { com.scooter1084.texts.helpers.KeptFiles.tidy(this) }
            // texts the phone wouldn't save when they arrived: saved now
            step("app-rescued-texts") { RescuedTexts.retry(this) }
            // picture and group texts that couldn't download (mobile data off): asked for again
            step("app-mms-retry") { MmsDownloads.retryWaiting(this, byUser = false) }
            step("app-chat-sends") { com.scooter1084.texts.helpers.ChatSends.afterAppStart(this) }
        }
    }

    /** Runs one start-up step; if it fails, that is noted and the app carries on. */
    private inline fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            try {
                ReceiveProblems.note(this, name, e)
            } catch (_: Throwable) {
            }
        }
    }

    private val contactsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            MessagingCache.namePhoto.evictAll()
            MessagingCache.participantsCache.evictAll()
        }
    }
}
