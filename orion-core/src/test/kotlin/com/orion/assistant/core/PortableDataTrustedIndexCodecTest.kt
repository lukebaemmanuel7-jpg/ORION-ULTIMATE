package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class PortableDataTrustedIndexCodecTest {
    private val hashA = "a".repeat(64)
    private val hashB = "b".repeat(64)

    @Test fun roundTripsDeterministicallyAndSortsPaths() {
        val input = linkedMapOf(
            "data/knowledge/zeta.bin" to PortableDataExpectedFile(12, hashB),
            "data/memory/profile.bin" to PortableDataExpectedFile(0, hashA)
        )
        val encoded = PortableDataTrustedIndexCodec.encode(input)
        assertNotNull(encoded)
        val decoded = PortableDataTrustedIndexCodec.decode(encoded)
        assertEquals(input.toSortedMap(), decoded)
        assertEquals(encoded.toList(), PortableDataTrustedIndexCodec.encode(decoded!!)?.toList())
    }

    @Test fun rejectsNonCanonicalPathsAndInvalidFingerprints() {
        assertNull(PortableDataTrustedIndexCodec.encode(mapOf(
            "data/../outside" to PortableDataExpectedFile(1, hashA)
        )))
        assertNull(PortableDataTrustedIndexCodec.encode(mapOf(
            "data/memory/a.bin" to PortableDataExpectedFile(-1, hashA)
        )))
        assertNull(PortableDataTrustedIndexCodec.encode(mapOf(
            "data/memory/a.bin" to PortableDataExpectedFile(1, "ABC")
        )))
    }

    @Test fun rejectsUnsortedDuplicateAndNonCanonicalRecords() {
        val a = "data/memory/a.bin"
        val b = "data/memory/b.bin"
        val encA = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(a.toByteArray(Charsets.UTF_8))
        val encB = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(b.toByteArray(Charsets.UTF_8))
        val unsorted = "ORION-DATA-INDEX\n1\n2\n$encB\t1\t$hashB\n$encA\t1\t$hashA\n"
            .toByteArray(Charsets.UTF_8)
        assertNull(PortableDataTrustedIndexCodec.decode(unsorted))
        val duplicate = "ORION-DATA-INDEX\n1\n2\n$encA\t1\t$hashA\n$encA\t1\t$hashA\n"
            .toByteArray(Charsets.UTF_8)
        assertNull(PortableDataTrustedIndexCodec.decode(duplicate))
    }

    @Test fun rejectsMalformedUtf8AndTrailingBytes() {
        assertNull(PortableDataTrustedIndexCodec.decode(byteArrayOf(0xC3.toByte(), 0x28)))
        val valid = PortableDataTrustedIndexCodec.encode(mapOf(
            "data/memory/a.bin" to PortableDataExpectedFile(1, hashA)
        ))!!
        assertNull(PortableDataTrustedIndexCodec.decode(valid + byteArrayOf(0x20)))
    }
}
