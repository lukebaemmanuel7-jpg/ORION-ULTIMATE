package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PortableDataRecoveryStagingTest {
    private val target = "data/memory/profile.bin"
    private val bytes = byteArrayOf(1, 2, 3)
    private val digest = "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"
    private val expected = PortableDataExpectedFile(3, digest)
    private val candidate = PortableDataRecoveryCandidate(
        target, "backup-1", 3, digest, PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP
    )

    @Test fun stagesAndReadBackVerifiesWithoutTouchingLiveData() {
        val root = Files.createTempDirectory("orion-recovery-stage")
        val live = root.resolve("data/memory/profile.bin")
        Files.createDirectories(live.parent)
        Files.write(live, byteArrayOf(9, 9, 9))
        val stagingRoot = root.resolve(".recovery-staging")
        val staged = PortableDataRecoveryStaging(stagingRoot).stage(candidate, expected) {
            ByteArrayInputStream(bytes)
        }
        assertEquals(target, staged.targetPath)
        assertEquals(bytes.toList(), Files.readAllBytes(staged.stagedPath).toList())
        assertEquals(listOf<Byte>(9, 9, 9), Files.readAllBytes(live).toList())
        assertTrue(staged.stagedPath.startsWith(stagingRoot))
        staged.close()
        assertFalse(Files.exists(staged.stagedPath))
        assertTrue(Files.exists(live))
    }

    @Test fun rejectsChangedBytesAndCleansPartialSession() {
        val root = Files.createTempDirectory("orion-recovery-bad")
        val stagingRoot = root.resolve("staging")
        assertFailsWith<IllegalArgumentException> {
            PortableDataRecoveryStaging(stagingRoot).stage(candidate, expected) {
                ByteArrayInputStream(byteArrayOf(3, 2, 1))
            }
        }
        Files.list(stagingRoot).use { assertEquals(0L, it.count()) }
    }

    @Test fun rejectsLongAndTruncatedStreams() {
        val root = Files.createTempDirectory("orion-recovery-length")
        val stagingRoot = root.resolve("staging")
        val staging = PortableDataRecoveryStaging(stagingRoot)
        assertFailsWith<IllegalArgumentException> {
            staging.stage(candidate, expected) { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) }
        }
        assertFailsWith<IllegalArgumentException> {
            staging.stage(candidate, expected) { ByteArrayInputStream(byteArrayOf(1, 2)) }
        }
        Files.list(stagingRoot).use { assertEquals(0L, it.count()) }
    }

    @Test fun rejectsUnverifiedAndMismatchedCandidateMetadata() {
        val root = Files.createTempDirectory("orion-recovery-policy")
        val staging = PortableDataRecoveryStaging(root.resolve("staging"))
        assertFailsWith<IllegalArgumentException> {
            staging.stage(candidate.copy(trust = PortableDataRecoveryTrust.UNVERIFIED), expected) {
                ByteArrayInputStream(bytes)
            }
        }
        assertFailsWith<IllegalArgumentException> {
            staging.stage(candidate.copy(sha256 = "a".repeat(64)), expected) {
                ByteArrayInputStream(bytes)
            }
        }
    }

    @Test fun sourceFailureLeavesNoStagingSession() {
        val root = Files.createTempDirectory("orion-recovery-failure")
        val stagingRoot = root.resolve("staging")
        assertFailsWith<IOException> {
            PortableDataRecoveryStaging(stagingRoot).stage(candidate, expected) {
                object : java.io.InputStream() {
                    override fun read(): Int = throw IOException("simulated source failure")
                }
            }
        }
        Files.list(stagingRoot).use { assertEquals(0L, it.count()) }
    }
}
