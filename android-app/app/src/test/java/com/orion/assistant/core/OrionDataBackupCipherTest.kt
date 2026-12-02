package com.orion.assistant.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OrionDataBackupCipherTest {
    private val cipher = OrionDataBackupCipher()
    private val passphrase = "ORION-portable-backup-2026".toCharArray()

    @Test fun roundTripPreservesArbitraryBytes() {
        val plain = ByteArray(4096) { ((it * 37) % 256).toByte() }
        val encrypted = cipher.encrypt(plain, passphrase)
        assertArrayEquals(plain, cipher.decrypt(encrypted, passphrase))
    }

    @Test fun encryptionUsesFreshSaltAndNonce() {
        val plain = "ORION DATA".toByteArray()
        val first = cipher.encrypt(plain, passphrase)
        val second = cipher.encrypt(plain, passphrase)
        assertNotEquals(first.toList(), second.toList())
    }

    @Test fun wrongPassphraseCannotDecrypt() {
        val encrypted = cipher.encrypt("private data".toByteArray(), passphrase)
        assertThrows(SecurityException::class.java) {
            cipher.decrypt(encrypted, "incorrect-passphrase".toCharArray())
        }
    }

    @Test fun modifiedHeaderOrCiphertextIsRejected() {
        val encrypted = cipher.encrypt("integrity".toByteArray(), passphrase)
        encrypted[9] = (encrypted[9].toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            cipher.decrypt(encrypted, passphrase)
        }
    }

    @Test fun truncatedEnvelopeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            cipher.decrypt(byteArrayOf(1, 2, 3), passphrase)
        }
    }

    @Test fun shortPassphraseIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            cipher.encrypt(byteArrayOf(1), "short".toCharArray())
        }
    }
}
