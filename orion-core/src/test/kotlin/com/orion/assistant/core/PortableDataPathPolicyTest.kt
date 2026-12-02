package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class PortableDataPathPolicyTest {
    @Test fun acceptsKnownCanonicalDataCategories() {
        val parsed = PortableDataPathPolicy.parse("documents/notes/guide.pdf")
        assertNotNull(parsed)
        assertEquals(PortableDataArea.DOCUMENTS, parsed?.area)
        assertEquals("documents/notes/guide.pdf", parsed?.relativePath)
    }

    @Test fun rejectsTraversalAbsoluteAndAlternateSeparatorPaths() {
        listOf(
            "../memory/facts.enc",
            "memory/../../outside.txt",
            "/memory/facts.enc",
            "memory\\\\facts.enc",
            "unknown/file.bin",
            "memory/./facts.enc",
            "memory//facts.enc"
        ).forEach { assertNull("Expected rejection for $it", PortableDataPathPolicy.parse(it)) }
    }

    @Test fun rejectsControlCharactersAndOverlongPaths() {
        assertNull(PortableDataPathPolicy.parse("documents/bad\u0000name.txt"))
        assertNull(PortableDataPathPolicy.parse("documents/" + "x".repeat(520)))
    }

    @Test fun appliesCategorySpecificEntryQuota() {
        assertEquals(8L * 1024 * 1024, PortableDataPathPolicy.parse("memory/facts.enc")?.area?.maxEntryBytes)
        assertEquals(4L * 1024 * 1024 * 1024, PortableDataPathPolicy.parse("models/model.gguf")?.area?.maxEntryBytes)
    }
}
