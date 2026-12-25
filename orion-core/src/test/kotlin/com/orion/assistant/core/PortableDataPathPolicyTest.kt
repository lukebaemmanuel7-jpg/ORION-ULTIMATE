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
    }

    @Test fun acceptsAllDeclaredRootAreas() {
        PortableDataArea.entries.forEach { area ->
            val path = if (area == PortableDataArea.SECURITY) "security/system/item.bin" else "${area.directory}/item.bin"
            assertEquals(area, PortableDataPathPolicy.parse(path)?.area)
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


    @Test fun securityAreaOnlyAcceptsNonSecretSubdirectoriesAndPaths() {
        assertNotNull(PortableDataPathPolicy.parse("security/system/audit-record.json"))
        assertNotNull(PortableDataPathPolicy.parse("security/audit/event.json"))
        assertNotNull(PortableDataPathPolicy.parse("security/policies/retention.md"))
        listOf(
            "security/bridge-auth.json",
            "security/system/memory-keyring.json",
            "security/audit/api.token",
            "security/system/private.pem",
            "security/other/item.json"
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
