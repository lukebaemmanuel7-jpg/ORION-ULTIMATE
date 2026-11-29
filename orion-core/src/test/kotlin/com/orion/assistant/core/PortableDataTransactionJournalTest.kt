package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class PortableDataTransactionJournalTest {
    @Test fun canonicalJournalRoundTripsDeterministically() {
        val entries = listOf(
            PortableDataTransactionEntry("data/knowledge/facts.txt", false),
            PortableDataTransactionEntry("data/memory/profile.txt", true)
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
            PortableDataTransactionEntry("data/memory/a.txt", false),
            PortableDataTransactionEntry("data/memory/a.txt", true)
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
}
