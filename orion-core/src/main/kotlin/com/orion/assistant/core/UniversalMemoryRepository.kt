package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/** Stable logical partitions shared by Android, Termux and future data/ adapters. */
enum class MemoryDomain(val storageArea: PortableDataArea) {
    PERSONAL(PortableDataArea.MEMORY),
    KNOWLEDGE(PortableDataArea.KNOWLEDGE),
    CONVERSATION(PortableDataArea.CONVERSATIONS),
    DOCUMENT(PortableDataArea.DOCUMENTS),
    TASK(PortableDataArea.TASKS),
    SYSTEM(PortableDataArea.SECURITY)
}

data class MemoryRecord(
    val id: String,
    val domain: MemoryDomain,
    val category: String,
    val subject: String,
    val content: String,
    val source: String = "",
    val tags: Set<String> = emptySet(),
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val importance: Int = 50,
    val fingerprint: String
)

data class MemoryWriteRequest(
    val domain: MemoryDomain,
    val category: String,
    val subject: String,
    val content: String,
    val source: String = "",
    val tags: Set<String> = emptySet(),
    val importance: Int = 50,
    /** Durable retention requires per-write approval unless a separate domain auto-save setting is enabled. */
    val explicitlyRequested: Boolean = false,
    val nowEpochMillis: Long
)

data class MemorySearchRequest(
    val query: String,
    val domains: Set<MemoryDomain> = MemoryDomain.entries.toSet(),
    val limit: Int = 10
)

sealed class MemoryWriteResult {
    data class Stored(val record: MemoryRecord, val created: Boolean) : MemoryWriteResult()
    data class Rejected(val reason: String) : MemoryWriteResult()
}

interface UniversalMemoryRepository {
    fun upsert(record: MemoryRecord): Boolean
    fun get(id: String): MemoryRecord?
    fun findByFingerprint(domain: MemoryDomain, fingerprint: String): MemoryRecord?
    fun search(request: MemorySearchRequest): List<MemoryRecord>
    fun count(domain: MemoryDomain? = null): Long
    /** Deletes one exact record; implementations must never broaden this to a domain wipe. */
    fun delete(id: String): Boolean
    /** Deletes exactly one logical partition. Callers must obtain explicit user confirmation. */
    fun deleteDomain(domain: MemoryDomain): Int
}

/**
 * Coordinates all memory domains through one repository contract.
 * Adapters own persistence/encryption; this layer owns validation, consent,
 * deterministic identity and ranking so platform implementations behave alike.
 */
class UniversalMemoryCoordinator(
    private val repository: UniversalMemoryRepository,
    private val personalMemoryEnabled: () -> Boolean,
    private val conversationMemoryEnabled: () -> Boolean = { false },
    private val taskMemoryEnabled: () -> Boolean = { false },
    private val knowledgeAutoSaveEnabled: () -> Boolean = { false },
    private val documentAutoSaveEnabled: () -> Boolean = { false }
) {
    fun remember(request: MemoryWriteRequest): MemoryWriteResult {
        val subject = request.subject.trim()
        val content = request.content.trim()
        val category = request.category.trim().lowercase(Locale.ROOT)
        if (subject.isBlank() || content.isBlank()) return MemoryWriteResult.Rejected("Sujet et contenu obligatoires.")
        if (subject.length > 300 || content.length > 10_000 || request.source.length > 1_000) {
            return MemoryWriteResult.Rejected("Limite de taille dépassée.")
        }
        val normalizedTags = request.tags.map { it.trim().lowercase(Locale.ROOT) }.toSortedSet()
        if (category.isBlank() || category.length > 50 || normalizedTags.size > 32 ||
            normalizedTags.any { it.isBlank() || it.length > 48 } ||
            request.importance !in 0..100 || request.nowEpochMillis < 0L) {
            return MemoryWriteResult.Rejected("Métadonnées de mémoire invalides.")
        }

        val retentionAllowed = when (request.domain) {
            MemoryDomain.PERSONAL -> request.explicitlyRequested && personalMemoryEnabled()
            MemoryDomain.CONVERSATION -> request.explicitlyRequested && conversationMemoryEnabled()
            MemoryDomain.TASK -> request.explicitlyRequested && taskMemoryEnabled()
            MemoryDomain.KNOWLEDGE -> request.explicitlyRequested || knowledgeAutoSaveEnabled()
            MemoryDomain.DOCUMENT -> request.explicitlyRequested || documentAutoSaveEnabled()
            MemoryDomain.SYSTEM -> request.explicitlyRequested
        }
        if (!retentionAllowed) {
            return MemoryWriteResult.Rejected(
                "La conservation de cette mémoire exige une approbation explicite ou un réglage d'enregistrement dédié activé."
            )
        }

        val normalized = normalize("$category|$subject|$content")
        val fingerprint = sha256(normalized)
        val existing = repository.findByFingerprint(request.domain, fingerprint)
        if (existing != null && request.nowEpochMillis < existing.updatedAtEpochMillis) {
            return MemoryWriteResult.Rejected("Horodatage antérieur à la dernière mise à jour de cette mémoire.")
        }
        val record = MemoryRecord(
            id = existing?.id ?: sha256(request.domain.name + "|" + fingerprint).take(32),
            domain = request.domain,
            category = category,
            subject = subject,
            content = content,
            source = request.source.trim(),
            tags = normalizedTags,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: request.nowEpochMillis,
            updatedAtEpochMillis = request.nowEpochMillis,
            importance = request.importance,
            fingerprint = fingerprint
        )
        if (!repository.upsert(record)) return MemoryWriteResult.Rejected("Le dépôt de mémoire a refusé l'écriture.")
        return MemoryWriteResult.Stored(record, created = existing == null)
    }

    fun search(request: MemorySearchRequest): List<MemoryRecord> {
        val query = request.query.trim()
        if (query.isBlank() || request.limit !in 1..100 || request.domains.isEmpty()) return emptyList()
        val allowedDomains = request.domains.filterTo(mutableSetOf()) { domain ->
            when (domain) {
                MemoryDomain.PERSONAL -> personalMemoryEnabled()
                MemoryDomain.CONVERSATION -> conversationMemoryEnabled()
                MemoryDomain.TASK -> taskMemoryEnabled()
                else -> true
            }
        }
        if (allowedDomains.isEmpty()) return emptyList()
        val tokens = tokenize(query).toSet()
        if (tokens.isEmpty()) return emptyList()
        return repository.search(request.copy(domains = allowedDomains, limit = 10_000)).asSequence()
            .filter { it.domain in allowedDomains }
            .map { it to score(it, tokens) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<MemoryRecord, Int>> { it.second }
                .thenByDescending { it.first.importance }
                .thenByDescending { it.first.updatedAtEpochMillis }
                .thenBy { it.first.id })
            .take(request.limit)
            .map { it.first }
            .toList()
    }

    fun count(domain: MemoryDomain? = null): Long {
        if (domain != null) {
            val allowed = when (domain) {
                MemoryDomain.PERSONAL -> personalMemoryEnabled()
                MemoryDomain.CONVERSATION -> conversationMemoryEnabled()
                MemoryDomain.TASK -> taskMemoryEnabled()
                else -> true
            }
            return if (allowed) repository.count(domain) else 0L
        }
        val visible = MemoryDomain.entries.filter { candidate ->
            when (candidate) {
                MemoryDomain.PERSONAL -> personalMemoryEnabled()
                MemoryDomain.CONVERSATION -> conversationMemoryEnabled()
                MemoryDomain.TASK -> taskMemoryEnabled()
                else -> true
            }
        }
        return visible.sumOf { repository.count(it) }
    }

    /** Explicitly confirmed partition deletion; no cascading to other domains. */
    fun delete(id: String, explicitlyConfirmed: Boolean = false): Boolean =
        explicitlyConfirmed && repository.delete(id)

    fun deleteDomain(domain: MemoryDomain, explicitlyConfirmed: Boolean = false): Int =
        if (explicitlyConfirmed) repository.deleteDomain(domain) else 0

    private fun score(record: MemoryRecord, tokens: Set<String>): Int {
        val subject = tokenize(record.subject).toSet()
        val body = tokenize(record.content).toSet()
        val tags = tokenize(record.tags.joinToString(" ")).toSet()
        return tokens.sumOf { token ->
            (if (token in subject) 8 else 0) +
                (if (token in tags) 5 else 0) +
                (if (token in body) 2 else 0)
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ").trim()

    private fun tokenize(value: String): List<String> =
        normalize(value).split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.distinct()

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
