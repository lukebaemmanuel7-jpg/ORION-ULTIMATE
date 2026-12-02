package com.orion.assistant.core

import java.text.Normalizer
import java.util.UUID
import kotlin.math.sqrt

/** Optional embedding backend. A null result deliberately falls back to lexical retrieval. */
fun interface OrionEmbeddingProvider {
    fun embed(text: String): FloatArray?
}

data class OrionMemoryFact(
    val id: String = UUID.randomUUID().toString(),
    val subject: String,
    val predicate: String,
    val value: String,
    val content: String,
    val source: String,
    val createdAtMillis: Long,
    val confidence: Double = 0.5,
    val tags: Set<String> = emptySet(),
    val embedding: FloatArray? = null
) {
    init {
        require(id.isNotBlank()) { "Memory fact identifier cannot be blank." }
        require(subject.isNotBlank() && predicate.isNotBlank() && value.isNotBlank())
        require(content.isNotBlank() && source.isNotBlank())
        require(confidence in 0.0..1.0)
        require(createdAtMillis >= 0L) { "Memory fact timestamp cannot be negative." }
    }
}

enum class OrionMemoryRelation { NEW, DUPLICATE, CONTRADICTION }

data class OrionMemoryWriteResult(
    val relation: OrionMemoryRelation,
    val storedFact: OrionMemoryFact,
    val conflictingFactIds: List<String> = emptyList()
)

data class OrionMemoryHit(val fact: OrionMemoryFact, val score: Double, val semantic: Boolean)

/**
 * Hybrid retrieval with explicit semantic-provider injection and a deterministic lexical
 * fallback. This class is storage-agnostic: the host must persist snapshots in DATA.
 */
class OrionIntelligentMemory(
    private val embeddingProvider: OrionEmbeddingProvider? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    private val facts = LinkedHashMap<String, OrionMemoryFact>()

    @Synchronized
    fun remember(
        subject: String,
        predicate: String,
        value: String,
        content: String,
        source: String,
        confidence: Double = 0.5,
        tags: Set<String> = emptySet()
    ): OrionMemoryWriteResult {
        val normalizedSubject = normalize(subject)
        val normalizedPredicate = normalize(predicate)
        val normalizedValue = normalize(value)
        val existing = facts.values.firstOrNull {
            normalize(it.subject) == normalizedSubject &&
                normalize(it.predicate) == normalizedPredicate &&
                normalize(it.value) == normalizedValue
        }
        if (existing != null) {
            return OrionMemoryWriteResult(OrionMemoryRelation.DUPLICATE, existing)
        }

        val opposites = facts.values.filter {
            normalize(it.subject) == normalizedSubject &&
                normalize(it.predicate) == normalizedPredicate &&
                isOpposite(normalize(it.value), normalizedValue)
        }
        val embedding = runCatching { embeddingProvider?.embed("$subject $predicate $value $content") }
            .getOrNull()?.takeIf { it.isNotEmpty() && it.all(Float::isFinite) }
        val fact = OrionMemoryFact(
            subject = subject.trim(), predicate = predicate.trim(), value = value.trim(),
            content = content.trim(), source = source.trim(), createdAtMillis = clockMillis(),
            confidence = confidence, tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            embedding = embedding
        )
        facts[fact.id] = fact
        return OrionMemoryWriteResult(
            if (opposites.isEmpty()) OrionMemoryRelation.NEW else OrionMemoryRelation.CONTRADICTION,
            fact, opposites.map { it.id }
        )
    }

    @Synchronized
    fun search(query: String, limit: Int = 10): List<OrionMemoryHit> {
        if (limit <= 0 || query.isBlank()) return emptyList()
        val queryEmbedding = runCatching { embeddingProvider?.embed(query) }.getOrNull()
            ?.takeIf { it.isNotEmpty() && it.all(Float::isFinite) }
        return facts.values.mapNotNull { fact ->
            val semanticScore = if (queryEmbedding != null && fact.embedding != null)
                cosine(queryEmbedding, fact.embedding) else null
            val lexicalScore = lexicalScore(query, fact)
            val score = semanticScore?.let { maxOf(0.0, it) * 0.75 + lexicalScore * 0.25 }
                ?: lexicalScore
            if (score <= 0.0) null else OrionMemoryHit(fact, score, semanticScore != null)
        }.sortedWith(compareByDescending<OrionMemoryHit> { it.score }
            .thenByDescending { it.fact.createdAtMillis }).take(limit)
    }

    @Synchronized fun conflicts(): List<Pair<OrionMemoryFact, OrionMemoryFact>> {
        val all = facts.values.toList()
        val result = mutableListOf<Pair<OrionMemoryFact, OrionMemoryFact>>()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]; val b = all[j]
            if (normalize(a.subject) == normalize(b.subject) &&
                normalize(a.predicate) == normalize(b.predicate) &&
                isOpposite(normalize(a.value), normalize(b.value))) result += a to b
        }
        return result
    }

    @Synchronized fun snapshot(): List<OrionMemoryFact> = facts.values.toList()

    @Synchronized fun restore(items: List<OrionMemoryFact>) {
        facts.clear()
        items.forEach { facts[it.id] = it }
    }

    private fun lexicalScore(query: String, fact: OrionMemoryFact): Double {
        val q = tokens(query)
        if (q.isEmpty()) return 0.0
        val title = tokens("${fact.subject} ${fact.predicate}")
        val body = tokens("${fact.value} ${fact.content} ${fact.tags.joinToString(" ")}")
        val matched = q.count { it in title || it in body }
        val titleMatches = q.count { it in title }
        return (matched.toDouble() / q.size) * 0.7 + (titleMatches.toDouble() / q.size) * 0.3
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double? {
        if (a.size != b.size) return null
        var dot = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i] }
        if (aa == 0.0 || bb == 0.0) return null
        return (dot / (sqrt(aa) * sqrt(bb))).coerceIn(-1.0, 1.0)
    }

    private fun isOpposite(a: String, b: String): Boolean {
        val negations = listOf("not ", "no ", "never ", "false ", "non ", "pas ", "jamais ", "aucun ")
        if (negations.any { a == it + b || b == it + a }) return true
        if ((a.startsWith("not ") && a.removePrefix("not ") == b) ||
            (b.startsWith("not ") && b.removePrefix("not ") == a)) return true

        // Common state pairs must be treated as contradictions even when
        // neither value is written as a grammatical negation.
        val oppositePairs = listOf(
            "enabled" to "disabled",
            "active" to "inactive",
            "on" to "off",
            "granted" to "denied",
            "allowed" to "blocked",
            "connected" to "disconnected",
            "online" to "offline",
            "present" to "absent",
            "open" to "closed",
            "true" to "false",
            "yes" to "no",
            // French state pairs used by ORION's user-facing memory.
            "actif" to "inactif",
            "active" to "inactive",
            "activee" to "inactivee",
            "active" to "desactive",
            "activee" to "desactivee",
            "connecte" to "deconnecte",
            "connectee" to "deconnectee",
            "autorise" to "interdit",
            "autorisee" to "interdite",
            "disponible" to "indisponible",
            "ouvert" to "ferme",
            "ouverte" to "fermee",
            "vrai" to "faux",
            "present" to "absent",
            "oui" to "non"
        )
        return oppositePairs.any { (left, right) ->
            (a == left && b == right) || (a == right && b == left)
        }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun tokens(value: String): Set<String> = normalize(value).split(' ')
        .filter { it.length > 1 }.toSet()
}
