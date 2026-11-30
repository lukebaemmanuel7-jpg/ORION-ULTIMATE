package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class PortableDataTransactionJournalTest {
    private fun hash(bytes: ByteArray) =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test fun canonicalJournalRoundTripsDeterministically() {
        val entries = listOf(
            PortableDataTransactionEntry("data/knowledge/facts.txt", false, newSize = 4L, newSha256 = hash("fact".toByteArray())),
            PortableDataTransactionEntry("data/memory/profile.txt", true, 1L, hash(byteArrayOf(1)), 3L, hash(byteArrayOf(2, 3, 4)))
        )
        val first = PortableDataTransactionJournalCodec.encode(entries)
        val second = PortableDataTransactionJournalCodec.encode(entries.reversed())
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(first.toList(), second.toList())
        assertEquals(entries.sortedBy { it.path },
            PortableDataTransactionJournalCodec.decode(first)?.entries)
    }

    @Test fun duplicateAndNonCanonicalPathsAreRejected() {
        assertNull(PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/a.txt", false, newSize = 0L, newSha256 = hash(byteArrayOf())),
            PortableDataTransactionEntry("data/memory/a.txt", true, 1L, hash(byteArrayOf(1)), 0L, hash(byteArrayOf()))
        )))
        assertNull(PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/../outside.txt", false)
        )))
    }

    @Test fun malformedAndOversizedJournalsAreRejected() {
        assertNull(PortableDataTransactionJournalCodec.decode("not a journal".toByteArray()))
        assertNull(PortableDataTransactionJournalCodec.decode(ByteArray(1_048_577)))
        val valid = PortableDataTransactionJournalCodec.encode(
            listOf(PortableDataTransactionEntry("data/memory/a.txt", false))
        )!!
        assertNull(PortableDataTransactionJournalCodec.decode(valid.copyOf(valid.size - 1)))
    }

    @Test fun nonCanonicalCountAndEntryOrderAreRejected() {
        val valid = PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/a.txt", false)
        ))!!.toString(Charsets.UTF_8)
        assertNull(PortableDataTransactionJournalCodec.decode(
            valid.replace("PREPARED\n1\n", "PREPARED\n01\n").toByteArray()
        ))
        val two = PortableDataTransactionJournalCodec.encode(listOf(
            PortableDataTransactionEntry("data/memory/a.txt", false),
            PortableDataTransactionEntry("data/memory/b.txt", false, newSize = 0L, newSha256 = hash(byteArrayOf()))
        ))!!.toString(Charsets.UTF_8)
        val lines = two.split('\n')
        val reversed = (lines.take(4) + lines[5] + lines[4] + "").joinToString("\n")
        assertNull(PortableDataTransactionJournalCodec.decode(reversed.toByteArray()))
    }
}
