package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortableModelArchivePolicyTest {
    private val hash = "a".repeat(64)

    @Test fun acceptsCanonicalModelEntry() {
        val entry = PortableModelArchivePolicy.parse("$hash.gguf")
        assertEquals(PortableArchiveEntryKind.MODEL, entry?.kind)
        assertEquals("$hash.gguf", entry?.modelFileName)
    }

    @Test fun acceptsManifestOnlyWhenBoundToExactModelName() {
        val entry = PortableModelArchivePolicy.parse("$hash.gguf.orion.properties")
        assertEquals(PortableArchiveEntryKind.MANIFEST, entry?.kind)
        assertEquals("$hash.gguf", entry?.modelFileName)
    }

    @Test fun rejectsTraversalAndAbsolutePaths() {
        assertNull(PortableModelArchivePolicy.parse("../$hash.gguf"))
        assertNull(PortableModelArchivePolicy.parse("/$hash.gguf"))
        assertNull(PortableModelArchivePolicy.parse("folder/$hash.gguf"))
        assertNull(PortableModelArchivePolicy.parse("folder\\\\$hash.gguf"))
    }

    @Test fun rejectsUppercaseAndNonCanonicalNames() {
        assertNull(PortableModelArchivePolicy.parse("$hash.GGUF"))
        assertNull(PortableModelArchivePolicy.parse(hash.uppercase() + ".gguf"))
        assertNull(PortableModelArchivePolicy.parse("model.gguf"))
    }

    @Test fun rejectsUnrelatedAndOversizedNames() {
        assertNull(PortableModelArchivePolicy.parse("manifest.json"))
        assertNull(PortableModelArchivePolicy.parse(""))
        assertNull(PortableModelArchivePolicy.parse("x".repeat(97)))
    }
}
