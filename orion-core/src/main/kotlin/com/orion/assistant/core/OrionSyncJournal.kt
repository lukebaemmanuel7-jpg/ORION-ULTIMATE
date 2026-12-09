package com.orion.assistant.core

/**
 * Durable-outbox contract for multi-device sync. The store implementation must use
 * an atomic transaction for put/remove and survive process restarts. This CORE layer
 * deliberately does not choose Room, SQLite, files, or a platform-specific database.
 */
enum class OrionSyncJournalState { PENDING, IN_FLIGHT, ACKNOWLEDGED, FAILED }

data class OrionSyncJournalEntry(
    val id: String,
    val peerDeviceId: String,
    val batchIndex: Int,
    val batchDigest: String,
    val itemIds: List<String>,
    val state: OrionSyncJournalState,
    val attempts: Int,
    val createdAtEpochSeconds: Long,
    val updatedAtEpochSeconds: Long,
    val nextAttemptAtEpochSeconds: Long,
    val lastErrorCode: String? = null
)

interface OrionSyncJournalStore {
    fun loadAll(): List<OrionSyncJournalEntry>
    /** Must atomically insert or replace the complete entry. */
    fun put(entry: OrionSyncJournalEntry): Boolean
    fun remove(id: String): Boolean
}

enum class OrionSyncJournalResult { OK, NOT_FOUND, INVALID, CONFLICT, STORE_ERROR, LIMIT_REACHED }

/**
 * Idempotent, bounded sync outbox state machine. No payload bytes are stored here:
 * only batch identifiers/digests. Network adapters must verify the digest and peer
 * session independently before transmitting or accepting an acknowledgement.
 */
class OrionSyncJournal(
    private val store: OrionSyncJournalStore,
    private val capacity: Int = DEFAULT_CAPACITY,
    private val maxItemsPerBatch: Int = DEFAULT_MAX_ITEMS,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
) {
    private val entries = linkedMapOf<String, OrionSyncJournalEntry>()

    init {
        require(capacity in 1..MAX_CAPACITY)
        require(maxItemsPerBatch in 1..MAX_ITEMS_HARD_LIMIT)
        require(maxAttempts in 1..MAX_ATTEMPTS_HARD_LIMIT)
        val loaded = runCatching { store.loadAll() }.getOrElse {
            throw IllegalStateException("Impossible de charger le journal de synchronisation; démarrage refusé.", it)
        }
        require(loaded.size <= capacity && loaded.map { it.id }.distinct().size == loaded.size)
        require(loaded.all(::isValid))
        loaded.sortedBy { it.createdAtEpochSeconds }.forEach { entries[it.id] = it }
    }

    @Synchronized
    fun enqueue(entry: OrionSyncJournalEntry): OrionSyncJournalResult {
        if (!isValid(entry) || entry.state != OrionSyncJournalState.PENDING ||
            entry.attempts != 0 || entry.nextAttemptAtEpochSeconds != entry.createdAtEpochSeconds) {
            return OrionSyncJournalResult.INVALID
        }
        val existing = entries[entry.id]
        if (existing != null) {
            return if (existing.peerDeviceId == entry.peerDeviceId &&
                existing.batchIndex == entry.batchIndex && existing.batchDigest == entry.batchDigest && existing.itemIds == entry.itemIds)
                OrionSyncJournalResult.OK else OrionSyncJournalResult.CONFLICT
        }
        if (entries.size >= capacity) return OrionSyncJournalResult.LIMIT_REACHED
        return persist(entry)
    }

    @Synchronized
    fun markInFlight(id: String, now: Long): OrionSyncJournalResult {
        val current = entries[id] ?: return OrionSyncJournalResult.NOT_FOUND
        if (now < current.createdAtEpochSeconds || current.state != OrionSyncJournalState.PENDING ||
            now < current.nextAttemptAtEpochSeconds) return OrionSyncJournalResult.CONFLICT
        return persist(current.copy(state = OrionSyncJournalState.IN_FLIGHT, updatedAtEpochSeconds = now))
    }

    /** ACKs are accepted only for the exact peer and digest of an in-flight batch. */
    @Synchronized
    internal fun acknowledge(id: String, peerDeviceId: String, batchDigest: String, now: Long): OrionSyncJournalResult {
        val current = entries[id] ?: return OrionSyncJournalResult.NOT_FOUND
        if (current.state == OrionSyncJournalState.ACKNOWLEDGED) {
            return if (current.peerDeviceId == peerDeviceId && current.batchDigest == batchDigest)
                OrionSyncJournalResult.OK else OrionSyncJournalResult.CONFLICT
        }
        if (current.state != OrionSyncJournalState.IN_FLIGHT ||
            current.peerDeviceId != peerDeviceId || current.batchDigest != batchDigest ||
            now < current.updatedAtEpochSeconds) return OrionSyncJournalResult.CONFLICT
        return persist(current.copy(state = OrionSyncJournalState.ACKNOWLEDGED, updatedAtEpochSeconds = now))
    }

    @Synchronized
    fun scheduleRetry(id: String, now: Long, nextAttemptAt: Long, errorCode: String): OrionSyncJournalResult {
        val current = entries[id] ?: return OrionSyncJournalResult.NOT_FOUND
        if (current.state != OrionSyncJournalState.IN_FLIGHT || now < current.updatedAtEpochSeconds ||
            nextAttemptAt <= now || nextAttemptAt - now > MAX_RETRY_DELAY_SECONDS ||
            !errorCode.matches(ERROR_PATTERN)) return OrionSyncJournalResult.CONFLICT
        if (current.attempts + 1 >= maxAttempts) {
            return persist(current.copy(state = OrionSyncJournalState.FAILED,
                attempts = current.attempts + 1, updatedAtEpochSeconds = now,
                nextAttemptAtEpochSeconds = now, lastErrorCode = errorCode))
        }
        return persist(current.copy(state = OrionSyncJournalState.PENDING,
            attempts = current.attempts + 1, updatedAtEpochSeconds = now,
            nextAttemptAtEpochSeconds = nextAttemptAt, lastErrorCode = errorCode))
    }

    @Synchronized
    internal fun removeAcknowledged(id: String): OrionSyncJournalResult {
        val current = entries[id] ?: return OrionSyncJournalResult.NOT_FOUND
        if (current.state != OrionSyncJournalState.ACKNOWLEDGED) return OrionSyncJournalResult.CONFLICT
        val removed = runCatching { store.remove(id) }.getOrDefault(false)
        if (!removed) return OrionSyncJournalResult.STORE_ERROR
        entries.remove(id)
        return OrionSyncJournalResult.OK
    }

    /**
     * Remove one durable row after its payload has been deleted. This is used by
     * revocation cleanup: payload-first ordering makes any interrupted cleanup
     * fail closed because a remaining journal row has no deliverable envelope.
     */
    @Synchronized
    fun removeRevokedEntry(id: String, expectedPeerDeviceId: String): OrionSyncJournalResult {
        val current = entries[id] ?: return OrionSyncJournalResult.NOT_FOUND
        if (current.peerDeviceId != expectedPeerDeviceId) return OrionSyncJournalResult.CONFLICT
        val removed = runCatching { store.remove(id) }.getOrDefault(false)
        if (!removed) return OrionSyncJournalResult.STORE_ERROR
        entries.remove(id)
        return OrionSyncJournalResult.OK
    }

    @Synchronized
    fun snapshot(): List<OrionSyncJournalEntry> = entries.values.sortedWith(
        compareBy<OrionSyncJournalEntry> { it.createdAtEpochSeconds }.thenBy { it.id }
    )

    private fun persist(entry: OrionSyncJournalEntry): OrionSyncJournalResult {
        val saved = runCatching { store.put(entry) }.getOrDefault(false)
        if (!saved) return OrionSyncJournalResult.STORE_ERROR
        entries[entry.id] = entry
        return OrionSyncJournalResult.OK
    }

    private fun isValid(e: OrionSyncJournalEntry): Boolean =
        e.id.matches(ID_PATTERN) && e.peerDeviceId.matches(DEVICE_PATTERN) &&
            e.batchIndex in 0..MAX_BATCH_INDEX && e.batchDigest.matches(HASH_PATTERN) &&
            e.itemIds.isNotEmpty() && e.itemIds.size <= maxItemsPerBatch &&
            e.itemIds.distinct().size == e.itemIds.size && e.itemIds.all { it.matches(ITEM_PATTERN) } &&
            e.attempts in 0..maxAttempts && e.createdAtEpochSeconds > 0 &&
            e.updatedAtEpochSeconds >= e.createdAtEpochSeconds &&
            e.nextAttemptAtEpochSeconds >= e.createdAtEpochSeconds &&
            (e.lastErrorCode == null || e.lastErrorCode.matches(ERROR_PATTERN))

    companion object {
        const val DEFAULT_CAPACITY = 2048
        const val MAX_CAPACITY = 16_384
        const val DEFAULT_MAX_ITEMS = 64
        const val MAX_ITEMS_HARD_LIMIT = 256
        const val DEFAULT_MAX_ATTEMPTS = 8
        const val MAX_ATTEMPTS_HARD_LIMIT = 32
        const val MAX_RETRY_DELAY_SECONDS = 7L * 24 * 60 * 60
        private const val MAX_BATCH_INDEX = 1_000_000
        private val ID_PATTERN = Regex("[A-Za-z0-9_.:-]{8,120}")
        private val DEVICE_PATTERN = Regex("[A-Za-z0-9._-]{8,80}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
        private val ITEM_PATTERN = Regex("[A-Za-z0-9_.:-]{1,128}")
        private val ERROR_PATTERN = Regex("[A-Z][A-Z0-9_]{1,63}")
    }
}
