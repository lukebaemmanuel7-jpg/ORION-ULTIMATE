package com.orion.assistant.core

import java.io.File

/** Durable structured-memory adapter backed by an append-only ORION DATA journal. */
class OrionStructuredMemoryFileRepository(
    private val journal: File,
    private val clockMillis: () -> Long = System::currentTimeMillis
) : OrionMemoryRepository {
    private val memory = OrionIntelligentMemory(clockMillis = clockMillis)
    private val lock = Any()

    init { synchronized(lock) { reload() } }

    fun remember(
        subject: String, predicate: String, value: String, content: String,
        source: String, confidence: Double = 0.8, tags: Set<String> = emptySet()
    ): OrionMemoryWriteResult = synchronized(lock) {
        val before = memory.snapshot()
        val result = memory.remember(subject, predicate, value, content, source, confidence, tags)
        if (result.relation != OrionMemoryRelation.DUPLICATE) {
            try {
                append(result.storedFact)
            } catch (failure: Exception) {
                // Never leave an in-memory fact marked as saved when DATA append failed.
                memory.restore(before)
                throw failure
            }
        }
        result
    }

    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
        synchronized(lock) {
            memory.search(query, limit).map { hit ->
                OrionKnowledgeItem(
                    title = "${hit.fact.subject} — ${hit.fact.predicate}",
                    content = hit.fact.content,
                    source = hit.fact.source
                )
            }
        }

    fun conflicts(): List<Pair<OrionMemoryFact, OrionMemoryFact>> =
        synchronized(lock) { memory.conflicts() }

    fun snapshot(): List<OrionMemoryFact> = synchronized(lock) { memory.snapshot() }

    private fun reload() {
        if (!journal.isFile) return
        // Decode the complete journal before replacing in-memory state. Corruption
        // fails closed instead of silently dropping records during a later rewrite.
        val restored = OrionMemoryJournalCodec.decode(journal.readText(Charsets.UTF_8))
        memory.restore(restored)
    }

    private fun append(fact: OrionMemoryFact) {
        val parent = journal.parentFile ?: error("Memory journal has no parent.")
        require(parent.mkdirs() || parent.isDirectory) { "Cannot create memory DATA directory." }
        val record = OrionMemoryJournalCodec.encode(listOf(fact))
        journal.appendText(record + "\n", Charsets.UTF_8)
        java.io.FileOutputStream(journal, true).use { it.fd.sync() }
    }
}
