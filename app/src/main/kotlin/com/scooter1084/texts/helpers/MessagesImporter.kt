package com.scooter1084.texts.helpers

import android.net.Uri
import android.util.Xml
import kotlinx.serialization.SerializationException
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isUpsideDownCakePlus
import android.text.InputType
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatEditText
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.SimpleActivity
import com.scooter1084.texts.dialogs.ImportMessagesDialog
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.models.BackupType
import com.scooter1084.texts.models.ExtrasBackup
import com.scooter1084.texts.models.ImportResult
import com.scooter1084.texts.models.MessagesBackup
import com.scooter1084.texts.models.MmsBackup
import com.scooter1084.texts.models.SmsBackup
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream


class MessagesImporter(private val activity: SimpleActivity) {

    private val messageWriter = MessagesWriter(activity)
    private val config = activity.config
    private var messagesImported = 0
    private var messagesFailed = 0
    private var extrasRestored = 0

    fun importMessages(uri: Uri) {
        try {
            val fileType = activity.contentResolver.getType(uri).orEmpty()
            val isXml =
                isXmlMimeType(fileType) || (uri.path?.endsWith("txt") == true && isFileXml(uri))
            if (isXml) {
                activity.toast(org.fossify.commons.R.string.importing)
                getInputStreamFromUri(uri)!!.importXml()
            } else {
                importJson(uri)
            }
        } catch (e: Throwable) { // also catch OutOfMemoryError etc.
            activity.showErrorToast(e.toString())
        }
    }

    private fun importJson(uri: Uri, password: String? = null) {
        try {
            val isEncrypted = activity.contentResolver.openInputStream(uri)!!.buffered().use { BackupCrypto.isEncrypted(it) }
            if (isEncrypted && password == null) {
                askForPassword(uri)
                return
            }
            val backup = BackupSource(activity, uri, password)
            // a quick look at the first text checks the password and the file without reading it all
            if (backup.use { it.firstOrNull() } == null) {
                activity.toast(org.fossify.commons.R.string.no_entries_for_importing)
                return
            }
            ImportMessagesDialog(activity, backup)
        } catch (_: SerializationException) {
            activity.toast(if (password != null) R.string.wrong_backup_password else org.fossify.commons.R.string.invalid_file_format)
        } catch (_: IllegalArgumentException) {
            activity.toast(if (password != null) R.string.wrong_backup_password else org.fossify.commons.R.string.invalid_file_format)
        } catch (e: Exception) {
            // with a wrong password the file cannot be decrypted, which shows up as a read error
            if (password != null) activity.toast(R.string.wrong_backup_password) else activity.showErrorToast(e)
        }
    }

    private fun askForPassword(uri: Uri) {
        val input = AppCompatEditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = activity.getString(R.string.backup_password_needed)
        }
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val holder = FrameLayout(activity).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                val typed = input.text?.toString().orEmpty()
                if (typed.isNotEmpty()) importJson(uri, typed)
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(holder, this, R.string.backup_password_needed) { alertDialog ->
                    alertDialog.showKeyboard(input)
                }
            }
    }

    fun restoreMessages(backup: BackupSource, callback: (ImportResult) -> Unit) {
        ensureBackgroundThread {
            // a backup that can't be read to the end must never look like a full restore
            var stoppedEarly = false
            val extras = mutableListOf<ExtrasBackup>()
            try {
                // one text at a time, so a backup with lots of photos and videos still fits in memory
                backup.use { messages -> messages.forEach { original ->
                    val message = if (isUpsideDownCakePlus()) {
                        // workaround for messages not being imported on Android 14 when the device
                        // has a different subscriptionId (see #191)
                        when (original) {
                            is SmsBackup -> original.copy(subscriptionId = -1)
                            is MmsBackup -> original.copy(subscriptionId = -1)
                            is ExtrasBackup -> original
                        }
                    } else {
                        original
                    }
                    if (message is ExtrasBackup) extras.add(message)
                    try {
                        if (message.backupType == BackupType.SMS && config.importSms) {
                            messageWriter.writeSmsMessage(message as SmsBackup)
                            messagesImported++
                        } else if (message.backupType == BackupType.MMS && config.importMms) {
                            messageWriter.writeMmsMessage(message as MmsBackup)
                            messagesImported++
                        }
                    } catch (e: Exception) {
                        activity.showErrorToast(e)
                        messagesFailed++
                    }
                } }
            } catch (e: Throwable) { // also a picture too big for memory, or a damaged file
                stoppedEarly = true
                activity.showErrorToast(e.toString())
            } finally {
                try {
                    messageWriter.fixConversationDates()
                    // nicknames and stars come back once their texts are in place
                    extrasRestored = extras.sumOf { BackupExtras.restore(activity, it) }
                    refreshConversations()
                } catch (e: Exception) {
                    activity.showErrorToast(e)
                }
            }

            callback.invoke(
                when {
                    stoppedEarly && messagesImported > 0 -> ImportResult.IMPORT_PARTIAL
                    stoppedEarly -> ImportResult.IMPORT_FAIL
                    messagesImported == 0 && messagesFailed == 0 && extrasRestored > 0 -> ImportResult.IMPORT_OK
                    messagesImported == 0 && messagesFailed == 0 -> ImportResult.IMPORT_NOTHING_NEW
                    messagesFailed > 0 && messagesImported > 0 -> ImportResult.IMPORT_PARTIAL
                    messagesFailed > 0 -> ImportResult.IMPORT_FAIL
                    else -> ImportResult.IMPORT_OK
                }
            )
        }
    }

    private fun InputStream.importXml() {
        try {
            bufferedReader().use { reader ->
                val xmlParser = Xml.newPullParser().apply {
                    setInput(reader)
                }

                xmlParser.nextTag()
                xmlParser.require(XmlPullParser.START_TAG, null, "smses")

                var depth = 1
                while (depth != 0) {
                    when (xmlParser.next()) {
                        XmlPullParser.END_TAG -> depth--
                        XmlPullParser.START_TAG -> depth++
                    }

                    if (xmlParser.eventType != XmlPullParser.START_TAG) {
                        continue
                    }

                    try {
                        if (xmlParser.name == "sms") {
                            if (config.importSms) {
                                val message = xmlParser.readSms()
                                messageWriter.writeSmsMessage(message)
                                messagesImported++
                            } else {
                                xmlParser.skip()
                            }
                        } else {
                            xmlParser.skip()
                        }
                    } catch (e: Exception) {
                        activity.showErrorToast(e)
                        messagesFailed++
                    }
                }
                refreshConversations()
            }
            when {
                messagesFailed > 0 && messagesImported > 0 -> {
                    activity.toast(org.fossify.commons.R.string.importing_some_entries_failed)
                }

                messagesFailed > 0 -> activity.toast(org.fossify.commons.R.string.importing_failed)
                else -> activity.toast(org.fossify.commons.R.string.importing_successful)
            }
        } catch (_: Exception) {
            activity.toast(org.fossify.commons.R.string.invalid_file_format)
        }
    }

    private fun XmlPullParser.readSms(): SmsBackup {
        require(XmlPullParser.START_TAG, null, "sms")

        return SmsBackup(
            subscriptionId = 0,
            address = getAttributeValue(null, "address"),
            body = getAttributeValue(null, "body"),
            date = getAttributeValue(null, "date").toLong(),
            dateSent = getAttributeValue(null, "date").toLong(),
            locked = getAttributeValue(null, "locked").toInt(),
            protocol = getAttributeValue(null, "protocol"),
            read = getAttributeValue(null, "read").toInt(),
            status = getAttributeValue(null, "status").toInt(),
            type = getAttributeValue(null, "type").toInt(),
            serviceCenter = getAttributeValue(null, "service_center")
        )
    }

    private fun XmlPullParser.skip() {
        if (eventType != XmlPullParser.START_TAG) {
            throw IllegalStateException()
        }
        var depth = 1
        while (depth != 0) {
            when (next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
            }
        }
    }

    private fun getInputStreamFromUri(uri: Uri): InputStream? {
        return try {
            activity.contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            null
        }
    }

    private fun isFileXml(uri: Uri): Boolean {
        val inputStream = getInputStreamFromUri(uri)
        return inputStream?.bufferedReader()?.use { reader ->
            reader.readLine()?.startsWith("<?xml") == true
        } == true
    }

    private fun isXmlMimeType(mimeType: String): Boolean {
        return mimeType.equals("application/xml", ignoreCase = true)
                || mimeType.equals(other = "text/xml", ignoreCase = true)
    }
}
