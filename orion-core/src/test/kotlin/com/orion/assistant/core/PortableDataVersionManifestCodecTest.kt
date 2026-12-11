package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PortableDataVersionManifestCodecTest {
    private val files = mapOf(
        "data/knowledge/facts.bin" to PortableDataExpectedFile(12, "a".repeat(64)),
        "data/memory/profile.bin" to PortableDataExpectedFile(8, "b".repeat(64))
    )
    private fun manifest() = PortableDataVersionManifest(
        "1".repeat(32), 3, 1_800_000_000_000L, "2".repeat(32), files
    )

    @Test fun deterministicRoundTripPreservesSortedFilesAndParent() {
        val encoded = PortableDataVersionManifestCodec.encode(manifest())
        assertNotNull(encoded)
        val decoded = PortableDataVersionManifestCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(manifest(), decoded)
        assertEquals(20L, decoded.totalBytes)
        assertEquals(encoded.toList(), PortableDataVersionManifestCodec.encode(decoded)?.toList())
    }

    @Test fun rejectsMalformedIdentityPathAndFingerprint() {
        assertNull(PortableDataVersionManifestCodec.encode(manifest().copy(snapshotId="../bad")))
        assertNull(PortableDataVersionManifestCodec.encode(manifest().copy(parentSnapshotId="1".repeat(32))))
        assertNull(PortableDataVersionManifestCodec.encode(manifest().copy(
            files = mapOf("data/../secret" to PortableDataExpectedFile(1, "a".repeat(64)))
        )))
        assertNull(PortableDataVersionManifestCodec.encode(manifest().copy(
            files = mapOf("data/memory/profile.bin" to PortableDataExpectedFile(1, "Z".repeat(64)))
        )))
    }

    @Test fun rejectsNonCanonicalAndTamperedBytes() {
        val encoded = PortableDataVersionManifestCodec.encode(manifest())!!
        val tampered = encoded.copyOf().also { it[it.lastIndex - 2] = 'Z'.code.toByte() }
        assertNull(PortableDataVersionManifestCodec.decode(tampered))
        assertNull(PortableDataVersionManifestCodec.decode(encoded + byteArrayOf(0)))
    }
}
