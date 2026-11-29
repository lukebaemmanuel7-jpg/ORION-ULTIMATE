package com.orion.assistant.core

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FileSha256Test {
    @Test
    fun hashesEmptyFile() {
        val file = File.createTempFile("orion-empty", ".bin")
        try {
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                FileSha256.of(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun detectsContentChanges() {
        val file = File.createTempFile("orion-checksum", ".bin")
        try {
            file.writeBytes("ORION".toByteArray(Charsets.UTF_8))
            val original = FileSha256.of(file)
            file.writeBytes("ORION!".toByteArray(Charsets.UTF_8))
            assertNotEquals(original, FileSha256.of(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun matchesKnownDigest() {
        val file = File.createTempFile("orion-known", ".bin")
        try {
            val bytes = "abc".toByteArray(Charsets.UTF_8)
            file.writeBytes(bytes)
            val expected = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertEquals(expected, FileSha256.of(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsMissingFile() {
        val file = File.createTempFile("orion-missing", ".bin")
        file.delete()
        assertThrows(IllegalArgumentException::class.java) { FileSha256.of(file) }
    }
}
