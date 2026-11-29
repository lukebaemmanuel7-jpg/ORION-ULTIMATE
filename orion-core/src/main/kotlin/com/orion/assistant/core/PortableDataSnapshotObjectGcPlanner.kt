package com.orion.assistant.core

/** Why an unreferenced immutable object is not yet eligible for cleanup. */
enum class PortableDataSnapshotObjectRetentionReason {
    REFERENCED_BY_SNAPSHOT,
    EXPLICITLY_PINNED,
    TOO_RECENT,
    UNKNOWN_TIMESTAMP,
    NOT_CONFIRMED_ORPHAN
}

data class PortableDataSnapshotObjectCandidate(
    val sha256: String,
    val sizeBytes: Long,
    val lastModifiedEpochMillis: Long?,
    val referenced: Boolean,
    val pinned: Boolean = false
)

data class PortableDataSnapshotObjectGcDecision(
    val sha256: String,
    val sizeBytes: Long,
    val eligible: Boolean,
    val reason: PortableDataSnapshotObjectRetentionReason
)

data class PortableDataSnapshotObjectGcPlan(
    val decisions: List<PortableDataSnapshotObjectGcDecision>,
    val eligibleObjectIds: List<String>,
    val eligibleBytes: Long,
    val performedDeletion: Boolean = false
)

/**
 * Pure, non-destructive object-GC planner. It consumes inspector output only
 * after a complete scan. A grace period protects objects left by interrupted
 * snapshot creation; callers must still re-inspect under the root lock before
 * any separately authorized deletion workflow.
 */
object PortableDataSnapshotObjectGcPlanner {
    private val hashPattern = Regex("[a-f0-9]{64}")

    fun plan(
        candidates: List<PortableDataSnapshotObjectCandidate>,
        nowEpochMillis: Long,
        minimumAgeMillis: Long = 7L * 24 * 60 * 60 * 1000,
        maxEligibleBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
    ): PortableDataSnapshotObjectGcPlan? {
        if (nowEpochMillis <= 0L || minimumAgeMillis < 0L ||
            maxEligibleBytes < 0L || maxEligibleBytes > PortableDataPathPolicy.MAX_BUNDLE_BYTES ||
            candidates.size > 100_000 || candidates.any {
                !hashPattern.matches(it.sha256) || it.sizeBytes < 0L ||
                    (it.lastModifiedEpochMillis != null && it.lastModifiedEpochMillis <= 0L)
            } || candidates.map { it.sha256 }.toSet().size != candidates.size) return null

        var budget = 0L
        val decisions = candidates.sortedBy { it.sha256 }.map { item ->
            val age = item.lastModifiedEpochMillis?.let { nowEpochMillis - it }
            val reason = when {
                item.referenced -> PortableDataSnapshotObjectRetentionReason.REFERENCED_BY_SNAPSHOT
                item.pinned -> PortableDataSnapshotObjectRetentionReason.EXPLICITLY_PINNED
                age == null || age < 0L -> PortableDataSnapshotObjectRetentionReason.UNKNOWN_TIMESTAMP
                age < minimumAgeMillis -> PortableDataSnapshotObjectRetentionReason.TOO_RECENT
                else -> PortableDataSnapshotObjectRetentionReason.NOT_CONFIRMED_ORPHAN
            }
            val eligible = reason == PortableDataSnapshotObjectRetentionReason.NOT_CONFIRMED_ORPHAN &&
                item.sizeBytes <= maxEligibleBytes - budget
            if (eligible) budget += item.sizeBytes
            PortableDataSnapshotObjectGcDecision(
                item.sha256, item.sizeBytes, eligible,
                if (eligible) PortableDataSnapshotObjectRetentionReason.NOT_CONFIRMED_ORPHAN
                else if (reason == PortableDataSnapshotObjectRetentionReason.NOT_CONFIRMED_ORPHAN)
                    PortableDataSnapshotObjectRetentionReason.TOO_RECENT
                else reason
            )
        }
        return PortableDataSnapshotObjectGcPlan(
            decisions, decisions.filter { it.eligible }.map { it.sha256 }, budget, false
        )
    }
}
