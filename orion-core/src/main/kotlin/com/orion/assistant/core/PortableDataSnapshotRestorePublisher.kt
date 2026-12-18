package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

enum class PortableDataSnapshotRestorePublishStatus {
    PUBLISHED,
    REJECTED_PLAN,
    STALE_LIVE_STATE,
    STAGED_CONTENT_INVALID,
    PUBLICATION_FAILED
}

data class PortableDataSnapshotRestorePublishResult(
    val status: PortableDataSnapshotRestorePublishStatus,
    val filesPublished: Int = 0,
    val reasonCode: String
) {
    val succeeded: Boolean get() = status == PortableDataSnapshotRestorePublishStatus.PUBLISHED
}

/**
 * Transactional publisher for a verified snapshot restore batch.
 *
 * The filesystem store acquires the shared root lease in begin() and keeps it
 * until commit/rollback. All live compare-and-swap checks therefore happen
 * while cooperating ORION writers are excluded. The store then publishes the
 * complete staged set through its PREPARED/COMMITTED journal and rollback path.
 *
 * The caller retains ownership of [batch] and must close it after this call.
 * This JVM NIO publisher is not an Android SAF implementation.
 */
class PortableDataSnapshotRestorePublisher(
    private val rootDirectory: Path,
    private val store: PortableDataStagingStore = PortableDataFileSystemStore(rootDirectory)
) {
    fun publish(
        plan: PortableDataSnapshotRestorePlan,
        batch: PortableDataSnapshotRestoreBatch
    ): PortableDataSnapshotRestorePublishResult {
        // Freeze caller-provided collections before validation/publication so a
        // mutable list cannot change the transaction after its CAS checks begin.
        val operations = plan.operations.toList()
        if (!plan.canExecute || plan.snapshotId != batch.snapshotId ||
            plan.generation != batch.generation ||
            !batch.verifiedTrustDomainId.matches(Regex("[a-f0-9]{64}")) || operations.isEmpty() ||
            operations.any { it.action == PortableDataSnapshotRestoreAction.CONFLICT } ||
            operations.map { it.targetPath }.distinct().size != operations.size
        ) return rejected("PLAN_OR_BATCH_IDENTITY_INVALID")

        val hashPattern = Regex("[a-f0-9]{64}")
        for (operation in operations) {
            val path = operation.targetPath
            val parsed = if (path.startsWith("data/"))
                PortableDataPathPolicy.parse(path.removePrefix("data/")) else null
            if (parsed == null || parsed.normalizedPath != path ||
                operation.snapshotFile.sizeBytes < 0L ||
                !hashPattern.matches(operation.snapshotFile.sha256)
            ) return rejected("PLAN_CONTAINS_INVALID_TARGET_OR_SNAPSHOT_FINGERPRINT")
            when (operation.action) {
                PortableDataSnapshotRestoreAction.CREATE -> {
                    if (operation.expectedLiveState != PortableDataSnapshotLiveState.ABSENT ||
                        operation.expectedLiveFile != null
                    ) return rejected("CREATE_PRECONDITION_INVALID")
                }
                PortableDataSnapshotRestoreAction.REPLACE -> {
                    val live = operation.expectedLiveFile
                    if (operation.expectedLiveState != PortableDataSnapshotLiveState.PRESENT ||
                        live == null || live.sizeBytes < 0L || !hashPattern.matches(live.sha256)
                    ) return rejected("REPLACE_PRECONDITION_INVALID")
                }
                PortableDataSnapshotRestoreAction.KEEP_IDENTICAL -> {
                    if (operation.expectedLiveState != PortableDataSnapshotLiveState.PRESENT ||
                        operation.expectedLiveFile != operation.snapshotFile
                    ) return rejected("KEEP_IDENTICAL_PRECONDITION_INVALID")
                }
                PortableDataSnapshotRestoreAction.CONFLICT ->
                    return rejected("UNRESOLVED_CONFLICT")
            }
        }

        val expectedPayloads = operations.filter {
            it.action == PortableDataSnapshotRestoreAction.CREATE ||
                it.action == PortableDataSnapshotRestoreAction.REPLACE
        }.associateBy { it.targetPath }
        val stagedByPath = batch.stagedFiles.associateBy { it.targetPath }
        if (stagedByPath.size != batch.stagedFiles.size ||
            stagedByPath.keys != expectedPayloads.keys
        ) return rejected("STAGED_SET_DOES_NOT_MATCH_PLAN")

        val root = try { rootDirectory.toRealPath() } catch (_: Exception) {
            return rejected("DATA_ROOT_UNAVAILABLE")
        }
        val dataRoot = root.resolve("data")
        if (!Files.isDirectory(dataRoot, LinkOption.NOFOLLOW_LINKS) ||
            Files.isSymbolicLink(dataRoot)
        ) return rejected("DATA_ROOT_UNSAFE")

        val session = try {
            store.begin(bundleId(plan.snapshotId, plan.generation))
        } catch (_: Exception) {
            return PortableDataSnapshotRestorePublishResult(
                PortableDataSnapshotRestorePublishStatus.PUBLICATION_FAILED,
                reasonCode = "ROOT_LOCK_OR_SESSION_FAILED"
            )
        }

        var committed = false
        try {
            // The store session holds the root-wide lock from begin() through
            // commit()/rollback(). Recheck every live precondition under it.
            for (operation in operations.sortedBy { it.targetPath }) {
                val relative = operation.targetPath.removePrefix("data/")
                val target = dataRoot.resolve(relative).normalize()
                if (!target.startsWith(dataRoot.normalize()) || hasSymlinkComponent(dataRoot, target)) {
                    session.rollback()
                    return rejected("LIVE_TARGET_PATH_UNSAFE")
                }
                val exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                when (operation.expectedLiveState) {
                    PortableDataSnapshotLiveState.ABSENT -> {
                        if (exists || operation.expectedLiveFile != null ||
                            operation.action != PortableDataSnapshotRestoreAction.CREATE
                        ) {
                            session.rollback()
                            return stale("EXPECTED_ABSENT_BUT_TARGET_EXISTS")
                        }
                    }
                    PortableDataSnapshotLiveState.PRESENT -> {
                        val expected = operation.expectedLiveFile
                        if (!exists || expected == null ||
                            !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) ||
                            Files.isSymbolicLink(target) ||
                            !matches(target, expected.sizeBytes, expected.sha256)
                        ) {
                            session.rollback()
                            return stale("LIVE_COMPARE_AND_SWAP_MISMATCH")
                        }
                    }
                }
                if (operation.action == PortableDataSnapshotRestoreAction.KEEP_IDENTICAL) {
                    if (!exists || !matches(
                            target, operation.snapshotFile.sizeBytes, operation.snapshotFile.sha256
                        )
                    ) {
                        session.rollback()
                        return stale("KEEP_IDENTICAL_TARGET_CHANGED")
                    }
                }
            }

            for ((path, operation) in expectedPayloads.toSortedMap()) {
                val staged = stagedByPath.getValue(path)
                if (!batch.ownsStagedFile(staged) ||
                    staged.sizeBytes != operation.snapshotFile.sizeBytes ||
                    staged.sha256 != operation.snapshotFile.sha256 ||
                    !Files.isRegularFile(staged.stagedPath, LinkOption.NOFOLLOW_LINKS) ||
                    Files.isSymbolicLink(staged.stagedPath) ||
                    !matches(staged.stagedPath, staged.sizeBytes, staged.sha256)
                ) {
                    session.rollback()
                    return PortableDataSnapshotRestorePublishResult(
                        PortableDataSnapshotRestorePublishStatus.STAGED_CONTENT_INVALID,
                        reasonCode = "STAGED_PAYLOAD_FINGERPRINT_MISMATCH"
                    )
                }
                val parsed = PortableDataPathPolicy.parse(path.removePrefix("data/"))
                    ?: run {
                        session.rollback()
                        return rejected("NON_CANONICAL_TARGET")
                    }
                session.stage(
                    path,
                    Files.newInputStream(staged.stagedPath),
                    parsed.area.maxEntryBytes
                )
            }

            // The explicit restore plan authorizes REPLACE only for targets whose
            // exact previous fingerprint was just checked under the root lease.
            val published = session.commit(PortableDataConflictPolicy.REPLACE_EXISTING)
            committed = true
            return PortableDataSnapshotRestorePublishResult(
                PortableDataSnapshotRestorePublishStatus.PUBLISHED,
                filesPublished = published,
                reasonCode = "SNAPSHOT_RESTORE_COMMITTED"
            )
        } catch (failure: Exception) {
            // Preserve cooperative cancellation. Swallowing InterruptedException
            // here would make a cancelled restore look like an ordinary I/O error
            // and could keep a worker alive beyond its cancellation request.
            if (failure is InterruptedException) Thread.currentThread().interrupt()
            return PortableDataSnapshotRestorePublishResult(
                PortableDataSnapshotRestorePublishStatus.PUBLICATION_FAILED,
                reasonCode = if (failure is InterruptedException) {
                    "TRANSACTION_INTERRUPTED_ROLLBACK_REQUESTED"
                } else {
                    "TRANSACTION_FAILED_ROLLBACK_REQUESTED"
                }
            )
        } finally {
            if (!committed) runCatching { session.rollback() }
        }
    }

    private fun hasSymlinkComponent(base: Path, target: Path): Boolean {
        var current = base
        for (part in base.relativize(target)) {
            current = current.resolve(part)
            if (Files.isSymbolicLink(current)) return true
        }
        return false
    }

    private fun matches(path: Path, expectedSize: Long, expectedHash: String): Boolean {
        if (expectedSize < 0L || !expectedHash.matches(Regex("[a-f0-9]{64}"))) return false
        return try {
            if (Files.size(path) != expectedSize) return false
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    if (total > expectedSize - read.toLong()) return false
                    total += read.toLong()
                    digest.update(buffer, 0, read)
                }
                if (total != expectedSize) return false
            }
            digest.digest().joinToString("") { "%02x".format(it) } == expectedHash
        } catch (_: Exception) { false }
    }

    private fun bundleId(snapshotId: String, generation: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$snapshotId:$generation".toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun rejected(reason: String) = PortableDataSnapshotRestorePublishResult(
        PortableDataSnapshotRestorePublishStatus.REJECTED_PLAN, reasonCode = reason
    )

    private fun stale(reason: String) = PortableDataSnapshotRestorePublishResult(
        PortableDataSnapshotRestorePublishStatus.STALE_LIVE_STATE, reasonCode = reason
    )
}