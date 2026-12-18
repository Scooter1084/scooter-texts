package com.scooter1084.texts.helpers

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.BaseColumns
import android.provider.Telephony
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import org.fossify.commons.helpers.ensureBackgroundThread
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Weekly automatic backup: once a week, while the phone is charging or the battery is fine, all
 * texts are saved, locked with the user's backup password, into a folder the user picked. The
 * newest few backups are kept and older ones removed. Nothing leaves the phone except into that folder.
 *
 * The password is kept on the phone, locked by a key in Android's own key store, because the
 * backup has to run while nobody is there to type it.
 */
class AutoBackup(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val isOn get() = prefs.getBoolean(KEY_ON, false)
    val folder: Uri? get() = prefs.getString(KEY_FOLDER, null)?.let { Uri.parse(it) }
    val hasPassword get() = prefs.contains(KEY_PASSWORD)
    val lastBackupAt get() = prefs.getLong(KEY_LAST, 0L)
    val lastFailed get() = prefs.getBoolean(KEY_LAST_FAILED, false)

    /** The folder's name as the phone shows it, or null if it can't be reached any more. */
    fun folderName(): String? = folder?.let {
        try {
            DocumentFile.fromTreeUri(context, it)?.takeIf { dir -> dir.canWrite() }?.name
        } catch (_: Exception) {
            null
        }
    }

    fun setFolder(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) {
            // the picker did not offer a lasting permission; the backup will report it if it fails
        }
        prefs.edit().putString(KEY_FOLDER, uri.toString()).apply()
    }

    fun setPassword(password: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(KEY_PASSWORD, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    private fun password(): String? = try {
        val sealed = Base64.decode(prefs.getString(KEY_PASSWORD, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build()
        )
        return generator.generateKey()
    }

    /** Switches the weekly backup on (only with a folder and a password) or off. */
    fun setOn(on: Boolean): Boolean {
        if (on && (folder == null || !hasPassword)) return false
        prefs.edit().putBoolean(KEY_ON, on).apply()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (on) {
            schedule(scheduler)
        } else {
            scheduler.cancel(JOB_ID)
        }
        return true
    }

    /**
     * The words for the chat list's backup reminder, or null when none is needed: a backup worked in
     * the last week, one is running, or "Later" was tapped in the last few days.
     */
    fun reminder(): String? {
        if (running) return null
        val now = System.currentTimeMillis()
        if (now < prefs.getLong(KEY_SNOOZED_UNTIL, 0L)) return null
        val last = lastBackupAt
        val days = TimeUnit.MILLISECONDS.toDays(now - last)
        return when {
            lastFailed -> context.getString(com.scooter1084.texts.R.string.backup_reminder_failed)
            last == 0L -> context.getString(com.scooter1084.texts.R.string.backup_reminder_never)
            days >= REMIND_AFTER_DAYS -> context.resources.getQuantityString(com.scooter1084.texts.R.plurals.backup_reminder_days, days.toInt(), days.toInt())
            else -> null
        }
    }

    /** "Later": no reminder for a few days. */
    fun snoozeReminder() {
        prefs.edit().putLong(KEY_SNOOZED_UNTIL, System.currentTimeMillis() + TimeUnit.DAYS.toMillis(SNOOZE_DAYS)).apply()
    }

    /** Why the last backup didn't work, in plain words, or null. */
    val lastProblem: String? get() = prefs.getString(KEY_PROBLEM, null)

    /**
     * A second copy of each weekly backup, written over one file the user picked, in Google Drive or any other place
     * the phone offers. The Drive app uploads it: Scooter Texts itself never goes online. It is locked with the same
     * password as the backup.
     */
    val cloudCopy: Uri? get() = prefs.getString(KEY_CLOUD, null)?.let { Uri.parse(it) }
    val lastCloudCopyAt get() = prefs.getLong(KEY_CLOUD_LAST, 0L)
    val cloudProblem: String? get() = prefs.getString(KEY_CLOUD_PROBLEM, null)

    /** The copy's file name as the phone shows it, or null if it can't be reached any more. */
    fun cloudCopyName(): String? = cloudCopy?.let {
        try {
            DocumentFile.fromSingleUri(context, it)?.takeIf { file -> file.exists() }?.name
        } catch (_: Exception) {
            null
        }
    }

    /** Keeps a copy at [uri] from now on (null: no copy any more; the file already there stays). */
    fun setCloudCopy(uri: Uri?) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        cloudCopy?.takeIf { it != uri }?.let {
            try {
                context.contentResolver.releasePersistableUriPermission(it, flags)
            } catch (_: Exception) {
            }
        }
        if (uri == null) {
            prefs.edit().remove(KEY_CLOUD).remove(KEY_CLOUD_LAST).remove(KEY_CLOUD_PROBLEM).apply()
            return
        }
        try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: Exception) {
            // the place didn't offer a lasting permission: the next copy will say so if it fails
        }
        prefs.edit().putString(KEY_CLOUD, uri.toString()).remove(KEY_CLOUD_LAST).remove(KEY_CLOUD_PROBLEM).apply()
    }

    /** Copies the newest weekly backup to the picked place now (right after it's picked). True if it worked. */
    fun copyNewestToCloud(): Boolean {
        val dir = folder?.let { DocumentFile.fromTreeUri(context, it) } ?: return false
        val newest = try {
            dir.listFiles().filter { it.name?.startsWith(FILE_PREFIX) == true }.maxByOrNull { it.name.orEmpty() }
        } catch (_: Exception) {
            null
        } ?: return false
        return copyToCloud(newest.uri)
    }

    /** Writes the backup at [from] over the copy. Never touches the backup itself. */
    private fun copyToCloud(from: Uri): Boolean {
        val to = cloudCopy ?: return false
        val problem = try {
            val input = context.contentResolver.openInputStream(from) ?: throw java.io.IOException("the new backup wouldn't open")
            input.use { source ->
                val output = openForReplacing(to) ?: throw java.io.IOException("it wouldn't open for saving. Pick the place again")
                output.use { source.copyTo(it, COPY_BUFFER) }
            }
            null
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
        prefs.edit().apply {
            if (problem == null) {
                putLong(KEY_CLOUD_LAST, System.currentTimeMillis())
                remove(KEY_CLOUD_PROBLEM)
            } else {
                putString(KEY_CLOUD_PROBLEM, problem)
            }
        }.apply()
        return problem == null
    }

    /**
     * Opened so the old contents go first ("wt"), so a shorter backup never leaves the end of the old one behind.
     * Google Drive replaces the whole file whatever it is asked, so there a plain "w" is fine too.
     */
    private fun openForReplacing(uri: Uri): java.io.OutputStream? {
        val modes = if (uri.authority?.startsWith(GOOGLE_DRIVE_AUTHORITY) == true) listOf("wt", "rwt", "w") else listOf("wt", "rwt")
        for (mode in modes) {
            try {
                context.contentResolver.openOutputStream(uri, mode)?.let { return it }
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** Makes one backup now. Returns true if it was saved. Runs on the calling thread. */
    /**
     * Android looks in once a day; the backup itself only runs once a week, or once a day at most
     * after one didn't work. Never quick retries: each try puts a file in the backup folder.
     */
    private fun schedule(scheduler: JobScheduler) {
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJob::class.java))
            .setPeriodic(TimeUnit.DAYS.toMillis(1))
            .setRequiresBatteryNotLow(true)
            .setPersisted(true)
            .build()
        scheduler.schedule(job)
    }

    /** Puts an older weekly schedule (which retried every few minutes after a failure) on the new one. */
    fun keepScheduleUpToDate() {
        if (!isOn) return
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(JOB_ID)?.intervalMillis != TimeUnit.DAYS.toMillis(1)) schedule(scheduler)
    }

    /** True when the daily look-in should really back up now. */
    fun isDue(now: Long = System.currentTimeMillis()): Boolean {
        val lastTry = prefs.getLong(KEY_LAST_TRY, 0L)
        if (now - lastTry < TimeUnit.HOURS.toMillis(RETRY_HOURS)) return false
        return now - lastBackupAt >= TimeUnit.DAYS.toMillis(7) - TimeUnit.HOURS.toMillis(RETRY_HOURS)
    }

    fun backUpNow(): Boolean {
        synchronized(LOCK) {
            if (running) return false
            running = true
            savedSoFar = 0
        }
        prefs.edit().putLong(KEY_LAST_TRY, System.currentTimeMillis()).apply()
        var saved = false
        var savedCount = 0
        var problem: String? = null
        try {
            val password = password()
            val dir = folder?.let { DocumentFile.fromTreeUri(context, it) }
            when {
                password == null -> problem = "the backup password needs to be set again"
                dir == null || !dir.canWrite() -> problem = "the app can't reach the folder. Pick it again"
                else -> {
                    val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())
                    val file = dir.createFile(MIME, "$FILE_PREFIX$stamp.json")
                    if (file == null) {
                        problem = "the folder wouldn't take a new file. Is the phone's storage full?"
                    } else {
                        try {
                            val output = context.contentResolver.openOutputStream(file.uri)
                            if (output == null) {
                                problem = "the folder wouldn't open for saving"
                            } else {
                                var count = 0
                                output.use {
                                    BackupCrypto.encrypt(it.buffered(), password).buffered().use { stream ->
                                        count = BackupWriter.write(context, stream) { soFar -> savedSoFar = soFar }
                                    }
                                }
                                // An empty backup from a phone that has texts means the texts couldn't be read
                                // (for example Scooter Texts is no longer the texting app). It must not count as good.
                                if (count == 0 && phoneHasTexts()) {
                                    problem = "no texts could be read. Is Scooter Texts still your texting app?"
                                } else {
                                    saved = true
                                    savedCount = count
                                }
                            }
                        } catch (e: java.io.IOException) {
                            problem = "saving stopped partway (${e.message ?: "write error"}). Is the phone's storage full?"
                        } finally {
                            if (!saved) file.delete()
                        }
                        if (saved) {
                            // a backup with far fewer texts than the last one might be cut short: keep the older ones too
                            val lastCount = prefs.getInt(KEY_LAST_COUNT, 0)
                            if (savedCount >= lastCount / 2) removeOldBackups(dir)
                            prefs.edit().putInt(KEY_LAST_COUNT, savedCount).apply()
                            // the copy can fail on its own (Drive full, the file deleted there): the backup still counts
                            if (cloudCopy != null) copyToCloud(file.uri)
                        }
                    }
                }
            }
        } catch (_: OutOfMemoryError) {
            problem = "one picture or video was too big to fit in memory"
        } catch (e: Throwable) {
            problem = e.message ?: e.javaClass.simpleName
        } finally {
            running = false
        }
        return finish(saved, problem)
    }

    private fun finish(saved: Boolean, problem: String?): Boolean {
        prefs.edit().apply {
            if (saved) putLong(KEY_LAST, System.currentTimeMillis())
            putBoolean(KEY_LAST_FAILED, !saved)
            if (saved) remove(KEY_PROBLEM) else putString(KEY_PROBLEM, problem)
        }.apply()
        return saved
    }

    /** True when the phone has texts, or when that can't even be checked (which is just as bad for a backup). */
    private fun phoneHasTexts(): Boolean = listOf(Telephony.Sms.CONTENT_URI, Telephony.Mms.CONTENT_URI).any { uri ->
        try {
            context.contentResolver.query(uri, arrayOf(BaseColumns._ID), null, null, null)?.use { it.count > 0 } ?: true
        } catch (_: Exception) {
            true
        }
    }

    /** Keeps the newest [KEEP] automatic backups; the user's own backups in the folder are never touched. */
    private fun removeOldBackups(dir: DocumentFile) {
        dir.listFiles()
            .filter { it.name?.startsWith(FILE_PREFIX) == true }
            .sortedByDescending { it.name }
            .drop(KEEP)
            .forEach { it.delete() }
    }

    companion object {
        private const val PREFS = "auto_backup"
        private const val KEY_ON = "on"
        private const val KEY_FOLDER = "folder"
        private const val KEY_PASSWORD = "password"
        private const val KEY_LAST = "last"
        private const val KEY_LAST_TRY = "last_try"
        private const val KEY_LAST_COUNT = "last_count"
        private const val RETRY_HOURS = 20L
        private const val KEY_LAST_FAILED = "last_failed"
        private const val KEY_PROBLEM = "problem"
        private const val KEY_CLOUD = "cloud_copy"
        private const val KEY_CLOUD_LAST = "cloud_copy_last"
        private const val KEY_CLOUD_PROBLEM = "cloud_copy_problem"
        private const val GOOGLE_DRIVE_AUTHORITY = "com.google.android.apps.docs.storage"
        private const val COPY_BUFFER = 64 * 1024
        const val CLOUD_COPY_MIME = "application/json"
        private const val KEY_SNOOZED_UNTIL = "reminder_snoozed_until"
        private const val REMIND_AFTER_DAYS = 8L
        private const val SNOOZE_DAYS = 3L
        private val LOCK = Any()

        /** True while a backup is being saved, so the screen can show it even after you come back to it. */
        @Volatile
        var running = false
            private set

        /** How many texts the running backup has saved so far. */
        @Volatile
        var savedSoFar = 0
            private set
        private const val JOB_ID = 84_001
        private const val KEEP = 4
        private const val MIME = "application/json"
        const val FILE_PREFIX = "Scooter Texts auto backup "
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "scooter_auto_backup"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val IV_BYTES = 12
        private const val KEY_BITS = 256
    }
}

/** Runs the weekly backup when Android says it's a good time. */
class AutoBackupJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        ensureBackgroundThread {
            val backup = AutoBackup(applicationContext)
            if (backup.isOn && backup.isDue()) {
                // right after a good backup is the safe moment to offer cleaning up old texts (the user still decides)
                if (backup.backUpNow()) TextCleanup.offerOldCleanUp(applicationContext)
            }
            // never "try again soon": a backup that didn't work waits for tomorrow's look-in
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
