package com.scooter1084.texts.helpers

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupCryptoTest {
    private val backup = """[{"body":"Hello there","address":"5550100123"}]""".repeat(200).toByteArray()

    private fun protect(password: String): ByteArray {
        val file = ByteArrayOutputStream()
        BackupCrypto.encrypt(file, password).use { it.write(backup) }
        return file.toByteArray()
    }

    @Test
    fun rightPasswordGivesBackTheSameBackup() {
        val protected = protect("scooter 123")
        val opened = BackupCrypto.decrypt(ByteArrayInputStream(protected), "scooter 123").readBytes()
        assertArrayEquals(backup, opened)
    }

    @Test
    fun protectedFileDoesNotContainTheMessages() {
        val text = String(protect("scooter 123"), Charsets.ISO_8859_1)
        assertFalse(text.contains("Hello there"))
        assertFalse(text.contains("5550100123"))
    }

    @Test
    fun wrongPasswordFails() {
        val protected = protect("scooter 123")
        try {
            val opened = BackupCrypto.decrypt(ByteArrayInputStream(protected), "wrong").readBytes()
            assertFalse("wrong password must not give the backup back", opened.contentEquals(backup))
        } catch (_: Exception) {
            // expected: the file cannot be opened
        }
    }

    @Test
    fun changedFileIsRejected() {
        val protected = protect("scooter 123")
        protected[protected.size / 2] = (protected[protected.size / 2].toInt() xor 1).toByte()
        try {
            BackupCrypto.decrypt(ByteArrayInputStream(protected), "scooter 123").readBytes()
            fail("a changed backup must not open")
        } catch (_: Exception) {
        }
    }

    @Test
    fun tellsProtectedAndPlainBackupsApart() {
        val protected = BufferedInputStream(ByteArrayInputStream(protect("pw")))
        val plain = BufferedInputStream(ByteArrayInputStream(backup))
        assertTrue(BackupCrypto.isEncrypted(protected))
        assertFalse(BackupCrypto.isEncrypted(plain))
        // checking must not use up the start of a plain backup
        assertArrayEquals(backup, plain.readBytes())
    }

    @Test
    fun sameBackupProtectedTwiceLooksDifferent() {
        assertFalse(protect("pw").contentEquals(protect("pw")))
    }
}
