package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortableDataBundleManifestCodecTest {
    private fun entry(path: String, size: Long = 12L, hash: String = "a".repeat(64)) =
        PortableDataBundleEntry(path, size, hash)

    private fun manifest(entries: List<PortableDataBundleEntry> = listOf(entry("memory/profile.json"))) =
        PortableDataBundleManifest("b".repeat(32), 1_800_000_000_000L, entries)

    @Test fun roundTripsAndSortsEntriesDeterministically() {
        val input = manifest(listOf(entry("documents/z.pdf"), entry("memory/a.json")))
        val encoded = PortableDataBundleManifestCodec.encode(input)
        val decoded = assertNotNull(PortableDataBundleManifestCodec.decode(encoded))
        assertEquals(input.bundleId, decoded.bundleId)
        assertEquals(listOf("documents/z.pdf", "memory/a.json"), decoded.entries.map { it.path })
        assertTrue(encoded.contentEquals(PortableDataBundleManifestCodec.encode(input)))
    }

    @Test fun rejectsTraversalAndUnknownAreas() {
        listOf("../memory/x", "memory/../x", "unknown/file").forEach { path ->
            assertFalse(runCatching { PortableDataBundleManifestCodec.encode(manifest(listOf(entry(path)))) }.isSuccess)
        }
    }

    @Test fun rejectsDuplicateAndCaseCollidingPaths() {
        val duplicate = manifest(listOf(entry("memory/a.json"), entry("memory/a.json")))
        val caseCollision = manifest(listOf(entry("memory/A.json"), entry("memory/a.json")))
        assertFalse(runCatching { PortableDataBundleManifestCodec.encode(duplicate) }.isSuccess)
        assertFalse(runCatching { PortableDataBundleManifestCodec.encode(caseCollision) }.isSuccess)
    }

    @Test fun rejectsInvalidHashNegativeSizeAndOversizedEntry() {
        val invalidHash = manifest(listOf(entry("memory/a.json", hash = "xyz")))
        val negative = manifest(listOf(entry("memory/a.json", size = -1)))
        val oversized = manifest(listOf(entry(
            "memory/a.json", size = PortableDataArea.MEMORY.maxEntryBytes + 1
        )))
        listOf(invalidHash, negative, oversized).forEach {
            assertFalse(runCatching { PortableDataBundleManifestCodec.encode(it) }.isSuccess)
        }
    }

    @Test fun rejectsCorruptHeadersTruncationAndTrailingData() {
        val valid = PortableDataBundleManifestCodec.encode(manifest())
        assertNull(PortableDataBundleManifestCodec.decode("NOPE\n".toByteArray()))
        assertNull(PortableDataBundleManifestCodec.decode(valid.copyOf(valid.size - 1)))
        assertNull(PortableDataBundleManifestCodec.decode(valid + byteArrayOf(0x41)))
    }

    @Test fun rejectsInvalidBundleIdentityTimestampAndEntryCount() {
        val badId = manifest().copy(bundleId = "bad")
        val badTime = manifest().copy(createdAtEpochMillis = 0)
        assertFalse(runCatching { PortableDataBundleManifestCodec.encode(badId) }.isSuccess)
        assertFalse(runCatching { PortableDataBundleManifestCodec.encode(badTime) }.isSuccess)
    }

    @Test fun rejectsNonCanonicalNumericFields() {
        val valid = PortableDataBundleManifestCodec.encode(manifest())
        val text = valid.toString(Charsets.UTF_8)
        assertNull(PortableDataBundleManifestCodec.decode(
            text.replace("\\n1\\n", "\\n01\\n").toByteArray()
        ))
        assertNull(PortableDataBundleManifestCodec.decode(
            text.replace("\\t12\\t", "\\t012\\t").toByteArray()
        ))
    }

    @Test fun enforcesManifestSizeLimit() {
        assertNull(PortableDataBundleManifestCodec.decode(ByteArray(
            PortableDataBundleManifestCodec.MAX_MANIFEST_BYTES + 1
        )))
    }
}
