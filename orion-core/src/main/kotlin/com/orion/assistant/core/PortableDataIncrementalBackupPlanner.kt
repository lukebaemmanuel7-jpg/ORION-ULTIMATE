package com.orion.assistant.core

/** Action required for one path when producing a new immutable data snapshot. */
enum class PortableDataBackupAction {
    COPY_NEW,
    COPY_CHANGED,
    REUSE_PREVIOUS_VERSION,
    RECORD_REMOVAL
}

enum class PortableDataIncrementalBackupStatus {
    READY,
    INVALID_CURRENT_INDEX,
    INVALID_BASELINE,
    TOO_MANY_ENTRIES,
    DATA_BUDGET_EXCEEDED
}

data class PortableDataBackupItem(
    val path: String,
    val action: PortableDataBackupAction,
    val sizeBytes: Long,
    val sha256: String,
    /** Set only when bytes can be reused from a verified prior snapshot. */
    val sourceSnapshotId: String? = null
)

data class PortableDataIncrementalBackupPlan(
    val status: PortableDataIncrementalBackupStatus,
    val baseSnapshotId: String?,
    val items: List<PortableDataBackupItem>,
    val bytesToCopy: Long,
    val bytesReusable: Long,
    val removedFileCount: Int,
    val reasons: List<String>
) {
    val canCreateSnapshot: Boolean get() = status == PortableDataIncrementalBackupStatus.READY
}

/**
 * Pure incremental-backup planner.
 *
 * It compares a freshly audited expected-file index with one previously
 * validated snapshot manifest. It never reads files, copies bytes, deletes
 * content, or creates a manifest. The caller must re-read and hash each COPY
 * source while building a new immutable snapshot, and must authenticate the
 * prior manifest before passing it here.
 */
object PortableDataIncrementalBackupPlanner {
    private const val MAX_ENTRIES = 4096
    private val hashPattern = Regex("[a-f0-9]{64}")

    fun plan(
        currentExpected: Map<String, PortableDataExpectedFile>,
        previous: PortableDataVersionManifest? = null,
        maxSnapshotBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
    ): PortableDataIncrementalBackupPlan {
        fun failed(status: PortableDataIncrementalBackupStatus, reason: String) =
            PortableDataIncrementalBackupPlan(
                status, previous?.snapshotId, emptyList(), 0L, 0L, 0,
                listOf(reason)
            )

        if (maxSnapshotBytes !in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES) {
            return failed(PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED,
                "Snapshot byte budget is outside supported bounds.")
        }
        if (previous != null && PortableDataVersionManifestCodec.encode(previous) == null) {
            return failed(PortableDataIncrementalBackupStatus.INVALID_BASELINE,
                "Previous snapshot manifest is invalid or non-canonical.")
        }
        if (currentExpected.size > MAX_ENTRIES) {
            return failed(PortableDataIncrementalBackupStatus.TOO_MANY_ENTRIES,
                "Current index exceeds the maximum snapshot entry count.")
        }

        var currentBytes = 0L
        for ((path, expected) in currentExpected) {
            if (!isCanonicalDataPath(path) || expected.sizeBytes < 0L ||
                !hashPattern.matches(expected.sha256)) {
                return failed(PortableDataIncrementalBackupStatus.INVALID_CURRENT_INDEX,
                    "Current expected-file index contains an invalid path, size or SHA-256.")
            }
            val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return failed(
                PortableDataIncrementalBackupStatus.INVALID_CURRENT_INDEX,
                "Current expected-file path is outside the portable data policy."
            )
            if (expected.sizeBytes > parsed.area.maxEntryBytes ||
                currentBytes > PortableDataPathPolicy.MAX_BUNDLE_BYTES - expected.sizeBytes) {
                return failed(PortableDataIncrementalBackupStatus.INVALID_CURRENT_INDEX,
                    "Current expected-file index exceeds a per-file or aggregate quota.")
            }
            currentBytes += expected.sizeBytes
        }
        if (currentBytes > maxSnapshotBytes) {
            return failed(PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED,
                "Current snapshot exceeds the configured byte budget.")
        }

        val priorFiles = previous?.files.orEmpty()
        val paths = (currentExpected.keys + priorFiles.keys).toSortedSet()
        val items = ArrayList<PortableDataBackupItem>(paths.size)
        var copyBytes = 0L
        var reusableBytes = 0L
        var removed = 0

        for (path in paths) {
            val current = currentExpected[path]
            val prior = priorFiles[path]
            when {
                current == null && prior != null -> {
                    items += PortableDataBackupItem(
                        path, PortableDataBackupAction.RECORD_REMOVAL,
                        0L, prior.sha256, previous!!.snapshotId
                    )
                    removed++
                }
                current != null && prior == null -> {
                    items += PortableDataBackupItem(
                        path, PortableDataBackupAction.COPY_NEW,
                        current.sizeBytes, current.sha256
                    )
                    copyBytes = safeAdd(copyBytes, current.sizeBytes) ?: return failed(
                        PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED,
                        "Incremental copy byte count overflowed."
                    )
                }
                current != null && prior != null && current == prior -> {
                    items += PortableDataBackupItem(
                        path, PortableDataBackupAction.REUSE_PREVIOUS_VERSION,
                        current.sizeBytes, current.sha256, previous!!.snapshotId
                    )
                    reusableBytes = safeAdd(reusableBytes, current.sizeBytes) ?: return failed(
                        PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED,
                        "Reusable byte count overflowed."
                    )
                }
                current != null && prior != null -> {
                    items += PortableDataBackupItem(
                        path, PortableDataBackupAction.COPY_CHANGED,
                        current.sizeBytes, current.sha256
                    )
                    copyBytes = safeAdd(copyBytes, current.sizeBytes) ?: return failed(
                        PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED,
                        "Incremental copy byte count overflowed."
                    )
                }
            }
        }
        if (copyBytes > maxSnapshotBytes) return failed(
            PortableDataIncrementalBackupStatus.DATA_BUDGET_EXCEEDED,
            "Bytes requiring a new immutable object exceed the configured budget."
        )
        return PortableDataIncrementalBackupPlan(
            PortableDataIncrementalBackupStatus.READY,
            previous?.snapshotId,
            items,
            copyBytes,
            reusableBytes,
            removed,
            listOf(
                if (previous == null) "Full snapshot plan: every current file must be copied."
                else "Incremental plan: unchanged files may reference the authenticated prior snapshot.",
                "No bytes were copied and no prior snapshot was modified."
            )
        )
    }

    private fun isCanonicalDataPath(path: String): Boolean {
        if (!path.startsWith("data/")) return false
        val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/")) ?: return false
        return parsed.normalizedPath == path.removePrefix("data/")
    }

    private fun safeAdd(left: Long, right: Long): Long? =
        if (left < 0L || right < 0L || left > Long.MAX_VALUE - right) null else left + right
}
