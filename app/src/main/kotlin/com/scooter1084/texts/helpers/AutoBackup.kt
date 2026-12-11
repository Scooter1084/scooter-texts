package com.scooter1084.texts.helpers

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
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
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJob::class.java))
                .setPeriodic(TimeUnit.DAYS.toMillis(7))
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        } else {
            scheduler.cancel(JOB_ID)
        }
        return true
    }

    /** Makes one backup now. Returns true if it was saved. Runs on the calling thread. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    fun backUpNow(): Boolean {
        var saved = false
        try {
            val password = password() ?: return finish(false)
            val dir = folder?.let { DocumentFile.fromTreeUri(context, it) } ?: return finish(false)
            if (!dir.canWrite()) return finish(false)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())
            val file = dir.createFile(MIME, "$FILE_PREFIX$stamp.json") ?: return finish(false)
            try {
                MessagesReader(context).getMessagesToExport(getSms = true, getMms = true) { messages ->
                    val output = context.contentResolver.openOutputStream(file.uri) ?: return@getMessagesToExport
                    BackupCrypto.encrypt(output.buffered(), password).buffered().use { stream ->
                        // nicknames and stars go along with the texts
                        Json { encodeDefaults = true }.encodeToStream(messages + listOfNotNull(BackupExtras.collect(context)), stream)
                    }
                    saved = true
                }
            } finally {
                if (!saved) file.delete()
            }
            if (saved) removeOldBackups(dir)
        } catch (_: Throwable) {
            saved = false
        }
        return finish(saved)
    }

    private fun finish(saved: Boolean): Boolean {
        prefs.edit().apply {
            if (saved) putLong(KEY_LAST, System.currentTimeMillis())
            putBoolean(KEY_LAST_FAILED, !saved)
        }.apply()
        return saved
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
        private const val KEY_LAST_FAILED = "last_failed"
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
            val ok = !backup.isOn || backup.backUpNow()
            // right after a good backup is the safe moment to offer cleaning up old texts (the user still decides)
            if (ok && backup.isOn) TextCleanup.offerOldCleanUp(applicationContext)
            jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
