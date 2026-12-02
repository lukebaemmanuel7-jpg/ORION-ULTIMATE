package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

data class OrionTextEvidence(
    val text: String,
    val source: String
)

data class OrionTextConflict(
    val firstStatement: String,
    val secondStatement: String,
    val firstSource: String,
    val secondSource: String
)

/**
 * Conservative offline detector for directly comparable statements.
 *
 * It detects exact lexical propositions whose polarity is reversed by a
 * negation marker or a small explicit antonym map. It deliberately does not
 * claim to understand arbitrary paraphrases or resolve which statement is true.
 */
object OrionTextConflictDetector {
    private data class Statement(
        val original: String,
        val source: String,
        val signature: String,
        val polarity: Int
    )

    private val negations = setOf("pas", "jamais", "aucun", "aucune", "sans")
    private val ignored = setOf(
        "le", "la", "les", "un", "une", "des", "du", "de", "d", "est", "sont",
        "etre", "et", "a", "au", "aux", "en", "dans", "sur", "pour", "par",
        "avec", "ne", "n", "pas", "jamais", "aucun", "aucune", "sans"
    )
    private val opposites = mapOf(
        "inactif" to ("actif" to -1),
        "inactive" to ("active" to -1),
        "desactive" to ("active" to -1),
        "desactivee" to ("activee" to -1),
        "interdit" to ("autorise" to -1),
        "interdite" to ("autorisee" to -1),
        "impossible" to ("possible" to -1),
        "faux" to ("vrai" to -1),
        "fausse" to ("vraie" to -1),
        "ferme" to ("ouvert" to -1),
        "fermee" to ("ouverte" to -1),
        "indisponible" to ("disponible" to -1),
        "deconnecte" to ("connecte" to -1),
        "deconnectee" to ("connectee" to -1),
        "desactive" to ("active" to -1)
    )

    fun detect(evidence: List<OrionTextEvidence>, limit: Int = 3): List<OrionTextConflict> {
        require(limit > 0)
        val seen = linkedMapOf<String, Statement>()
        val conflicts = mutableListOf<OrionTextConflict>()
        evidence.take(24).forEach { item ->
            item.text.split(Regex("(?<=[.!?;])\\s+|[\\r\\n]+"))
                .take(40)
                .forEach { raw ->
                    val statement = parse(raw, item.source) ?: return@forEach
                    val previous = seen[statement.signature]
                    if (previous == null) {
                        seen[statement.signature] = statement
                    } else if (previous.polarity != statement.polarity &&
                        previous.original != statement.original
                    ) {
                        val pairKey = listOf(previous.original, statement.original).sorted().joinToString("|")
                        if (conflicts.none {
                                listOf(it.firstStatement, it.secondStatement).sorted().joinToString("|") == pairKey
                            }
                        ) {
                            conflicts += OrionTextConflict(
                                firstStatement = previous.original,
                                secondStatement = statement.original,
                                firstSource = previous.source,
                                secondSource = statement.source
                            )
                            if (conflicts.size >= limit) return conflicts
                        }
                    }
                }
        }
        return conflicts
    }

    private fun parse(raw: String, source: String): Statement? {
        val original = raw.trim().take(500)
        if (original.isBlank()) return null
        val normalized = Normalizer.normalize(original.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        val tokens = Regex("[\\p{L}\\p{N}]+").findAll(normalized).map { it.value }.toList()
        if (tokens.size < 3) return null
        var polarity = if (tokens.any { it in negations }) -1 else 1
        val canonical = tokens.mapNotNull { token ->
            val opposite = opposites[token]
            when {
                opposite != null -> {
                    polarity *= opposite.second
                    opposite.first
                }
                token in ignored -> null
                else -> token
            }
        }
        if (canonical.size < 2) return null
        return Statement(original, source.take(160), canonical.joinToString(" "), polarity)
    }
}
