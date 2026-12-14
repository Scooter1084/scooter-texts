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
import com.scooter1084.texts.helpers.applyScooterLookOnce

class App : FossifyApp() {
    override val isAppLockFeatureAvailable = true

    override fun onCreate() {
        super.onCreate()
        applyScooterLookOnce()
        ColorThemes.applyDefaultOnce(this)
        com.scooter1084.texts.helpers.ChatLooks(this).restoreOldScooterOnce()
        com.scooter1084.texts.helpers.ChatLooks(this).adoptCurrentAsScooterOnce()
        com.scooter1084.texts.helpers.AutoBackup(this).keepScheduleUpToDate()
        // before any text arrives: the lock screen shows only "New message" (or who), every time
        com.scooter1084.texts.helpers.PersonSounds.makePrivateOnce(this)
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

        ensureBackgroundThread {
            rescheduleAllScheduledMessages()
            // copies of photos from drafts and waiting texts that nothing needs any more
            com.scooter1084.texts.helpers.KeptFiles.tidy(this)
        }
    }

    private val contactsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            MessagingCache.namePhoto.evictAll()
            MessagingCache.participantsCache.evictAll()
        }
    }
}
