package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PortableDataRecoverySourceRegistryTest {
    private val target = "data/memory/profile.bin"
    private val bytes = byteArrayOf(1, 2, 3)
    private val expected = PortableDataExpectedFile(
        3,
        "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"
    )

    @Test fun registersOnlyBytesMatchingTrustedSizeAndDigest() {
        val registry = PortableDataRecoverySourceRegistry()
        val candidate = registry.registerLocalBackup(
            "backup-1", target, expected, ByteArrayInputStream(bytes)
        )
        assertEquals(PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP, candidate.trust)
        assertEquals(listOf(candidate), registry.snapshotCandidates())
    }

    @Test fun rejectsDigestMismatchWithoutRegisteringCandidate() {
        val registry = PortableDataRecoverySourceRegistry()
        assertFailsWith<IllegalArgumentException> {
            registry.registerLocalBackup(
                "backup-1", target, expected, ByteArrayInputStream(byteArrayOf(3, 2, 1))
            )
        }
        assertEquals(emptyList(), registry.snapshotCandidates())
    }

    @Test fun rejectsOversizedAndTruncatedSources() {
        val registry = PortableDataRecoverySourceRegistry()
        assertFailsWith<IllegalArgumentException> {
            registry.registerLocalBackup(
                "large", target, expected, ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
            )
        }
        assertFailsWith<IllegalArgumentException> {
            registry.registerLocalBackup(
                "short", target, expected, ByteArrayInputStream(byteArrayOf(1, 2))
            )
        }
        assertEquals(emptyList(), registry.snapshotCandidates())
    }

    @Test fun rejectsNonCanonicalTargetAndUnsafeSourceId() {
        val registry = PortableDataRecoverySourceRegistry()
        assertFailsWith<IllegalArgumentException> {
            registry.registerLocalBackup(
                "../backup", target, expected, ByteArrayInputStream(bytes)
            )
        }
        assertFailsWith<IllegalArgumentException> {
            registry.registerLocalBackup(
                "backup", "data/memory/../profile.bin", expected, ByteArrayInputStream(bytes)
            )
        }
        assertEquals(emptyList(), registry.snapshotCandidates())
    }

    @Test fun failedReadDoesNotRegisterCandidate() {
        val registry = PortableDataRecoverySourceRegistry()
        val failing = object : java.io.InputStream() {
            override fun read(): Int = throw IOException("simulated source failure")
        }
        assertFailsWith<IOException> {
            registry.registerLocalBackup("backup-fail", target, expected, failing)
        }
        assertEquals(emptyList(), registry.snapshotCandidates())
    }
}
