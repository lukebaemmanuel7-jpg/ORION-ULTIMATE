package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionMemoryJournalCodecIntegrationTest {
    private fun fact(
        id: String = "fact-1",
        subject: String = "ORION",
        createdAt: Long = 123L
    ) = OrionMemoryFact(
        id = id,
        subject = subject,
        predicate = "mode",
        value = "offline",
        content = "ORION fonctionne hors ligne.",
        source = "test",
        createdAtMillis = createdAt,
        confidence = 0.9,
        tags = setOf("local", "français")
    )

    @Test
    fun roundTripPreservesUnicodeAndAllStructuredFields() {
        val original = listOf(fact(), fact(id = "fact-2", subject = "Mémoire"))
        assertEquals(original, OrionMemoryJournalCodec.decode(OrionMemoryJournalCodec.encode(original)))
    }

    @Test
    fun malformedRecordFailsClosedInsteadOfSilentlyDroppingIt() {
        val valid = OrionMemoryJournalCodec.encode(listOf(fact()))
        var rejected = false
        try {
            OrionMemoryJournalCodec.decode(valid + "\nnot-a-valid-record")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun duplicateIdentifiersAreRejected() {
        var rejected = false
        try {
            OrionMemoryJournalCodec.encode(listOf(fact(), fact(subject = "Another subject")))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun blankFactIdentifiersAreRejected() {
        var rejected = false
        try {
            fact(id = " ")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun negativeTimestampsAreRejected() {
        var rejected = false
        try {
            fact(createdAt = -1L)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun journalSizeLimitIsEnforced() {
        var rejected = false
        try {
            OrionMemoryJournalCodec.decode("x".repeat(OrionMemoryJournalCodec.MAX_JOURNAL_BYTES + 1))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun fileRepositoryDoesNotRestorePartialDataFromCorruptJournal() {
        val directory = createTempDir(prefix = "orion-memory-corruption")
        try {
            val journal = java.io.File(directory, "facts.tsv")
            journal.writeText(
                OrionMemoryJournalCodec.encode(listOf(fact())) + "\ninvalid-record",
                Charsets.UTF_8
            )
            var rejected = false
            try {
                OrionStructuredMemoryFileRepository(journal)
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
            assertTrue(rejected)
        } finally {
            directory.deleteRecursively()
        }
    }
}
