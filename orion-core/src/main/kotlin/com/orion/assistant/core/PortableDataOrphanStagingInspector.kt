package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Read-only classification of one entry under .orion-staging. */
enum class PortableDataOrphanState {
    COMMITTED_PENDING_CLEANUP,
    PREPARED_RECOVERY_REQUIRED,
    ROLLBACK_FAILED,
    INCOMPLETE_UNJOURNALED,
    EMPTY_OR_UNKNOWN,
    UNSAFE_ENTRY
}

data class PortableDataOrphanFinding(
    val sessionName: String,
    val state: PortableDataOrphanState,
    val detailCode: String,
    val journalEntryCount: Int? = null,
    val stagedPayloadCount: Int? = null,
    val backupCount: Int? = null
)

data class PortableDataOrphanInspection(
    val inspectedSessions: Int,
    val truncated: Boolean,
    val findings: List<PortableDataOrphanFinding>
)

/**
 * Bounded, read-only inspection of .orion-staging.
 *
 * It never acquires ownership of a session, repairs a journal, deletes files,
 * or changes data/. Results are observations, not a recovery authorization.
 * Run while imports are quiescent when a stable snapshot is required: this
 * inspector deliberately does not compete for the store's root transaction lock.
 */
class PortableDataOrphanStagingInspector(
    private val maxSessions: Int = 256,
    private val maxEntriesPerSession: Int = 8192
) {
    init {
        require(maxSessions in 1..4096)
        require(maxEntriesPerSession in 1..65536)
    }

    fun inspect(rootDirectory: Path): PortableDataOrphanInspection {
        val root = try { rootDirectory.toRealPath() } catch (_: Exception) {
            return PortableDataOrphanInspection(0, false, emptyList())
        }
        val staging = root.resolve(".orion-staging")
        if (!Files.exists(staging, LinkOption.NOFOLLOW_LINKS)) {
            return PortableDataOrphanInspection(0, false, emptyList())
        }
        if (Files.isSymbolicLink(staging) || !Files.isDirectory(staging, LinkOption.NOFOLLOW_LINKS)) {
            return PortableDataOrphanInspection(0, false, listOf(
                PortableDataOrphanFinding(".orion-staging", PortableDataOrphanState.UNSAFE_ENTRY, "STAGING_ROOT_UNSAFE")
            ))
        }

        val findings = mutableListOf<PortableDataOrphanFinding>()
        var inspected = 0
        var truncated = false
        Files.newDirectoryStream(staging).use { children ->
            for (session in children) {
                if (inspected >= maxSessions) { truncated = true; break }
                val name = session.fileName?.toString() ?: "<unknown>"
                // PortableDataRootLock owns this reserved root-level file; it is not a session.
                // Ignore only the expected empty regular file. Any other form is suspicious.
                if (name == ".root.lock") {
                    if (Files.isRegularFile(session, LinkOption.NOFOLLOW_LINKS) &&
                        !Files.isSymbolicLink(session) &&
                        runCatching { Files.size(session) == 0L }.getOrDefault(false)) {
                        continue
                    }
                    inspected++
                    findings += finding(name, PortableDataOrphanState.UNSAFE_ENTRY, "ROOT_LOCK_FILE_UNSAFE")
                    continue
                }
                if (inspected >= maxSessions) { truncated = true; break }
                inspected++
                if (Files.isSymbolicLink(session) || !Files.isDirectory(session, LinkOption.NOFOLLOW_LINKS)) {
                    findings += finding(name, PortableDataOrphanState.UNSAFE_ENTRY, "SESSION_NOT_SAFE_DIRECTORY")
                    continue
                }
                val real = try { session.toRealPath() } catch (_: Exception) {
                    findings += finding(name, PortableDataOrphanState.UNSAFE_ENTRY, "SESSION_PATH_UNRESOLVABLE")
                    continue
                }
                if (!real.startsWith(staging.toRealPath())) {
                    findings += finding(name, PortableDataOrphanState.UNSAFE_ENTRY, "SESSION_ESCAPES_STAGING_ROOT")
                    continue
                }

                val journalPath = real.resolve("transaction.journal")
                val committedPath = real.resolve("COMMITTED")
                val failedPath = real.resolve("rollback.failed")
                val journalExists = Files.exists(journalPath, LinkOption.NOFOLLOW_LINKS)
                val committedExists = Files.exists(committedPath, LinkOption.NOFOLLOW_LINKS)
                val failedExists = Files.exists(failedPath, LinkOption.NOFOLLOW_LINKS)

                val entryCount = countRegularTree(real, maxEntriesPerSession)
                if (entryCount == null) {
                    findings += finding(name, PortableDataOrphanState.UNSAFE_ENTRY, "SESSION_TREE_UNSAFE_OR_TOO_LARGE")
                    continue
                }
                val journal = if (journalExists && safeRegularFile(journalPath, 1_048_576L)) {
                    runCatching { PortableDataTransactionJournalCodec.decode(Files.readAllBytes(journalPath)) }.getOrNull()
                } else null
                val payloadCount = countRegularTree(real.resolve("payload"), maxEntriesPerSession)
                val backupCount = countRegularTree(real.resolve("backup"), maxEntriesPerSession)
                val state: PortableDataOrphanState
                val code: String
                when {
                    failedExists && safeRegularFile(failedPath, 4096L) -> {
                        state = PortableDataOrphanState.ROLLBACK_FAILED; code = "ROLLBACK_MARKER_PRESENT"
                    }
                    committedExists && safeEmptyRegularFile(committedPath) && journal != null -> {
                        state = PortableDataOrphanState.COMMITTED_PENDING_CLEANUP; code = "VALID_COMMIT_MARKER_AND_JOURNAL"
                    }
                    journalExists && journal != null && !committedExists -> {
                        state = PortableDataOrphanState.PREPARED_RECOVERY_REQUIRED; code = "VALID_PREPARED_JOURNAL"
                    }
                    journalExists || committedExists || failedExists -> {
                        state = PortableDataOrphanState.UNSAFE_ENTRY; code = "INVALID_OR_INCONSISTENT_TRANSACTION_METADATA"
                    }
                    else -> {
                        state = PortableDataOrphanState.INCOMPLETE_UNJOURNALED; code = "NO_TRANSACTION_JOURNAL"
                    }
                }
                findings += PortableDataOrphanFinding(name, state, code,
                    journal?.entries?.size, payloadCount, backupCount)
            }
        }
        return PortableDataOrphanInspection(inspected, truncated, findings.sortedBy { it.sessionName })
    }

    private fun countRegularTree(directory: Path, limit: Int): Int? {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return 0
        if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return null
        var count = 0
        var unsafe = false
        var overflow = false
        Files.walkFileTree(directory, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                if (Files.isSymbolicLink(dir) || !attrs.isDirectory) {
                    unsafe = true
                    return java.nio.file.FileVisitResult.TERMINATE
                }
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                if (Files.isSymbolicLink(file) || !attrs.isRegularFile) {
                    unsafe = true
                    return java.nio.file.FileVisitResult.TERMINATE
                }
                count++
                if (count > limit) {
                    overflow = true
                    return java.nio.file.FileVisitResult.TERMINATE
                }
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: java.io.IOException): java.nio.file.FileVisitResult {
                unsafe = true
                return java.nio.file.FileVisitResult.TERMINATE
            }
        })
        return count.takeIf { !unsafe && !overflow }
    }

    private fun safeRegularFile(path: Path, maxBytes: Long): Boolean =
        !Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { Files.size(path) in 0..maxBytes }.getOrDefault(false)

    private fun safeEmptyRegularFile(path: Path): Boolean =
        safeRegularFile(path, 0L)

    private fun finding(name: String, state: PortableDataOrphanState, code: String) =
        PortableDataOrphanFinding(name, state, code)
}
