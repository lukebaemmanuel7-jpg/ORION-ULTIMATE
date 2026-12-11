package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortableDataPathPolicyTest {
    @Test fun acceptsKnownPortableAreas() {
        val parsed = PortableDataPathPolicy.parse("documents/manuals/guide.pdf")
        assertNotNull(parsed)
        assertEquals(PortableDataArea.DOCUMENTS, parsed.area)
        assertEquals("data/documents/manuals/guide.pdf", parsed.normalizedPath)
        assertEquals("documents/manuals/guide.pdf", parsed.relativePath)
    }

    @Test fun acceptsAllDeclaredRootAreas() {
        PortableDataArea.entries.forEach { area ->
            assertEquals(area, PortableDataPathPolicy.parse("${area.directory}/item.bin")?.area)
        }
    }

    @Test fun rejectsTraversalAbsoluteAndAlternateSeparators() {
        listOf(
            "../memory/a", "memory/../a", "memory/../../a", "/memory/a",
            "\\memory\\a", "memory\\a", "memory//a", "memory/./a"
        ).forEach { assertNull(PortableDataPathPolicy.parse(it), it) }
    }

    @Test fun rejectsUnknownRootsHiddenAndUriLikePaths() {
        listOf(
            "unknown/file", ".memory/file", "memory/.staging", "memory/a:b",
            "memory/file\u0000name", "memory/file\nname", "documents/CON.txt", "documents/aux", "memory/trailing.", "memory/trailing "
        ).forEach { assertNull(PortableDataPathPolicy.parse(it), it) }
    }

    @Test fun enforcesPerAreaAndBundleQuotas() {
        assertTrue(PortableDataPathPolicy.accepts("memory/snapshot.json", 1024))
        assertFalse(PortableDataPathPolicy.accepts(
            "memory/snapshot.json", PortableDataArea.MEMORY.maxEntryBytes + 1
        ))
        assertFalse(PortableDataPathPolicy.accepts("documents/book.pdf", -1))
        assertFalse(PortableDataPathPolicy.accepts("documents/book.pdf", Long.MAX_VALUE))
    }

    @Test fun rejectsExcessiveDepthAndLength() {
        assertNull(PortableDataPathPolicy.parse("memory/a/b/c/d/e/f/g/h/i/j/k"))
        assertNull(PortableDataPathPolicy.parse("memory/" + "a".repeat(250)))
    }
}
