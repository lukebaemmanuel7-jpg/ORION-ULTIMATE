package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionTextDocumentPolicyTest {

    @Test
    fun decodesFrenchUtf8AndRemovesNullCharacters() {
        val bytes = "Télécommunication\u0000 et réseau".toByteArray(Charsets.UTF_8)

        assertEquals("Télécommunication et réseau", OrionTextDocumentPolicy.decode(bytes))
    }

    @Test
    fun rejectsEmptyAndWhitespaceOnlyDocuments() {
        assertTrue(runCatching { OrionTextDocumentPolicy.decode(byteArrayOf()) }.isFailure)
        assertTrue(runCatching {
            OrionTextDocumentPolicy.decode("   \n\t".toByteArray(Charsets.UTF_8))
        }.isFailure)
    }

    @Test
    fun rejectsMalformedUtf8InsteadOfSilentlyCorruptingIt() {
        assertTrue(runCatching {
            OrionTextDocumentPolicy.decode(byteArrayOf(0xC3.toByte(), 0x28))
        }.isFailure)
    }

    @Test
    fun rejectsDocumentsAboveByteLimit() {
        val oversized = ByteArray(OrionTextDocumentPolicy.MAX_BYTES + 1) { 0x41 }
        assertTrue(runCatching { OrionTextDocumentPolicy.decode(oversized) }.isFailure)
    }

    @Test
    fun boundsStoredTextLength() {
        val input = "x".repeat(OrionTextDocumentPolicy.MAX_CHARACTERS + 100)
        assertEquals(
            OrionTextDocumentPolicy.MAX_CHARACTERS,
            OrionTextDocumentPolicy.decode(input.toByteArray(Charsets.UTF_8)).length
        )
    }
}
