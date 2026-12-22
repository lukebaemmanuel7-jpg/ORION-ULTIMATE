package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PortableDataRecoveryPlannerTest {
    private val target = "data/memory/profile.bin"
    private val bytes = byteArrayOf(1, 2, 3)
    private val digest = "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"
    private val expected = mapOf(target to PortableDataExpectedFile(3, digest))
    private val audit = PortableDataIntegrityReport(
        filesScanned = 1,
        bytesScanned = 3,
        findings = listOf(
            PortableDataIntegrityFinding(
                PortableDataIntegrityCode.SHA256_MISMATCH,
                target,
                "Changed"
            )
        )
    )

    @Test fun choosesTrustedLocalBackupBeforeSignedArchiveDeterministically() {
        val plans = PortableDataRecoveryPlanner().plan(
            audit,
            expected,
            listOf(
                PortableDataRecoveryCandidate(
                    target, "archive-z", 3, digest,
                    PortableDataRecoveryTrust.SIGNATURE_VERIFIED_ARCHIVE
                ),
                PortableDataRecoveryCandidate(
                    target, "backup-b", 3, digest,
                    PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP
                ),
                PortableDataRecoveryCandidate(
                    target, "backup-a", 3, digest,
                    PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP
                )
            )
        )

        assertEquals(PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY, plans.single().decision)
        assertEquals("backup-a", plans.single().selectedSourceId)
    }

    @Test fun rejectsUnverifiedOrFingerprintMismatchedCopies() {
        val plans = PortableDataRecoveryPlanner().plan(
            audit,
            expected,
            listOf(
                PortableDataRecoveryCandidate(
                    target, "untrusted", 3, digest,
                    PortableDataRecoveryTrust.UNVERIFIED
                ),
                PortableDataRecoveryCandidate(
                    target, "wrong-bytes", 3, "a".repeat(64),
                    PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP
                )
            )
        )

        assertEquals(PortableDataRecoveryDecision.NO_VERIFIED_COPY_AVAILABLE, plans.single().decision)
        assertNull(plans.single().selectedSourceId)
    }

    @Test fun missingTrustedMetadataRequiresManualReview() {
        val plans = PortableDataRecoveryPlanner().plan(
            audit,
            emptyMap(),
            listOf(
                PortableDataRecoveryCandidate(
                    target, "backup", bytes.size.toLong(), digest,
                    PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP
                )
            )
        )

        assertEquals(PortableDataRecoveryDecision.MANUAL_REVIEW_REQUIRED, plans.single().decision)
        assertEquals("TRUSTED_EXPECTED_METADATA_MISSING", plans.single().reasonCode)
    }

    @Test fun cleanAuditProducesNoRecoveryActions() {
        val clean = PortableDataIntegrityReport(1, 3, emptyList())
        assertEquals(emptyList(), PortableDataRecoveryPlanner().plan(clean, expected, emptyList()))
    }
}
