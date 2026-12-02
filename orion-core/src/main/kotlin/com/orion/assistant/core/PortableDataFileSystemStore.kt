package com.orion.assistant.core

import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Base64
import java.util.UUID

/**
 * JVM filesystem adapter for portable data imports.
 *
 * A durable PREPARED journal is written before the first live-tree mutation.
 * On construction, unfinished transactions are rolled back before new imports
 * are accepted. This is recovery from process interruption, not a guarantee
 * against every filesystem/controller/power-loss failure. Android SAF requires
 * a separate adapter and cannot inherit Java NIO atomic-move assumptions.
 */
class PortableDataFileSystemStore(rootDirectory: Path) : PortableDataStagingStore {
    private val root: Path
    private val stagingRoot: Path
    private val dataRoot: Path
    private val commitLock = Any()

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        stagingRoot = root.resolve(".orion-staging")
        dataRoot = root.resolve("data")
        ensureSafeDirectory(root, stagingRoot)
        ensureSafeDirectory(root, dataRoot)
        synchronized(commitLock) { recoverInterruptedTransactions() }
    }

    override fun begin(bundleId: String): PortableDataStagingSession {
        require(bundleId.matches(Regex("[a-f0-9]{32}"))) { "Invalid bundle id." }
        val sessionDirectory = stagingRoot.resolve("$bundleId-${UUID.randomUUID()}")
        Files.createDirectory(sessionDirectory)
        val payloadDirectory = sessionDirectory.resolve("payload")
        val backupDirectory = sessionDirectory.resolve("backup")
        Files.createDirectory(payloadDirectory)
        Files.createDirectory(backupDirectory)
        return Session(sessionDirectory, payloadDirectory, backupDirectory)
    }

    private inner class Session(
        private val sessionDirectory: Path,
        private val payloadDirectory: Path,
        private val backupDirectory: Path
    ) : PortableDataStagingSession {
        private val staged = linkedMapOf<String, Path>()
        private var finished = false
        private var committed = false

        override fun stage(path: String, input: InputStream, maxBytes: Long): PortableDataPayload {
            check(!finished) { "Import session is already closed." }
            val parsed = parseStoredPath(path) ?: throw IllegalArgumentException("Unsafe data path.")
            require(maxBytes >= 0L && maxBytes <= parsed.area.maxEntryBytes)
            require(path == parsed.normalizedPath) { "Path is not canonical." }
            require(!staged.containsKey(path)) { "Duplicate staged path." }

            val destination = resolveUnder(payloadDirectory, parsed.relativePath)
            createSafeParents(payloadDirectory, destination.parent)
            val temporary = destination.resolveSibling(destination.fileName.toString() + ".part")
            var count = 0L
            try {
                input.use { source ->
                    FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = source.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            val next = count + read.toLong()
                            if (next < count || next > maxBytes) throw IllegalArgumentException("Entry exceeds its streaming quota.")
                            val byteBuffer = java.nio.ByteBuffer.wrap(buffer, 0, read)
                            while (byteBuffer.hasRemaining()) channel.write(byteBuffer)
                            count = next
                        }
                        channel.force(true)
                    }
                }
                move(temporary, destination)
                staged[path] = destination
            } catch (failure: Exception) {
                Files.deleteIfExists(temporary)
                throw failure
            }
            return PortableDataPayload {
                val readable = if (committed) resolveUnder(dataRoot, parsed.relativePath) else destination
                Files.newInputStream(readable)
            }
        }

        override fun commit(conflictPolicy: PortableDataConflictPolicy): Int = synchronized(commitLock) {
            check(!finished) { "Import session is already closed." }
            val destinations = staged.keys.associateWith { key ->
                val parsed = parseStoredPath(key) ?: error("Staged path became invalid.")
                resolveUnder(dataRoot, parsed.relativePath)
            }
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
            val publish = destinations.filter { (_, destination) ->
                conflictPolicy != PortableDataConflictPolicy.KEEP_EXISTING ||
                    !Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
            }
            val plan = publish.keys.toList()
            writeJournal(sessionDirectory, "PREPARED", plan)
            try {
                publish.forEach { (key, destination) ->
                    createSafeParents(dataRoot, destination.parent)
                    if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                        val backup = backupPath(key)
                        createSafeParents(backupDirectory, backup.parent)
                        move(destination, backup)
                    }
                    move(staged.getValue(key), destination)
                }
                writeJournal(sessionDirectory, "COMMITTED", emptyList())
                committed = true
                finished = true
                deleteTree(sessionDirectory)
                publish.size
            } catch (failure: Exception) {
                runCatching { rollbackPlan(sessionDirectory, plan) }
                throw failure
            }
        }

        private fun backupPath(key: String): Path {
            val parsed = parseStoredPath(key) ?: error("Invalid journal path.")
            return resolveUnder(backupDirectory, parsed.relativePath)
        }

        override fun rollback() {
            if (finished) return
            finished = true
            deleteTree(sessionDirectory)
        }
    }

    /**
     * A PREPARED journal is the durable decision boundary. Recovery rolls it
     * back; COMMITTED means publication completed and only cleanup is needed.
     */
    private fun recoverInterruptedTransactions() {
        // Snapshot entries before cleanup: deleting the current directory while
        // iterating a live DirectoryStream can cause provider-dependent skips.
        val sessions = Files.newDirectoryStream(stagingRoot).use { it.toList() }
        for (session in sessions) {
                if (Files.isSymbolicLink(session) || !Files.isDirectory(session, LinkOption.NOFOLLOW_LINKS)) continue
                val journal = session.resolve("transaction.journal")
                if (!Files.exists(journal, LinkOption.NOFOLLOW_LINKS)) {
                    // No live-tree mutation is permitted before journal creation.
                    deleteTree(session)
                    continue
                }
                val lines = Files.readAllLines(journal, Charsets.UTF_8)
                when (lines.firstOrNull()) {
                    "COMMITTED" -> deleteTree(session)
                    "PREPARED" -> {
                        val paths = lines.drop(1).map { decodeJournalPath(it) }
                        rollbackPlan(session, paths)
                    }
                    else -> throw IllegalStateException("Unknown ORION transaction journal; refusing to modify data.")
                }
        }
    }

    private fun rollbackPlan(session: Path, paths: List<String>) {
        val payloadRoot = session.resolve("payload")
        val backupRoot = session.resolve("backup")
        for (key in paths.asReversed()) {
            val parsed = parseStoredPath(key) ?: throw IllegalStateException("Unsafe path in transaction journal.")
            val destination = resolveUnder(dataRoot, parsed.relativePath)
            val staged = resolveUnder(payloadRoot, parsed.relativePath)
            val backup = resolveUnder(backupRoot, parsed.relativePath)
            verifyNoSymlinkComponents(dataRoot, destination)
            if (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) Files.delete(destination)
                createSafeParents(dataRoot, destination.parent)
                move(backup, destination)
            } else if (!Files.exists(staged, LinkOption.NOFOLLOW_LINKS)) {
                // No prior file existed and staged payload has already moved live.
                Files.deleteIfExists(destination)
            }
        }
        deleteTree(session)
    }

    private fun writeJournal(session: Path, state: String, paths: List<String>) {
        require(state == "PREPARED" || state == "COMMITTED")
        val lines = buildList {
            add(state)
            if (state == "PREPARED") paths.forEach { add(encodeJournalPath(it)) }
        }
        val target = session.resolve("transaction.journal")
        val temporary = session.resolve("transaction.journal.part")
        val bytes = (lines.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)
        FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use { channel ->
            val buffer = java.nio.ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
        moveReplace(temporary, target)
        forceDirectory(session)
    }

    private fun encodeJournalPath(path: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(path.toByteArray(Charsets.UTF_8))

    private fun decodeJournalPath(value: String): String {
        val decoded = Base64.getUrlDecoder().decode(value)
        val canonical = Base64.getUrlEncoder().withoutPadding().encodeToString(decoded)
        require(canonical == value) { "Noncanonical transaction journal path." }
        val path = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(decoded)).toString()
        val parsed = parseStoredPath(path) ?: throw IllegalStateException("Invalid transaction journal path.")
        require(parsed.normalizedPath == path)
        return path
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
        for (part in base.relativize(parent)) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current) && Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) { "Unsafe directory component." }
            } else Files.createDirectory(current)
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
        } else Files.createDirectory(directory)
        require(directory.toRealPath().startsWith(base))
    }

    private fun move(source: Path, destination: Path) {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, destination)
        }
    }

    private fun moveReplace(source: Path, destination: Path) {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun forceDirectory(directory: Path) {
        runCatching { FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) } }
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
