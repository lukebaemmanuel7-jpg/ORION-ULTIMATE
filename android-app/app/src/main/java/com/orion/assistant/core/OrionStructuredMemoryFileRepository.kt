package com.orion.assistant.core

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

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
        memory.restore(journal.readLines(Charsets.UTF_8).mapNotNull(::decodeFact))
    }

    private fun append(fact: OrionMemoryFact) {
        val parent = journal.parentFile ?: error("Memory journal has no parent.")
        require(parent.mkdirs() || parent.isDirectory) { "Cannot create memory DATA directory." }
        val fields = listOf(
            fact.id, fact.subject, fact.predicate, fact.value, fact.content,
            fact.source, fact.createdAtMillis.toString(), fact.confidence.toString(),
            fact.tags.sorted().joinToString("\u001f")
        )
        journal.appendText(fields.joinToString("\t", transform = ::encode) + "\n", Charsets.UTF_8)
        java.io.FileOutputStream(journal, true).use { it.fd.sync() }
    }

    private fun decodeFact(line: String): OrionMemoryFact? = runCatching {
        val fields = line.split('\t')
        require(fields.size == 9)
        OrionMemoryFact(
            id = decode(fields[0]), subject = decode(fields[1]), predicate = decode(fields[2]),
            value = decode(fields[3]), content = decode(fields[4]), source = decode(fields[5]),
            createdAtMillis = decode(fields[6]).toLong(), confidence = decode(fields[7]).toDouble(),
            tags = decode(fields[8]).split('\u001f').filter(String::isNotBlank).toSet()
        )
    }.getOrNull()

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
}
