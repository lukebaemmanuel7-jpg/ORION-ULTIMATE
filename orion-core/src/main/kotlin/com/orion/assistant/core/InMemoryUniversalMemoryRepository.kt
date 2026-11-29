package com.orion.assistant.core

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Reference adapter for deterministic tests and ephemeral sessions.
 * Production adapters must provide durable storage and encryption at rest.
 */
class InMemoryUniversalMemoryRepository : UniversalMemoryRepository {
    private val lock = ReentrantReadWriteLock()
    private val records = linkedMapOf<String, MemoryRecord>()

    override fun upsert(record: MemoryRecord): Boolean = lock.write {
        val existingId = records[record.id]
        if (existingId != null && existingId.domain != record.domain) return@write false
        val collision = records.values.firstOrNull {
            it.domain == record.domain && it.fingerprint == record.fingerprint && it.id != record.id
        }
        if (collision != null) return@write false
        records[record.id] = record
        true
    }

    override fun get(id: String): MemoryRecord? = lock.read { records[id] }

    override fun findByFingerprint(domain: MemoryDomain, fingerprint: String): MemoryRecord? =
        lock.read { records.values.firstOrNull { it.domain == domain && it.fingerprint == fingerprint } }

    override fun search(request: MemorySearchRequest): List<MemoryRecord> = lock.read {
        records.values.asSequence()
            .filter { it.domain in request.domains }
            .sortedWith(compareByDescending<MemoryRecord> { it.updatedAtEpochMillis }.thenBy { it.id })
            .take(request.limit.coerceIn(1, 10_000))
            .toList()
    }

    override fun delete(id: String): Boolean = lock.write { records.remove(id) != null }

    override fun deleteDomain(domain: MemoryDomain): Int = lock.write {
        val ids = records.values.filter { it.domain == domain }.map { it.id }
        ids.forEach(records::remove)
        ids.size
    }

    override fun count(domain: MemoryDomain?): Long = lock.read {
        if (domain == null) records.size.toLong() else records.values.count { it.domain == domain }.toLong()
    }
}
