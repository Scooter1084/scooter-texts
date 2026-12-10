package com.scooter1084.texts.helpers

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for message backups.
 * File layout: a short marker, a random salt, a random nonce, then the backup encrypted with AES-256-GCM.
 * The key comes from the password through PBKDF2, so the file is useless without the password.
 */
object BackupCrypto {
    private val MARKER = "SCOOTERTEXTS-ENC1".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val ITERATIONS = 210_000

    /** Wraps [output] so everything written to it is encrypted with [password]. */
    fun encrypt(output: OutputStream, password: String): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        output.write(MARKER)
        output.write(salt)
        output.write(nonce)
        return CipherOutputStream(output, cipher(Cipher.ENCRYPT_MODE, password, salt, nonce))
    }

    /** True when the stream starts with the marker of a password-protected backup. Leaves the stream at its start. */
    fun isEncrypted(input: BufferedInputStream): Boolean {
        input.mark(MARKER.size)
        val start = ByteArray(MARKER.size)
        val read = input.readNBytesCompat(start)
        input.reset()
        return read == MARKER.size && start.contentEquals(MARKER)
    }

    /** Wraps a password-protected backup so reading gives the original file. A wrong password fails while reading. */
    fun decrypt(input: InputStream, password: String): InputStream {
        val marker = ByteArray(MARKER.size)
        val salt = ByteArray(SALT_BYTES)
        val nonce = ByteArray(NONCE_BYTES)
        require(input.readNBytesCompat(marker) == marker.size && marker.contentEquals(MARKER)) { "Not a protected backup" }
        require(input.readNBytesCompat(salt) == salt.size && input.readNBytesCompat(nonce) == nonce.size) { "Backup is cut short" }
        return CipherInputStream(input, cipher(Cipher.DECRYPT_MODE, password, salt, nonce))
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        }
    }

    private fun InputStream.readNBytesCompat(target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val count = read(target, total, target.size - total)
            if (count < 0) break
            total += count
        }
        return total
    }
}
