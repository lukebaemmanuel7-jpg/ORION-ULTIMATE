package com.orion.assistant.core

/**
 * A prepared, all-or-none set of recovery payloads. Closing it removes every
 * isolated staging session. It does not publish any file into live data/.
 */
class PortableDataRecoveryPreparedBatch internal constructor(
    val stagedFiles: List<PortableDataRecoveryStagedFile>,
    val totalBytes: Long
) : AutoCloseable {
    private var closed = false

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        stagedFiles.asReversed().forEach { runCatching { it.close() } }
    }
}

/**
 * Stages a complete planner result deterministically. If one source fails,
 * every earlier staged payload is discarded; no partial batch is returned.
 */
class PortableDataRecoveryBatchStaging(
    private val stagingRoot: java.nio.file.Path,
    private val maxBatchBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
) {
    init { require(maxBatchBytes in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES) }

    fun prepare(
        plans: List<PortableDataRecoveryPlan>,
        candidates: List<PortableDataRecoveryCandidate>,
        trustedExpected: Map<String, PortableDataExpectedFile>,
        sourceReader: PortableDataRecoverySourceReader
    ): PortableDataRecoveryPreparedBatch {
        require(plans.map { it.targetPath }.distinct().size == plans.size) {
            "Recovery plan contains duplicate targets."
        }
        require(plans.all {
            it.decision == PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY ||
                it.decision == PortableDataRecoveryDecision.NO_REPAIR_REQUIRED
        }) { "Recovery plan contains an unresolved or unavailable target." }

        val candidateKeys = candidates.map { "${it.targetPath}\u0000${it.sourceId}" }
        require(candidateKeys.distinct().size == candidateKeys.size) {
            "Recovery candidates contain duplicate source identities."
        }
        val candidateIndex = candidates.associateBy { "${it.targetPath}\u0000${it.sourceId}" }
        val work = plans
            .filter { it.decision == PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY }
            .sortedBy { it.targetPath }

        val staged = mutableListOf<PortableDataRecoveryStagedFile>()
        var total = 0L
        try {
            for (plan in work) {
                val sourceId = requireNotNull(plan.selectedSourceId) {
                    "Restore plan has no selected source."
                }
                val candidate = candidateIndex["${plan.targetPath}\u0000$sourceId"]
                    ?: throw IllegalArgumentException("Selected recovery source is unavailable.")
                val expected = trustedExpected[plan.targetPath]
                    ?: throw IllegalArgumentException("Trusted expected metadata is unavailable.")
                require(plan.expectedSizeBytes == expected.sizeBytes &&
                    plan.expectedSha256 == expected.sha256) {
                    "Recovery plan no longer matches trusted expected metadata."
                }
                require(total <= maxBatchBytes - expected.sizeBytes) {
                    "Recovery batch exceeds aggregate staging quota."
                }
                val file = PortableDataRecoveryStaging(stagingRoot, maxBatchBytes - total)
                    .stage(candidate, expected, sourceReader)
                staged += file
                total += file.sizeBytes
            }
            return PortableDataRecoveryPreparedBatch(staged.toList(), total)
        } catch (failure: Throwable) {
            staged.asReversed().forEach { runCatching { it.close() } }
            throw failure
        }
    }
}
