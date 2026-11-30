package com.orion.assistant.core

/** Metadata for one immutable snapshot considered by the retention planner. */
data class PortableDataVersionRecord(
    val snapshotId: String,
    val generation: Long,
    val createdAtEpochMillis: Long,
    val totalBytes: Long,
    val pinned: Boolean = false
)

enum class PortableDataRetentionStatus {
    READY,
    INVALID_POLICY,
    INVALID_SNAPSHOT_SET,
    PINNED_LIMIT_EXCEEDED,
    PINNED_BUDGET_EXCEEDED
}

data class PortableDataVersionRetentionPlan(
    val status: PortableDataRetentionStatus,
    val retainedSnapshotIds: List<String>,
    val pruneCandidates: List<String>,
    val retainedBytes: Long,
    val projectedSnapshotCount: Int,
    val explanation: String
) {
    /** Always false: this component only proposes candidates and never deletes files. */
    val performedDeletion: Boolean get() = false
}

/**
 * Pure retention planner. It never reads the filesystem and never deletes data.
 * Pinned snapshots are never proposed for pruning. Actual pruning must be a
 * separately authorized, transactional operation with verified backups.
 */
object PortableDataVersionRetentionPlanner {
    private val idPattern = Regex("[a-f0-9]{32}")

    fun plan(
        snapshots: List<PortableDataVersionRecord>,
        maxSnapshots: Int = 20,
        maxRetainedBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
        keepLatest: Int = 5
    ): PortableDataVersionRetentionPlan {
        val invalid = PortableDataVersionRetentionPlan(
            PortableDataRetentionStatus.INVALID_POLICY, emptyList(), emptyList(),
            0L, 0, "Retention policy is outside supported bounds."
        )
        if (maxSnapshots !in 1..256 || keepLatest !in 0..maxSnapshots ||
            maxRetainedBytes !in 0..PortableDataPathPolicy.MAX_BUNDLE_BYTES) return invalid
        if (snapshots.any {
                !idPattern.matches(it.snapshotId) || it.generation <= 0L ||
                    it.createdAtEpochMillis <= 0L || it.totalBytes < 0L ||
                    it.totalBytes > PortableDataPathPolicy.MAX_BUNDLE_BYTES
            } || snapshots.map { it.snapshotId }.toSet().size != snapshots.size ||
            snapshots.map { it.generation }.toSet().size != snapshots.size) {
            return invalid.copy(
                status = PortableDataRetentionStatus.INVALID_SNAPSHOT_SET,
                explanation = "Snapshot identifiers, generations or sizes are invalid or duplicated."
            )
        }

        val ordered = snapshots.sortedWith(
            compareByDescending<PortableDataVersionRecord> { it.generation }
                .thenByDescending { it.createdAtEpochMillis }
                .thenBy { it.snapshotId }
        )
        val pinned = ordered.filter { it.pinned }
        if (pinned.size > maxSnapshots) {
            return PortableDataVersionRetentionPlan(
                PortableDataRetentionStatus.PINNED_LIMIT_EXCEEDED,
                pinned.map { it.snapshotId }, emptyList(),
                safeSum(pinned.map { it.totalBytes }) ?: Long.MAX_VALUE,
                pinned.size,
                "Pinned snapshots exceed the configured count; no snapshot is proposed for pruning."
            )
        }

        val retained = linkedMapOf<String, PortableDataVersionRecord>()
        pinned.forEach { retained[it.snapshotId] = it }
        ordered.filterNot { it.pinned }.take(keepLatest).forEach {
            if (retained.size < maxSnapshots) retained[it.snapshotId] = it
        }
        // Fill remaining slots with newest unpinned snapshots.
        ordered.filterNot { it.pinned || it.snapshotId in retained }
            .forEach { if (retained.size < maxSnapshots) retained[it.snapshotId] = it }

        // Enforce byte budget by removing oldest unpinned retained entries first.
        var retainedBytes = safeSum(retained.values.map { it.totalBytes }) ?: Long.MAX_VALUE
        val budgetRemovalOrder = retained.values.filterNot { it.pinned }
            .sortedWith(compareBy<PortableDataVersionRecord> { it.generation }
                .thenBy { it.createdAtEpochMillis }
                .thenBy { it.snapshotId })
        for (record in budgetRemovalOrder) {
            if (retainedBytes <= maxRetainedBytes) break
            retained.remove(record.snapshotId)
            retainedBytes -= record.totalBytes
        }

        val pinnedBytes = safeSum(pinned.map { it.totalBytes }) ?: Long.MAX_VALUE
        if (pinnedBytes > maxRetainedBytes) {
            return PortableDataVersionRetentionPlan(
                PortableDataRetentionStatus.PINNED_BUDGET_EXCEEDED,
                pinned.map { it.snapshotId }, emptyList(), pinnedBytes, pinned.size,
                "Pinned snapshots alone exceed the byte budget; no deletion candidates are emitted."
            )
        }

        val retainedIds = retained.keys.toList()
        val prune = ordered.filterNot { it.snapshotId in retained }.map { it.snapshotId }
        return PortableDataVersionRetentionPlan(
            PortableDataRetentionStatus.READY,
            retainedIds,
            prune,
            retainedBytes,
            retained.size,
            "Retention proposal only. Review and authorize any future pruning separately."
        )
    }

    private fun safeSum(values: List<Long>): Long? {
        var total = 0L
        for (value in values) {
            if (value < 0L || total > Long.MAX_VALUE - value) return null
            total += value
        }
        return total
    }
}
