package com.orion.assistant.core

/**
 * Exposes the learning engine through the same CORE capability gate as other
 * tools. The engine remains deterministic and clearly labels lexical scoring
 * as indicative; it never delegates grading to an unverified model.
 */
object OrionPedagogyCapabilities {
    const val CREATE_DECK_ID = "learning.create_deck"
    const val ASSESS_ANSWER_ID = "learning.assess_answer"
    const val PROGRESS_ID = "learning.progress"

    fun register(
        registry: OrionCapabilityRegistry,
        engine: OrionPedagogyEngine,
        knowledgeRepository: OrionKnowledgeRepository,
        progressRepository: OrionLearningProgressRepository,
        retrievalLimit: Int = 40
    ): Map<String, Boolean> {
        require(retrievalLimit in 1..200)
        return linkedMapOf(
            CREATE_DECK_ID to registry.register(
                OrionCapabilityDescriptor(
                    id = CREATE_DECK_ID,
                    title = "Créer un paquet de révision depuis les connaissances ORION",
                    requiredPermissions = setOf(
                        OrionCapabilityPermission.READ_MEMORY,
                        OrionCapabilityPermission.WRITE_MEMORY
                    )
                )
            ) { args ->
                val query = args["query"]?.trim().orEmpty()
                require(query.isNotEmpty() && query.length <= 500) { "Sujet de révision invalide." }
                val items = knowledgeRepository.search(query, retrievalLimit)
                val cards = engine.createFlashcards(items)
                require(cards.isNotEmpty()) { "Aucune connaissance sourcée exploitable pour ce sujet." }
                progressRepository.upsertDeck(cards)
                mapOf(
                    "created" to cards.size.toString(),
                    "source_backed" to "true",
                    "assessment_type" to "indicative_lexical"
                )
            },
            ASSESS_ANSWER_ID to registry.register(
                OrionCapabilityDescriptor(
                    id = ASSESS_ANSWER_ID,
                    title = "Évaluer une réponse de révision",
                    requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY, OrionCapabilityPermission.WRITE_MEMORY)
                )
            ) { args ->
                val cardId = args["card_id"]?.trim().orEmpty()
                val answer = args["answer"] ?: throw IllegalArgumentException("Réponse absente.")
                require(cardId.isNotEmpty() && cardId.length <= 120) { "Identifiant de fiche invalide." }
                val card = progressRepository.loadDeck().firstOrNull { it.id == cardId }
                    ?: throw IllegalArgumentException("Fiche de révision introuvable.")
                val assessment = engine.assessAnswer(card, answer)
                progressRepository.saveAssessment(cardId, assessment)
                mapOf(
                    "score_percent" to assessment.scorePercent.toString(),
                    "matched_concepts" to assessment.matchedConcepts.joinToString(", "),
                    "missing_concepts" to assessment.missingConcepts.joinToString(", "),
                    "feedback" to assessment.feedback,
                    "grading" to "indicative_not_expert"
                )
            },
            PROGRESS_ID to registry.register(
                OrionCapabilityDescriptor(
                    id = PROGRESS_ID,
                    title = "Consulter la progression des révisions",
                    requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY)
                )
            ) {
                val progress = engine.progress(
                    progressRepository.loadDeck(),
                    progressRepository.loadAssessments()
                )
                mapOf(
                    "total_cards" to progress.totalCards.toString(),
                    "attempted_cards" to progress.attemptedCards.toString(),
                    "mastered_cards" to progress.masteredCards.toString()
                )
            }
        )
    }
}
