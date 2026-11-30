package com.orion.assistant.core

/** Explicit policy for files already present in the live data/ tree. */
enum class PortableDataSnapshotRestoreConflictPolicy {
    /** Never replace different live bytes. */
    KEEP_EXISTING,
    /** Replace only when the caller explicitly selected this policy. */
    REPLACE_EXISTING
}

enum class PortableDataSnapshotRestoreAction {
    CREATE,
    REPLACE,
    KEEP_IDENTICAL,
    CONFLICT
}

enum class PortableDataSnapshotLiveState {
    ABSENT,
    PRESENT
}

/**
 * A conditional restore instruction. expectedLiveState and expectedLiveFile
 * form a compare-and-swap precondition for the future transactional publisher:
 * ABSENT means the target must still be absent; PRESENT means its exact
 * size/hash must still match before replacement.
 */
data class PortableDataSnapshotRestoreOperation(
    val targetPath: String,
    val action: PortableDataSnapshotRestoreAction,
    val snapshotFile: PortableDataExpectedFile,
    val expectedLiveState: PortableDataSnapshotLiveState,
    val expectedLiveFile: PortableDataExpectedFile?,
    val reasonCode: String
)

enum class PortableDataSnapshotRestoreStatus {
    READY,
    SNAPSHOT_NOT_VERIFIED,
    INVALID_SELECTION,
    INVALID_CURRENT_INDEX,
    CONFLICTS_PRESENT,
    EMPTY_SELECTION
}

data class PortableDataSnapshotRestorePlan(
    val status: PortableDataSnapshotRestoreStatus,
    val snapshotId: String,
    val generation: Long,
    val operations: List<PortableDataSnapshotRestoreOperation>,
    val bytesToWrite: Long,
    val bytesAlreadyPresent: Long,
    val conflictPaths: List<String>,
    val reasonCode: String
) {
    val canExecute: Boolean get() = status == PortableDataSnapshotRestoreStatus.READY
}

/**
 * Pure planner for full or selective restoration from an already verified
 * immutable snapshot. It never reads disk, opens snapshot objects, or mutates
 * data/. The caller MUST call verifySnapshot immediately before planning and
 * the eventual publisher MUST enforce each live-state precondition under the
 * shared root lock and durable transaction journal.
 */
object PortableDataSnapshotRestorePlanner {
    private val hashPattern = Regex("[a-f0-9]{64}")

    fun plan(
        snapshot: PortableDataVersionManifest,
        snapshotVerified: Boolean,
        currentFiles: Map<String, PortableDataExpectedFile>,
        selectedPaths: Set<String>? = null,
        conflictPolicy: PortableDataSnapshotRestoreConflictPolicy =
            PortableDataSnapshotRestoreConflictPolicy.KEEP_EXISTING
    ): PortableDataSnapshotRestorePlan {
        fun result(
            status: PortableDataSnapshotRestoreStatus,
            operations: List<PortableDataSnapshotRestoreOperation> = emptyList(),
            bytesToWrite: Long = 0L,
            bytesAlreadyPresent: Long = 0L,
            conflicts: List<String> = emptyList(),
            reason: String
        ) = PortableDataSnapshotRestorePlan(
            status, snapshot.snapshotId, snapshot.generation, operations,
            bytesToWrite, bytesAlreadyPresent, conflicts, reason
        )

        if (!snapshotVerified) return result(
            PortableDataSnapshotRestoreStatus.SNAPSHOT_NOT_VERIFIED,
            reason = "SNAPSHOT_VERIFICATION_REQUIRED"
        )
        // Reuse the canonical codecs as complete structural/quota validators;
        // this also protects callers that construct manifests/indexes in memory.
        if (PortableDataVersionManifestCodec.encode(snapshot) == null) {
            return result(PortableDataSnapshotRestoreStatus.INVALID_SELECTION,
                reason = "SNAPSHOT_METADATA_INVALID")
        }
        if (PortableDataTrustedIndexCodec.encode(currentFiles) == null ||
            currentFiles.any { (path, file) -> !isCanonical(path) || !isValidFile(file) }) {
            return result(PortableDataSnapshotRestoreStatus.INVALID_CURRENT_INDEX,
                reason = "CURRENT_INDEX_CONTAINS_INVALID_ENTRY")
        }
        val requested = selectedPaths ?: snapshot.files.keys
        if (requested.isEmpty()) return result(
            PortableDataSnapshotRestoreStatus.EMPTY_SELECTION,
            reason = "NO_FILES_SELECTED"
        )
        if (requested.any { !isCanonical(it) || it !in snapshot.files }) {
            return result(PortableDataSnapshotRestoreStatus.INVALID_SELECTION,
                reason = "SELECTION_CONTAINS_UNKNOWN_OR_NON_CANONICAL_PATH")
        }

        val operations = requested.sorted().map { path ->
            val source = snapshot.files.getValue(path)
            if (!isValidFile(source)) return result(
                PortableDataSnapshotRestoreStatus.INVALID_SELECTION,
                reason = "SNAPSHOT_ENTRY_INVALID"
            )
            val live = currentFiles[path]
            when {
                live == null -> PortableDataSnapshotRestoreOperation(
                    path, PortableDataSnapshotRestoreAction.CREATE, source,
                    PortableDataSnapshotLiveState.ABSENT, null, "TARGET_EXPECTED_ABSENT"
                )
                live == source -> PortableDataSnapshotRestoreOperation(
                    path, PortableDataSnapshotRestoreAction.KEEP_IDENTICAL, source,
                    PortableDataSnapshotLiveState.PRESENT, live, "LIVE_CONTENT_ALREADY_MATCHES"
                )
                conflictPolicy == PortableDataSnapshotRestoreConflictPolicy.REPLACE_EXISTING ->
                    PortableDataSnapshotRestoreOperation(
                        path, PortableDataSnapshotRestoreAction.REPLACE, source,
                        PortableDataSnapshotLiveState.PRESENT, live, "EXPLICIT_REPLACE_WITH_LIVE_COMPARE_AND_SWAP"
                    )
                else -> PortableDataSnapshotRestoreOperation(
                    path, PortableDataSnapshotRestoreAction.CONFLICT, source,
                    PortableDataSnapshotLiveState.PRESENT, live, "LIVE_CONTENT_DIFFERS_AND_REPLACE_NOT_AUTHORIZED"
                )
            }
        }
        val conflicts = operations.filter { it.action == PortableDataSnapshotRestoreAction.CONFLICT }
            .map { it.targetPath }
        var bytesToWrite = 0L
        var bytesAlreadyPresent = 0L
        for (operation in operations) {
            val amount = if (operation.action == PortableDataSnapshotRestoreAction.CREATE ||
                operation.action == PortableDataSnapshotRestoreAction.REPLACE) operation.snapshotFile.sizeBytes
                else if (operation.action == PortableDataSnapshotRestoreAction.KEEP_IDENTICAL)
                    operation.snapshotFile.sizeBytes else 0L
            try {
                if (operation.action == PortableDataSnapshotRestoreAction.CREATE ||
                    operation.action == PortableDataSnapshotRestoreAction.REPLACE) {
                    bytesToWrite = Math.addExact(bytesToWrite, amount)
                } else if (operation.action == PortableDataSnapshotRestoreAction.KEEP_IDENTICAL) {
                    bytesAlreadyPresent = Math.addExact(bytesAlreadyPresent, amount)
                }
            } catch (_: ArithmeticException) {
                return result(PortableDataSnapshotRestoreStatus.INVALID_SELECTION,
                    reason = "RESTORE_BYTE_COUNT_OVERFLOW")
            }
        }
        if (conflicts.isNotEmpty()) return result(
            PortableDataSnapshotRestoreStatus.CONFLICTS_PRESENT, operations,
            bytesToWrite, bytesAlreadyPresent, conflicts, "RESTORE_HAS_UNAUTHORIZED_CONFLICTS"
        )
        return result(
            PortableDataSnapshotRestoreStatus.READY, operations,
            bytesToWrite, bytesAlreadyPresent, reason = "RESTORE_PLAN_READY"
        )
    }

    private fun isCanonical(path: String): Boolean {
        if (!path.startsWith("data/")) return false
        val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return false
        return parsed.normalizedPath == path.removePrefix("data/")
    }

    private fun isValidFile(file: PortableDataExpectedFile): Boolean =
        file.sizeBytes >= 0L && hashPattern.matches(file.sha256)
}
