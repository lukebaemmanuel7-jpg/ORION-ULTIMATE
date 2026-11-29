package com.orion.assistant.core

import java.util.UUID

enum class PortableDataRecoverySessionState {
    READY,
    CLAIMED,
    CLOSED,
    EXPIRED
}

data class PortableDataRecoverySessionSnapshot(
    val sessionId: String,
    val state: PortableDataRecoverySessionState,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val fileCount: Int,
    val totalBytes: Long,
    val targetPaths: List<String>
)

/**
 * Owns the lifetime of verified recovery batches between preparation and handoff.
 *
 * A READY batch is temporary and is closed on expiry, explicit close, or manager
 * shutdown. claim() transfers ownership exactly once to the caller; after that,
 * the caller must close the returned batch. This manager never publishes into
 * data/ and never treats a staged batch as permission to restore.
 *
 * nowMillis must be a monotonic clock (for example System.nanoTime converted to
 * milliseconds), not wall-clock time that can jump backwards.
 */
class PortableDataRecoverySessionManager(
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
    private val maxReadySessions: Int = 4,
    private val nowMillis: () -> Long
) : AutoCloseable {
    private data class Entry(
        var snapshot: PortableDataRecoverySessionSnapshot,
        var batch: PortableDataRecoveryPreparedBatch?
    )

    private val entries = linkedMapOf<String, Entry>()
    private var managerClosed = false

    init {
        require(ttlMillis in 1..MAX_TTL_MILLIS) { "Recovery session TTL is outside the supported range." }
        require(maxReadySessions in 1..MAX_READY_SESSIONS) { "Invalid recovery session capacity." }
    }

    @Synchronized
    fun register(batch: PortableDataRecoveryPreparedBatch): PortableDataRecoverySessionSnapshot {
        check(!managerClosed) { "Recovery session manager is closed." }
        expireDueSessions()
        require(entries.values.count {
            it.snapshot.state == PortableDataRecoverySessionState.READY
        } < maxReadySessions) { "Too many prepared recovery sessions are active." }

        val createdAt = nowMillis()
        require(createdAt >= 0L && createdAt <= Long.MAX_VALUE - ttlMillis) {
            "Monotonic clock value is outside the supported range."
        }
        val id = UUID.randomUUID().toString().replace("-", "")
        val snapshot = PortableDataRecoverySessionSnapshot(
            sessionId = id,
            state = PortableDataRecoverySessionState.READY,
            createdAtMillis = createdAt,
            expiresAtMillis = createdAt + ttlMillis,
            fileCount = batch.stagedFiles.size,
            totalBytes = batch.totalBytes,
            targetPaths = batch.stagedFiles.map { it.targetPath }.sorted()
        )
        entries[id] = Entry(snapshot, batch)
        trimHistory()
        return snapshot
    }

    /** Returns a read-only snapshot; expired READY sessions are cleaned first. */
    @Synchronized
    fun inspect(sessionId: String): PortableDataRecoverySessionSnapshot? {
        expireDueSessions()
        return entries[sessionId]?.snapshot
    }

    @Synchronized
    fun list(): List<PortableDataRecoverySessionSnapshot> {
        expireDueSessions()
        return entries.values.map { it.snapshot }.sortedBy { it.createdAtMillis }
    }

    /**
     * Transfers a READY batch to exactly one caller. The caller becomes
     * responsible for closing it. A second claim or an expired ID returns null.
     */
    @Synchronized
    fun claim(sessionId: String): PortableDataRecoveryPreparedBatch? {
        expireDueSessions()
        val entry = entries[sessionId] ?: return null
        if (entry.snapshot.state != PortableDataRecoverySessionState.READY) return null
        val batch = entry.batch ?: return null
        entry.batch = null
        entry.snapshot = entry.snapshot.copy(state = PortableDataRecoverySessionState.CLAIMED)
        return batch
    }

    @Synchronized
    fun closeSession(sessionId: String): Boolean {
        expireDueSessions()
        val entry = entries[sessionId] ?: return false
        if (entry.snapshot.state != PortableDataRecoverySessionState.READY) return false
        entry.batch?.close()
        entry.batch = null
        entry.snapshot = entry.snapshot.copy(state = PortableDataRecoverySessionState.CLOSED)
        return true
    }

    @Synchronized
    override fun close() {
        if (managerClosed) return
        managerClosed = true
        entries.values.forEach { entry ->
            if (entry.snapshot.state == PortableDataRecoverySessionState.READY) {
                runCatching { entry.batch?.close() }
                entry.batch = null
                entry.snapshot = entry.snapshot.copy(state = PortableDataRecoverySessionState.CLOSED)
            }
        }
    }

    private fun expireDueSessions() {
        val now = nowMillis()
        entries.values.forEach { entry ->
            if (entry.snapshot.state == PortableDataRecoverySessionState.READY &&
                now >= entry.snapshot.expiresAtMillis) {
                runCatching { entry.batch?.close() }
                entry.batch = null
                entry.snapshot = entry.snapshot.copy(state = PortableDataRecoverySessionState.EXPIRED)
            }
        }
    }

    private fun trimHistory() {
        val maximumHistory = maxReadySessions * 4
        while (entries.size > maximumHistory) {
            val removable = entries.entries.firstOrNull {
                it.value.snapshot.state != PortableDataRecoverySessionState.READY
            } ?: break
            entries.remove(removable.key)
        }
    }

    private companion object {
        const val DEFAULT_TTL_MILLIS = 15 * 60 * 1000L
        const val MAX_TTL_MILLIS = 24 * 60 * 60 * 1000L
        const val MAX_READY_SESSIONS = 64
    }
}
