package com.orion.assistant.core

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Serializes access to one ORION data root across store instances in this JVM
 * and, where the filesystem supports advisory locks, across OS processes.
 *
 * A lease is deliberately held for the complete import lifecycle (begin through
 * commit/rollback), not just the final rename phase. This prevents startup
 * recovery in another instance from deleting a session that is still active.
 *
 * The lock file is internal metadata, not a security boundary against a hostile
 * process with write access to the ORION root. The root must remain private.
 */
internal class PortableDataRootLock(
    private val root: Path,
    private val stagingRoot: Path
) {
    private val lockFile = stagingRoot.resolve(".root.lock")

    init {
        Files.createDirectories(stagingRoot)
        require(!Files.isSymbolicLink(stagingRoot)) { "Staging root cannot be a symbolic link." }
        require(stagingRoot.toRealPath().startsWith(root.toRealPath())) {
            "Staging root escapes ORION storage."
        }
        if (Files.exists(lockFile, LinkOption.NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(lockFile) &&
                Files.isRegularFile(lockFile, LinkOption.NOFOLLOW_LINKS)) {
                "Unsafe ORION root lock file."
            }
        }
    }

    fun acquire(): Lease {
        val key = root.toRealPath()
        val owner = Thread.currentThread()
        // Semaphore.acquire() is non-reentrant. Without this guard, code that
        // opens a second store/session on the same thread while holding a lease
        // would wait forever on its own lease. Fail fast instead of deadlocking.
        check(activeOwners[key] !== owner) {
            "The current thread already holds the ORION root lock."
        }
        val processGate = gates.computeIfAbsent(key) { Semaphore(1, true) }
        processGate.acquire()
        var registeredOwner = false
        var channel: FileChannel? = null
        var fileLock: FileLock? = null
        try {
            activeOwners[key] = owner
            registeredOwner = true
            // Re-check after taking the process gate to avoid a same-JVM race.
            require(!Files.isSymbolicLink(stagingRoot) && stagingRoot.toRealPath().startsWith(key))
            if (Files.exists(lockFile, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(lockFile) &&
                    Files.isRegularFile(lockFile, LinkOption.NOFOLLOW_LINKS))
            }
            channel = FileChannel.open(
                lockFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
            )
            fileLock = channel.lock()
            return Lease(key, owner, processGate, channel, fileLock)
        } catch (failure: Throwable) {
            runCatching { fileLock?.release() }
            runCatching { channel?.close() }
            if (registeredOwner) activeOwners.remove(key, owner)
            processGate.release()
            throw failure
        }
    }

    class Lease internal constructor(
        private val rootKey: Path,
        private val owner: Thread,
        private val processGate: Semaphore,
        private val channel: FileChannel,
        private val fileLock: FileLock
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                fileLock.release()
            } finally {
                try {
                    channel.close()
                } finally {
                    activeOwners.remove(rootKey, owner)
                    processGate.release()
                }
            }
        }
    }

    companion object {
        private val gates = ConcurrentHashMap<Path, Semaphore>()
        private val activeOwners = ConcurrentHashMap<Path, Thread>()
    }
}
