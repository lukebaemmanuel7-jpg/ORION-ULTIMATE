package com.orion.assistant.core

/**
 * Provenance class for a candidate copy. UNVERIFIED copies are never eligible
 * for automatic restoration, even when their bytes happen to hash correctly.
 */
enum class PortableDataRecoveryTrust {
    TRUSTED_LOCAL_BACKUP,
    SIGNATURE_VERIFIED_ARCHIVE,
    UNVERIFIED
}

data class PortableDataRecoveryCandidate(
    val targetPath: String,
    val sourceId: String,
    val sizeBytes: Long,
    val sha256: String,
    val trust: PortableDataRecoveryTrust
)

enum class PortableDataRecoveryDecision {
    RESTORE_FROM_VERIFIED_COPY,
    MANUAL_REVIEW_REQUIRED,
    NO_VERIFIED_COPY_AVAILABLE,
    NO_REPAIR_REQUIRED
}

data class PortableDataRecoveryPlan(
    val targetPath: String,
    val decision: PortableDataRecoveryDecision,
    val selectedSourceId: String? = null,
    val expectedSizeBytes: Long? = null,
    val expectedSha256: String? = null,
    val reasonCode: String
)

/**
 * Pure planner: it does not open, copy, delete, rename, or modify any file.
 *
 * A candidate is eligible only if its provenance is trusted AND its declared
 * size and digest exactly match independently trusted expected metadata for
 * the damaged target. The caller remains responsible for re-reading and
 * hashing candidate bytes immediately before any later restoration transaction.
 */
class PortableDataRecoveryPlanner {
    fun plan(
        audit: PortableDataIntegrityReport,
        trustedExpected: Map<String, PortableDataExpectedFile>,
        candidates: List<PortableDataRecoveryCandidate>
    ): List<PortableDataRecoveryPlan> {
        val findingsByPath = audit.findings.groupBy { it.path }
        val affectedPaths = findingsByPath.keys.sorted()
        return affectedPaths.map { target ->
            val expected = trustedExpected[target]
            val pathIsCanonical = target.startsWith("data/") &&
                PortableDataPathPolicy.parse(target.removePrefix("data/")) != null
            if (!pathIsCanonical) {
                return@map PortableDataRecoveryPlan(
                    target, PortableDataRecoveryDecision.MANUAL_REVIEW_REQUIRED,
                    reasonCode = "TARGET_PATH_NOT_CANONICAL"
                )
            }
            if (expected == null || expected.sizeBytes < 0L ||
                !expected.sha256.matches(Regex("[a-f0-9]{64}"))) {
                return@map PortableDataRecoveryPlan(
                    target, PortableDataRecoveryDecision.MANUAL_REVIEW_REQUIRED,
                    reasonCode = "TRUSTED_EXPECTED_METADATA_MISSING"
                )
            }

            val matching = candidates.asSequence()
                .filter { it.targetPath == target }
                .filter { it.trust != PortableDataRecoveryTrust.UNVERIFIED }
                .filter { it.sizeBytes == expected.sizeBytes }
                .filter { it.sha256.matches(Regex("[a-f0-9]{64}")) }
                .filter { it.sha256 == expected.sha256 }
                .sortedWith(
                    compareBy<PortableDataRecoveryCandidate> {
                        when (it.trust) {
                            PortableDataRecoveryTrust.TRUSTED_LOCAL_BACKUP -> 0
                            PortableDataRecoveryTrust.SIGNATURE_VERIFIED_ARCHIVE -> 1
                            PortableDataRecoveryTrust.UNVERIFIED -> 2
                        }
                    }.thenBy { it.sourceId }
                )
                .firstOrNull()

            if (matching == null) {
                PortableDataRecoveryPlan(
                    target, PortableDataRecoveryDecision.NO_VERIFIED_COPY_AVAILABLE,
                    expectedSizeBytes = expected.sizeBytes,
                    expectedSha256 = expected.sha256,
                    reasonCode = "NO_CANDIDATE_MATCHES_TRUSTED_FINGERPRINT"
                )
            } else {
                PortableDataRecoveryPlan(
                    target, PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY,
                    selectedSourceId = matching.sourceId,
                    expectedSizeBytes = expected.sizeBytes,
                    expectedSha256 = expected.sha256,
                    reasonCode = "TRUSTED_COPY_MATCHES_EXPECTED_FINGERPRINT"
                )
            }
        }
    }
}
