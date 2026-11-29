package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class PortableDataBundleCryptoTest {
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun encryptThenDecryptRestoresPayload() {
        val key = key()
        val original = "ORION portable memory — français".toByteArray(Charsets.UTF_8)
        val encrypted = ByteArrayOutputStream()
        val written = PortableDataBundleCrypto.encrypt(
            ByteArrayInputStream(original), encrypted, key, "memory/entry-1".toByteArray(), 1024
        )
        assertEquals(original.size.toLong(), written)

        val restored = ByteArrayOutputStream()
        val read = PortableDataBundleCrypto.decrypt(
            ByteArrayInputStream(encrypted.toByteArray()), restored, key,
            "memory/entry-1".toByteArray(), 1024
        )
        assertEquals(original.size.toLong(), read)
        assertTrue(original.contentEquals(restored.toByteArray()))
    }

    @Test fun wrongAuthenticatedContextRejectsPayload() {
        val key = key()
        val encrypted = ByteArrayOutputStream()
        PortableDataBundleCrypto.encrypt(
            ByteArrayInputStream(byteArrayOf(1, 2, 3)), encrypted, key,
            "bundle-a|documents/a.txt".toByteArray(), 100
        )
        assertFails {
            PortableDataBundleCrypto.decrypt(
                ByteArrayInputStream(encrypted.toByteArray()), ByteArrayOutputStream(), key,
                "bundle-b|documents/a.txt".toByteArray(), 100
            )
        }
    }

    @Test fun modifiedCiphertextIsRejected() {
        val key = key()
        val encrypted = ByteArrayOutputStream()
        PortableDataBundleCrypto.encrypt(
            ByteArrayInputStream("private data".toByteArray()), encrypted, key, byteArrayOf(), 100
        )
        val altered = encrypted.toByteArray()
        altered[altered.lastIndex] = (altered.last().toInt() xor 1).toByte()
        assertFails {
            PortableDataBundleCrypto.decrypt(
                ByteArrayInputStream(altered), ByteArrayOutputStream(), key, byteArrayOf(), 100
            )
        }
    }

    @Test fun encryptionEnforcesPlaintextQuota() {
        assertFails {
            PortableDataBundleCrypto.encrypt(
                ByteArrayInputStream(ByteArray(10)), ByteArrayOutputStream(), key(),
                byteArrayOf(), 9
            )
        }
    }

    @Test fun decryptionRejectsTruncatedHeaderAndTag() {
        assertFails {
            PortableDataBundleCrypto.decrypt(
                ByteArrayInputStream(byteArrayOf(1, 2)), ByteArrayOutputStream(), key(),
                byteArrayOf(), 100
            )
        }
        val key = key()
        val encrypted = ByteArrayOutputStream()
        PortableDataBundleCrypto.encrypt(
            ByteArrayInputStream(byteArrayOf()), encrypted, key, byteArrayOf(), 100
        )
        assertFails {
            PortableDataBundleCrypto.decrypt(
                ByteArrayInputStream(encrypted.toByteArray().dropLast(1).toByteArray()),
                ByteArrayOutputStream(), key, byteArrayOf(), 100
            )
        }
    }
    @Test fun zeroProgressStreamsCannotStallEncryptionOrDecryption() {
        fun zeroOnce(bytes: ByteArray) = object : java.io.InputStream() {
            private val delegate = ByteArrayInputStream(bytes)
            private var returnedZero = false
            override fun read(): Int = delegate.read()
            override fun read(target: ByteArray, offset: Int, length: Int): Int {
                if (!returnedZero) {
                    returnedZero = true
                    return 0
                }
                return delegate.read(target, offset, length)
            }
        }

        val key = key()
        val original = "zero progress must not hang".toByteArray()
        val encrypted = ByteArrayOutputStream()
        assertEquals(
            original.size.toLong(),
            PortableDataBundleCrypto.encrypt(zeroOnce(original), encrypted, key, byteArrayOf(7), 100)
        )
        val restored = ByteArrayOutputStream()
        assertEquals(
            original.size.toLong(),
            PortableDataBundleCrypto.decrypt(zeroOnce(encrypted.toByteArray()), restored, key, byteArrayOf(7), 100)
        )
        assertTrue(original.contentEquals(restored.toByteArray()))
    }

}
