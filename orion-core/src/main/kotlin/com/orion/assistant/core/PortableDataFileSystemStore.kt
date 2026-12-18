package com.orion.assistant.core

import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

/**
 * JVM filesystem adapter for the portable data import transaction.
 *
 * The supplied root is ORION-owned storage. Imports are staged below that root,
 * verified before commit, and never extracted directly into data/. This adapter
 * rejects symlinks in every traversed component. A bounded write-ahead journal
 * supports startup rollback of interrupted publication; directory durability is
 * best-effort and this is not an Android SAF adapter.
 */
internal enum class PortableDataFaultPoint {
    AFTER_PREPARED_JOURNAL,
    AFTER_ORIGINAL_BACKUP,
    AFTER_PAYLOAD_PUBLISHED,
    BEFORE_COMMITTED_MARKER,
    AFTER_COMMITTED_MARKER
}

internal fun interface PortableDataFaultInjector {
    fun hit(point: PortableDataFaultPoint)
}

class PortableDataFileSystemStore private constructor(
    rootDirectory: Path,
    private val faultInjector: PortableDataFaultInjector,
    @Suppress("UNUSED_PARAMETER") testSeam: Unit
) : PortableDataStagingStore {
    constructor(rootDirectory: Path) : this(rootDirectory, PortableDataFaultInjector { }, Unit)

    internal constructor(
        rootDirectory: Path,
        faultInjector: PortableDataFaultInjector
    ) : this(rootDirectory, faultInjector, Unit)

    private val root: Path
    private val stagingRoot: Path
    private val dataRoot: Path
    private val commitLock = Any()
    private val rootLock: PortableDataRootLock

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        stagingRoot = root.resolve(".orion-staging")
        dataRoot = root.resolve("data")
        ensureSafeDirectory(root, stagingRoot)
        ensureSafeDirectory(root, dataRoot)
        rootLock = PortableDataRootLock(root, stagingRoot)
        rootLock.acquire().use { recoverInterruptedSessions() }
    }

    override fun begin(bundleId: String): PortableDataStagingSession {
        require(bundleId.matches(Regex("[a-f0-9]{32}"))) { "Invalid bundle id." }
        val lease = rootLock.acquire()
        try {
            // Check recovery markers only while holding the root-wide lease;
            // constructor-time scans could race a different active importer.
            Files.list(stagingRoot).use { sessions ->
                require(sessions.noneMatch {
                    Files.exists(it.resolve("rollback.failed"), LinkOption.NOFOLLOW_LINKS)
                }) { "A previous import needs manual recovery; refusing new writes." }
            }
            val sessionDirectory = stagingRoot.resolve("$bundleId-${UUID.randomUUID()}")
            Files.createDirectory(sessionDirectory)
            val payloadDirectory = sessionDirectory.resolve("payload")
            val backupDirectory = sessionDirectory.resolve("backup")
            Files.createDirectory(payloadDirectory)
            Files.createDirectory(backupDirectory)
            return Session(sessionDirectory, payloadDirectory, backupDirectory, lease)
        } catch (failure: Throwable) {
            lease.close()
            throw failure
        }
    }

    private inner class Session(
        private val sessionDirectory: Path,
        private val payloadDirectory: Path,
        private val backupDirectory: Path,
        private val rootLease: PortableDataRootLock.Lease
    ) : PortableDataStagingSession {
        private val staged = linkedMapOf<String, Path>()
        private var stagedBytes = 0L
        private var finished = false
        private var preserveSession = false

        override fun stage(path: String, input: InputStream, maxBytes: Long): PortableDataPayload {
            check(!finished) { "Import session is already closed." }
            val parsed = parseStoredPath(path) ?: throw IllegalArgumentException("Unsafe data path.")
            require(maxBytes >= 0L && maxBytes <= parsed.area.maxEntryBytes)
            require(path == parsed.normalizedPath) { "Path is not canonical." }
            require(!staged.containsKey(path)) { "Duplicate staged path." }
            require(staged.size < MAX_STAGED_ENTRIES) { "Too many staged files." }

            val destination = resolveUnder(payloadDirectory, "${parsed.area.directory}/${parsed.relativePath}")
            createSafeParents(payloadDirectory, destination.parent)
            val temporary = destination.resolveSibling(destination.fileName.toString() + ".part")
            var count = 0L
            try {
                input.use { source ->
                    FileChannel.open(
                        temporary,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE
                    ).use { channel ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            var read = source.read(buffer)
                            if (read < 0) break
                            if (read == 0) {
                                // InputStream permits a zero-length result for a non-empty
                                // request. Do not spin forever: force progress with one byte.
                                val single = source.read()
                                if (single < 0) break
                                buffer[0] = single.toByte()
                                read = 1
                            }
                            val next = count + read.toLong()
                            if (next < count || next > maxBytes ||
                                next > MAX_STAGED_BYTES || stagedBytes > MAX_STAGED_BYTES - next) {
                                throw IllegalArgumentException("Entry or bundle exceeds its streaming quota.")
                            }
                            var byteBuffer = java.nio.ByteBuffer.wrap(buffer, 0, read)
                            while (byteBuffer.hasRemaining()) channel.write(byteBuffer)
                            count = next
                        }
                        channel.force(true)
                    }
                }
                move(temporary, destination)
                staged[path] = destination
                stagedBytes += count
            } catch (failure: Throwable) {
                runCatching { Files.deleteIfExists(temporary) }
                throw failure
            }
            return PortableDataPayload { Files.newInputStream(destination) }
        }

        override fun commit(conflictPolicy: PortableDataConflictPolicy): Int = synchronized(commitLock) {
            check(!finished) { "Import session is already closed." }
            val destinations = staged.keys.associateWith { key ->
                val parsed = parseStoredPath(key) ?: error("Staged path became invalid.")
                resolveUnder(dataRoot, "${parsed.area.directory}/${parsed.relativePath}")
            }

            // Preflight every destination before the first live-tree mutation.
            destinations.values.forEach { destination ->
                verifyNoSymlinkComponents(dataRoot, destination)
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS) &&
                    conflictPolicy == PortableDataConflictPolicy.REJECT_EXISTING) {
                    throw IllegalStateException("Destination already exists.")
                }
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS) &&
                    !Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS)) {
                    throw IllegalStateException("Destination is not a regular file.")
                }
            }

            val publish = destinations.filter { (key, destination) ->
                conflictPolicy != PortableDataConflictPolicy.KEEP_EXISTING ||
                    !Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
            }
            val transactionEntries = publish.map { (key, destination) ->
                val stagedFile = staged.getValue(key)
                require(Files.isRegularFile(stagedFile, LinkOption.NOFOLLOW_LINKS) &&
                    !Files.isSymbolicLink(stagedFile)) { "Staged payload is not a regular file." }
                val newSize = Files.size(stagedFile)
                val newHash = sha256File(stagedFile)
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                    require(Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS)) {
                        "Only regular files can be replaced."
                    }
                    PortableDataTransactionEntry(
                        key, true, Files.size(destination), sha256File(destination), newSize, newHash
                    )
                } else {
                    PortableDataTransactionEntry(key, false, newSize = newSize, newSha256 = newHash)
                }
            }
            val journalBytes = PortableDataTransactionJournalCodec.encode(transactionEntries)
                ?: throw IllegalStateException("Transaction journal exceeds limits or contains invalid paths.")
            try {
                writePreparedJournal(sessionDirectory, journalBytes)
                faultInjector.hit(PortableDataFaultPoint.AFTER_PREPARED_JOURNAL)
                publish.forEach { (key, destination) ->
                    createSafeParents(dataRoot, destination.parent)
                    if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                        val backup = resolveUnder(backupDirectory, key.removePrefix("data/"))
                        createSafeParents(backupDirectory, backup.parent)
                        move(destination, backup)
                        faultInjector.hit(PortableDataFaultPoint.AFTER_ORIGINAL_BACKUP)
                        forceDirectory(destination.parent)
                        forceDirectory(backup.parent)
                    }
                    move(staged.getValue(key), destination)
                    faultInjector.hit(PortableDataFaultPoint.AFTER_PAYLOAD_PUBLISHED)
                    forceDirectory(destination.parent)
                }
                // A durable commit marker is written only after every payload
                // rename succeeds. Without it, startup recovery rolls back.
                faultInjector.hit(PortableDataFaultPoint.BEFORE_COMMITTED_MARKER)
                writeCommittedMarker(sessionDirectory)
                faultInjector.hit(PortableDataFaultPoint.AFTER_COMMITTED_MARKER)
                finished = true
                // Cleanup failure must not undo committed user data.
                runCatching { cleanupCommittedSession(sessionDirectory) }
                runCatching { rootLease.close() }
                publish.size
            } catch (failure: Throwable) {
                // If marker creation reached the filesystem before a close/force
                // error, every payload rename had already completed. Treat that
                // transaction as committed rather than undoing a visible commit.
                val marker = sessionDirectory.resolve("COMMITTED")
                if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS) &&
                    !Files.isSymbolicLink(marker) &&
                    Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) &&
                    Files.size(marker) == 0L) {
                    finished = true
                    runCatching { cleanupCommittedSession(sessionDirectory) }
                    runCatching { rootLease.close() }
                    return@synchronized publish.size
                }
                // Keep the root lease until the coordinator invokes rollback().
                // Reconcile from the durable journal, not in-memory bookkeeping:
                // a rename may succeed immediately before an exception, leaving no
                // opportunity to append that path to an "installed" list.
                val rollbackComplete = runCatching {
                    val journalPath = sessionDirectory.resolve("transaction.journal")
                    if (Files.exists(journalPath, LinkOption.NOFOLLOW_LINKS)) {
                        require(!Files.isSymbolicLink(journalPath) &&
                            Files.isRegularFile(journalPath, LinkOption.NOFOLLOW_LINKS) &&
                            Files.size(journalPath) <= 1_048_576L) {
                            "Unsafe transaction journal during immediate rollback."
                        }
                        val journal = PortableDataTransactionJournalCodec.decode(
                            Files.readAllBytes(journalPath)
                        ) ?: error("Invalid transaction journal during immediate rollback.")
                        rollbackPreparedSession(sessionDirectory, journal)
                    }
                }.isSuccess
                if (!rollbackComplete) {
                    preserveSession = true
                    runCatching {
                        Files.writeString(
                            sessionDirectory.resolve("rollback.failed"),
                            "Manual recovery required. Preserve this directory.\\n",
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE
                        )
                    }
                }
                throw failure
            }
        }

        override fun rollback() {
            if (finished) return
            if (preserveSession ||
                Files.exists(sessionDirectory.resolve("rollback.failed"), LinkOption.NOFOLLOW_LINKS)) {
                // Preserve backups and block later imports if rollback was incomplete.
                rootLease.close()
                return
            }
            finished = true
            try {
                deleteTree(sessionDirectory)
            } finally {
                rootLease.close()
            }
        }
    }

    /**
     * Called only while holding the root-wide lock. Sessions without a journal
     * never touched data/ and can be discarded. PREPARED sessions are reversed;
     * COMMITTED sessions are retained and only their temporary files are removed.
     */
    private fun recoverInterruptedSessions() {
        Files.list(stagingRoot).use { sessions ->
            sessions.filter { it.fileName.toString() != ".root.lock" }.forEach { session ->
                require(!Files.isSymbolicLink(session) &&
                    Files.isDirectory(session, LinkOption.NOFOLLOW_LINKS)) {
                    "Unexpected object in ORION staging root; refusing recovery."
                }
                val journalPath = session.resolve("transaction.journal")
                val committedPath = session.resolve("COMMITTED")
                val failedPath = session.resolve("rollback.failed")
                if (Files.exists(failedPath, LinkOption.NOFOLLOW_LINKS)) {
                    require(!Files.isSymbolicLink(failedPath) &&
                        Files.isRegularFile(failedPath, LinkOption.NOFOLLOW_LINKS)) {
                        "Unsafe rollback failure marker."
                    }
                }
                if (Files.exists(committedPath, LinkOption.NOFOLLOW_LINKS)) {
                    // COMMITTED is created only after every destination is published.
                    // It is deliberately checked before the journal because cleanup
                    // removes the journal before removing this marker.
                    require(!Files.isSymbolicLink(committedPath) &&
                        Files.isRegularFile(committedPath, LinkOption.NOFOLLOW_LINKS) &&
                        Files.size(committedPath) == 0L) { "Invalid commit marker." }
                    cleanupCommittedSession(session)
                    return@forEach
                }
                if (!Files.exists(journalPath, LinkOption.NOFOLLOW_LINKS)) {
                    require(!Files.exists(failedPath, LinkOption.NOFOLLOW_LINKS)) {
                        "Rollback failure marker exists without a transaction journal."
                    }
                    deleteTree(session)
                    return@forEach
                }
                require(!Files.isSymbolicLink(journalPath) &&
                    Files.isRegularFile(journalPath, LinkOption.NOFOLLOW_LINKS)) {
                    "Unsafe transaction journal."
                }
                require(Files.size(journalPath) <= 1_048_576L) {
                    "Transaction journal exceeds its maximum size."
                }
                val journal = PortableDataTransactionJournalCodec.decode(Files.readAllBytes(journalPath))
                    ?: error("Invalid transaction journal; refusing unsafe recovery.")
                rollbackPreparedSession(session, journal)
                deleteTree(session)
            }
        }
    }

    /**
     * Remove a committed session in an order that leaves COMMITTED present until
     * every rollback-capable artifact is gone. If cleanup is interrupted, startup
     * can still distinguish a completed publication from a PREPARED transaction.
     */
    private fun cleanupCommittedSession(session: Path) {
        deleteTree(session.resolve("payload"))
        deleteTree(session.resolve("backup"))
        Files.deleteIfExists(session.resolve("transaction.journal.tmp"))
        Files.deleteIfExists(session.resolve("transaction.journal"))
        Files.deleteIfExists(session.resolve("rollback.failed"))
        forceDirectory(session)
        Files.deleteIfExists(session.resolve("COMMITTED"))
        forceDirectory(session)
        Files.deleteIfExists(session)
    }

    private fun rollbackPreparedSession(
        session: Path,
        journal: PortableDataTransactionJournal
    ) {
        val payloadRoot = session.resolve("payload")
        val backupRoot = session.resolve("backup")
        require(Files.isDirectory(payloadRoot, LinkOption.NOFOLLOW_LINKS) &&
            !Files.isSymbolicLink(payloadRoot)) { "Missing or unsafe transaction payload." }
        require(Files.isDirectory(backupRoot, LinkOption.NOFOLLOW_LINKS) &&
            !Files.isSymbolicLink(backupRoot)) { "Missing or unsafe transaction backup." }

        journal.entries.asReversed().forEach { entry ->
            val parsed = parseStoredPath(entry.path) ?: error("Unsafe journal destination.")
            val destination = resolveUnder(dataRoot, "${parsed.area.directory}/${parsed.relativePath}")
            val staged = resolveUnder(payloadRoot, "${parsed.area.directory}/${parsed.relativePath}")
            val backup = resolveUnder(backupRoot, "${parsed.area.directory}/${parsed.relativePath}")
            verifyNoSymlinkComponents(dataRoot, destination)
            verifyNoSymlinkComponents(payloadRoot, staged)
            verifyNoSymlinkComponents(backupRoot, backup)

            val backupExists = Files.exists(backup, LinkOption.NOFOLLOW_LINKS)
            val stagedExists = Files.exists(staged, LinkOption.NOFOLLOW_LINKS)
            val destinationExists = Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
            if (backupExists) {
                require(entry.hadOriginal && Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS) &&
                    matchesOriginal(backup, entry)) {
                    "Transaction backup is missing, unsafe or does not match the original file."
                }
                if (destinationExists) {
                    require(matchesNewPayload(destination, entry)) {
                        "Published destination differs from the transaction payload; refusing destructive recovery."
                    }
                    Files.delete(destination)
                }
                createSafeParents(dataRoot, destination.parent)
                move(backup, destination)
                forceDirectory(destination.parent)
            } else if (entry.hadOriginal) {
                // If the backup rename never happened, the exact original must remain live.
                require(destinationExists && Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS) &&
                    matchesOriginal(destination, entry)) {
                    "Original file and its backup are both missing or altered; refusing destructive recovery."
                }
            } else if (!stagedExists && destinationExists) {
                // Delete only the exact payload that this transaction intended to publish.
                require(matchesNewPayload(destination, entry)) {
                    "Unexpected destination at a new-file path; refusing destructive recovery."
                }
                Files.delete(destination)
                forceDirectory(destination.parent)
            } else if (stagedExists) {
                require(!destinationExists) {
                    "Unexpected destination appeared during recovery."
                }
            }
        }
    }

    private fun matchesNewPayload(path: Path, entry: PortableDataTransactionEntry): Boolean {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            !Files.isSymbolicLink(path) &&
            Files.size(path) == entry.newSize &&
            sha256File(path) == entry.newSha256
    }

    private fun matchesOriginal(path: Path, entry: PortableDataTransactionEntry): Boolean {
        val expectedSize = entry.originalSize ?: return false
        val expectedHash = entry.originalSha256 ?: return false
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) ||
            Files.size(path) != expectedSize) return false
        return sha256File(path) == expectedHash
    }

    private fun sha256File(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writePreparedJournal(session: Path, bytes: ByteArray) {
        val temporary = session.resolve("transaction.journal.tmp")
        val journal = session.resolve("transaction.journal")
        FileChannel.open(
            temporary,
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE
        ).use { channel ->
            val buffer = java.nio.ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
        move(temporary, journal)
        forceDirectory(session)
    }

    private fun writeCommittedMarker(session: Path) {
        val marker = session.resolve("COMMITTED")
        FileChannel.open(
            marker,
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE
        ).use { it.force(true) }
        forceDirectory(session)
    }

    private fun forceDirectory(directory: Path) {
        runCatching {
            FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
        }
    }

    private companion object {
        const val MAX_STAGED_ENTRIES = 4096
        const val MAX_STAGED_BYTES = 4L * 1024L * 1024L * 1024L
    }

    private fun parseStoredPath(path: String): PortableDataPath? {
        if (!path.startsWith("data/")) return null
        return PortableDataPathPolicy.parse(path.removePrefix("data/"))
    }

    private fun resolveUnder(base: Path, relative: String): Path {
        val resolved = base.resolve(relative).normalize()
        require(resolved.startsWith(base.normalize())) { "Path escapes storage root." }
        return resolved
    }

    private fun createSafeParents(base: Path, parent: Path) {
        require(parent.normalize().startsWith(base.normalize()))
        var current = base
        val relative = base.relativize(parent)
        for (part in relative) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current) && Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    "Unsafe directory component."
                }
            } else {
                Files.createDirectory(current)
            }
        }
    }

    private fun verifyNoSymlinkComponents(base: Path, target: Path) {
        require(target.normalize().startsWith(base.normalize()))
        var current = base
        for (part in base.relativize(target)) {
            current = current.resolve(part)
            require(!Files.isSymbolicLink(current)) { "Symbolic link in destination path." }
        }
    }

    private fun ensureSafeDirectory(base: Path, directory: Path) {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(directory) && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
        } else {
            Files.createDirectory(directory)
        }
        require(directory.toRealPath().startsWith(base))
    }

    private fun move(source: Path, destination: Path) {
        // This store's recovery protocol depends on rename atomicity. A copy/delete
        // fallback can expose partial files after a crash, so unsupported atomic
        // moves fail closed and leave the journal/session available for recovery.
        Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
