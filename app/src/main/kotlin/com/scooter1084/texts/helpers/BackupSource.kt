package com.scooter1084.texts.helpers

import android.content.Context
import android.net.Uri
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeToSequence
import com.scooter1084.texts.models.MessagesBackup

/**
 * A backup file, read one text at a time each time it is opened, so even a backup full of photos
 * and videos never has to fit in memory all at once.
 */
class BackupSource(private val context: Context, private val uri: Uri, private val password: String?) {
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    fun <T> use(block: (Sequence<MessagesBackup>) -> T): T {
        val raw = context.contentResolver.openInputStream(uri)!!.buffered()
        return raw.use { input ->
            val plain = if (BackupCrypto.isEncrypted(input)) BackupCrypto.decrypt(input, password.orEmpty()).buffered() else input
            plain.use { stream ->
                block(Json.decodeToSequence(stream, MessagesBackup.serializer(), DecodeSequenceMode.ARRAY_WRAPPED))
            }
        }
    }
}
