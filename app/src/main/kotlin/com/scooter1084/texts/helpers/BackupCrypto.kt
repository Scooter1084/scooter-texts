package com.scooter1084.texts.helpers

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for message backups, with AES-256-GCM. The key comes from the password
 * through PBKDF2, so the file is useless without the password.
 *
 * New backups (marker ENC2) are written in pieces of up to 1 MB, each sealed on its own:
 *   marker, 16-byte salt, 8-byte nonce start, then pieces of
 *   [4-byte length][1 byte: 1 for the last piece, else 0][sealed data].
 * Each piece uses the nonce start plus its number, and its "last piece" byte is sealed in with it,
 * so pieces cannot be swapped, dropped or cut off unnoticed. Working in pieces keeps memory use
 * small however big the backup is.
 *
 * Older backups (marker ENC1, the whole file sealed as one) can still be opened.
 */
object BackupCrypto {
    private val MARKER_V1 = "SCOOTERTEXTS-ENC1".toByteArray(Charsets.US_ASCII)
    private val MARKER_V2 = "SCOOTERTEXTS-ENC2".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val NONCE_START_BYTES = 8
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8
    private const val ITERATIONS = 210_000
    private const val PIECE_BYTES = 1024 * 1024
    private const val LAST: Byte = 1
    private const val NOT_LAST: Byte = 0

    /** Wraps [output] so everything written to it is encrypted with [password]. Close it to finish the backup. */
    fun encrypt(output: OutputStream, password: String): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonceStart = ByteArray(NONCE_START_BYTES).also(random::nextBytes)
        output.write(MARKER_V2)
        output.write(salt)
        output.write(nonceStart)
        return PieceWriter(output, key(password, salt), nonceStart)
    }

    /** True when the stream starts with the marker of a password-protected backup. Leaves the stream at its start. */
    fun isEncrypted(input: BufferedInputStream): Boolean {
        input.mark(MARKER_V2.size)
        val start = ByteArray(MARKER_V2.size)
        val read = input.readFully(start)
        input.reset()
        return read == start.size && (start.contentEquals(MARKER_V1) || start.contentEquals(MARKER_V2))
    }

    /** Wraps a password-protected backup so reading gives the original file. A wrong password fails while reading. */
    fun decrypt(input: InputStream, password: String): InputStream {
        val marker = ByteArray(MARKER_V2.size)
        require(input.readFully(marker) == marker.size) { "Not a protected backup" }
        val salt = ByteArray(SALT_BYTES)
        return when {
            marker.contentEquals(MARKER_V2) -> {
                val nonceStart = ByteArray(NONCE_START_BYTES)
                require(input.readFully(salt) == salt.size && input.readFully(nonceStart) == nonceStart.size) { "Backup is cut short" }
                PieceReader(input, key(password, salt), nonceStart)
            }

            marker.contentEquals(MARKER_V1) -> {
                val nonce = ByteArray(NONCE_BYTES)
                require(input.readFully(salt) == salt.size && input.readFully(nonce) == nonce.size) { "Backup is cut short" }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(TAG_BITS, nonce))
                }
                CipherInputStream(input, cipher)
            }

            else -> throw IllegalArgumentException("Not a protected backup")
        }
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    private fun pieceCipher(mode: Int, key: SecretKeySpec, nonceStart: ByteArray, number: Int, last: Byte): Cipher {
        val nonce = ByteBuffer.allocate(NONCE_BYTES).put(nonceStart).putInt(number).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(byteArrayOf(last))
        }
    }

    private fun InputStream.readFully(target: ByteArray, length: Int = target.size): Int {
        var total = 0
        while (total < length) {
            val count = read(target, total, length - total)
            if (count < 0) break
            total += count
        }
        return total
    }

    private class PieceWriter(private val out: OutputStream, private val key: SecretKeySpec, private val nonceStart: ByteArray) : OutputStream() {
        private val buffer = ByteArray(PIECE_BYTES)
        private var filled = 0
        private var number = 0
        private var closed = false

        override fun write(b: Int) {
            if (filled == buffer.size) flushPiece(NOT_LAST)
            buffer[filled++] = b.toByte()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var offset = off
            var left = len
            while (left > 0) {
                if (filled == buffer.size) flushPiece(NOT_LAST)
                val count = minOf(left, buffer.size - filled)
                System.arraycopy(b, offset, buffer, filled, count)
                filled += count
                offset += count
                left -= count
            }
        }

        private fun flushPiece(last: Byte) {
            val sealed = pieceCipher(Cipher.ENCRYPT_MODE, key, nonceStart, number++, last).doFinal(buffer, 0, filled)
            out.write(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(filled).array())
            out.write(last.toInt())
            out.write(sealed)
            filled = 0
        }

        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            flushPiece(LAST)
            out.close()
        }
    }

    private class PieceReader(private val input: InputStream, private val key: SecretKeySpec, private val nonceStart: ByteArray) : InputStream() {
        private var piece = ByteArray(0)
        private var position = 0
        private var number = 0
        private var sawLast = false

        /** Loads the next piece. Returns false at the proper end of the backup. */
        private fun nextPiece(): Boolean {
            if (sawLast) return false
            val header = ByteArray(Int.SIZE_BYTES + 1)
            if (input.readFully(header) != header.size) throw IOException("Backup is cut short")
            val length = ByteBuffer.wrap(header, 0, Int.SIZE_BYTES).int
            val last = header[Int.SIZE_BYTES]
            if (length < 0 || length > PIECE_BYTES || (last != LAST && last != NOT_LAST)) throw IOException("Backup is damaged")
            val sealed = ByteArray(length + TAG_BYTES)
            if (input.readFully(sealed) != sealed.size) throw IOException("Backup is cut short")
            piece = try {
                pieceCipher(Cipher.DECRYPT_MODE, key, nonceStart, number++, last).doFinal(sealed)
            } catch (e: Exception) {
                throw IOException("Wrong password, or the backup is damaged", e)
            }
            position = 0
            sawLast = last == LAST
            return true
        }

        override fun read(): Int {
            while (position == piece.size) {
                if (!nextPiece()) return -1
            }
            return piece[position++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == piece.size) {
                if (!nextPiece()) return -1
            }
            val count = minOf(len, piece.size - position)
            System.arraycopy(piece, position, b, off, count)
            position += count
            return count
        }

        override fun close() = input.close()
    }
}
