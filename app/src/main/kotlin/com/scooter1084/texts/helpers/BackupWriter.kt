package com.scooter1084.texts.helpers

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import com.scooter1084.texts.models.MessagesBackup
import java.io.OutputStream

/**
 * Writes a backup one text at a time. The file looks exactly like before (one list of texts plus
 * nicknames and stars), so old and new backups open the same way.
 */
object BackupWriter {
    private val json = Json { encodeDefaults = true }

    /** Returns how many texts were saved. [onProgress] is told the count every so often. */
    fun write(
        context: Context,
        output: OutputStream,
        getSms: Boolean = true,
        getMms: Boolean = true,
        onProgress: (Int) -> Unit = {},
    ): Int {
        var count = 0
        writeList(output) { put ->
            MessagesReader(context).forEachMessageToExport(getSms, getMms) { message ->
                put(message)
                count++
                if (count % PROGRESS_EVERY == 0) onProgress(count)
            }
            // nicknames and stars go along with the texts
            BackupExtras.collect(context)?.let(put)
        }
        return count
    }

    /** Writes one JSON list, adding each item as [produce] hands it over. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    fun writeList(output: OutputStream, produce: (put: (MessagesBackup) -> Unit) -> Unit) {
        var first = true
        output.write(OPEN)
        produce { message ->
            if (!first) output.write(COMMA)
            first = false
            json.encodeToStream(MessagesBackup.serializer(), message, output)
        }
        output.write(CLOSE)
        output.flush()
    }

    private const val PROGRESS_EVERY = 100
    private val OPEN = '['.code
    private val COMMA = ','.code
    private val CLOSE = ']'.code
}
