package com.scooter1084.texts.helpers

import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeToSequence
import com.scooter1084.texts.models.MessagesBackup
import com.scooter1084.texts.models.SmsBackup
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupWriterTest {
    private val texts: List<MessagesBackup> = (1..250).map {
        SmsBackup(
            subscriptionId = 1, address = "555010$it", body = "Text number $it, with \"quotes\" and emoji 🧡",
            date = 1_700_000_000_000 + it, dateSent = 0, locked = 0, protocol = null, read = it % 2,
            status = -1, type = 1, serviceCenter = null,
        )
    }

    private fun writeOneAtATime(items: List<MessagesBackup>): String {
        val out = ByteArrayOutputStream()
        BackupWriter.writeList(out) { put -> items.forEach(put) }
        return out.toString(Charsets.UTF_8.name())
    }

    @Test
    fun aBackupSavedOneTextAtATimeLooksExactlyLikeTheOldKind() {
        val old = Json { encodeDefaults = true }.encodeToString(texts)
        assertEquals(old, writeOneAtATime(texts))
    }

    @Test
    fun anEmptyBackupIsAnEmptyList() {
        assertEquals("[]", writeOneAtATime(emptyList()))
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Test
    fun aBackupComesBackOneTextAtATime() {
        val file = writeOneAtATime(texts).toByteArray()
        val back = Json.decodeToSequence(ByteArrayInputStream(file), MessagesBackup.serializer(), DecodeSequenceMode.ARRAY_WRAPPED).toList()
        assertEquals(texts, back)
    }
}
