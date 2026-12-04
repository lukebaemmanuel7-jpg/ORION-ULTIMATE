package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class PortableDataPathPolicyTest {
    @Test
    fun acceptsCanonicalPathInsideKnownDataArea() {
        val parsed = PortableDataPathPolicy.parse("memory/facts.tsv")
        assertNotNull(parsed)
        assertEquals(PortableDataArea.MEMORY, parsed!!.area)
        assertEquals("memory/facts.tsv", parsed.normalizedPath)
        assertEquals("memory/facts.tsv", parsed.relativePath)
    }

    @Test
    fun rejectsTraversalAbsoluteHiddenAndUnknownAreas() {
        listOf(
            "../memory/facts.tsv",
            "memory/../../outside.txt",
            "/memory/facts.tsv",
            "unknown/facts.tsv",
            "memory/.private",
            "memory\\facts.tsv",
            "memory//facts.tsv"
        ).forEach { assertNull("Must reject $it", PortableDataPathPolicy.parse(it)) }
    }

    @Test
    fun exposesPerAreaEntryLimits() {
        assertEquals(8L * 1024 * 1024, PortableDataArea.MEMORY.maxEntryBytes)
        assertEquals(64L * 1024 * 1024, PortableDataArea.DOCUMENTS.maxEntryBytes)
    }
}
