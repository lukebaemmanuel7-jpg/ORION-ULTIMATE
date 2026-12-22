package com.orion.assistant.core

import java.text.Normalizer
import java.security.MessageDigest

/** Lightweight, deterministic learning utilities. Progress persistence is supplied by the caller. */
data class OrionFlashcard(
    val id: String,
    val question: String,
    val answer: String,
    val source: String? = null
)

data class OrionAnswerAssessment(
    val scorePercent: Int,
    val matchedConcepts: List<String>,
    val missingConcepts: List<String>,
    val feedback: String
)

data class OrionLearningProgress(
    val totalCards: Int,
    val attemptedCards: Int,
    val masteredCards: Int
)

/** Persistence port for revision cards and indicative assessments. */
interface OrionLearningProgressRepository {
    fun upsertDeck(cards: List<OrionFlashcard>)
    fun saveAssessment(cardId: String, assessment: OrionAnswerAssessment)
    fun loadDeck(): List<OrionFlashcard>
    fun loadAssessments(): Map<String, OrionAnswerAssessment>
}

class OrionPedagogyEngine(
    private val maxCards: Int = 40,
    private val maxAnswerCharacters: Int = 4_000,
    private val masteryThresholdPercent: Int = 75
) {
    init {
        require(maxCards in 1..200)
        require(maxAnswerCharacters in 100..16_384)
        require(masteryThresholdPercent in 50..100)
    }

    /**
     * Turns existing, source-backed knowledge into revision cards.
     * It does not invent missing answers or claim that generated cards are verified.
     */
    fun createFlashcards(items: List<OrionKnowledgeItem>): List<OrionFlashcard> =
        items.asSequence()
            .filter { it.title.isNotBlank() && it.content.isNotBlank() }
            .take(maxCards)
            .map { item ->
                OrionFlashcard(
                    id = "source-card-" + stableId(item),
                    question = "Explique le point essentiel : ${item.title.trim()}",
                    answer = item.content.trim().take(maxAnswerCharacters),
                    source = item.source
                )
            }
            .toList()

    /**
     * An indicative lexical assessment, not a substitute for expert grading.
     * Required concepts are extracted from the reference answer; no score is
     * returned when the reference is too short to assess meaningfully.
     */
    fun assessAnswer(card: OrionFlashcard, answer: String): OrionAnswerAssessment {
        require(card.answer.isNotBlank()) { "La réponse de référence est vide." }
        require(answer.length <= maxAnswerCharacters) { "Réponse trop longue." }
        val concepts = concepts(card.answer)
        if (concepts.isEmpty()) {
            return OrionAnswerAssessment(
                0, emptyList(), emptyList(),
                "Réponse de référence trop courte : correction automatique indisponible."
            )
        }
        val candidate = normalize(answer)
        val matched = concepts.filter { concept -> candidate.contains(concept) }
        val missing = concepts - matched.toSet()
        val score = (matched.size * 100 / concepts.size).coerceIn(0, 100)
        val feedback = when {
            score >= masteryThresholdPercent -> "Bonne maîtrise des notions essentielles. Vérifie aussi les détails et les sources."
            score >= 40 -> "Réponse partiellement correcte. Revois les notions manquantes."
            else -> "Les notions essentielles ne sont pas encore suffisamment présentes. Reprends la fiche puis réessaie."
        }
        return OrionAnswerAssessment(score, matched, missing, feedback)
    }

    fun progress(
        cards: List<OrionFlashcard>,
        assessments: Map<String, OrionAnswerAssessment>
    ): OrionLearningProgress {
        val validIds = cards.map { it.id }.toSet()
        val relevant = assessments.filterKeys { it in validIds }.values
        return OrionLearningProgress(
            totalCards = cards.size,
            attemptedCards = relevant.size,
            masteredCards = relevant.count { it.scorePercent >= masteryThresholdPercent }
        )
    }

    private fun stableId(item: OrionKnowledgeItem): String {
        val identity = "${item.source.orEmpty()}|${item.title.trim()}|${item.content.trim()}"
        return MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .take(16)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun concepts(reference: String): List<String> =
        normalize(reference).split(' ')
            .filter { it.length >= 4 && it !in STOP_WORDS }
            .distinct()
            .take(24)

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private companion object {
        val STOP_WORDS = setOf(
            "avec", "dans", "pour", "plus", "moins", "cette", "cela", "leur",
            "leurs", "elle", "elles", "nous", "vous", "sont", "etre", "avoir",
            "comme", "mais", "donc", "ainsi", "entre", "tout", "tous", "toute",
            "toutes", "the", "and", "that", "this", "from", "with", "into",
            "when", "where", "which", "what", "your", "have", "been"
        )
    }
}
