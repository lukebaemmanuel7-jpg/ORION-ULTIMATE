package com.orion.assistant.core

/**
 * Adapts the existing ORION model gateway to the bounded review protocol.
 * All generation and critique calls therefore use the configured local-first
 * router and its existing provider/permission policy.
 *
 * Critique uses a deliberately small machine-readable first-line contract:
 * exactly APPROVED or REVISE. Any ambiguous response fails closed to REVISE.
 */
object OrionModelGatewayReviewCycleFactory {
    fun create(
        modelGateway: OrionModelGateway,
        knowledge: List<OrionKnowledgeItem> = emptyList(),
        maxAttempts: Int = 2
    ): OrionBoundedReviewCycle {
        val boundedKnowledge = knowledge
            .filter { it.title.isNotBlank() && it.content.isNotBlank() }
            .take(12)
            .map {
                it.copy(
                    title = it.title.take(160),
                    content = it.content.take(4_000),
                    source = it.source?.take(1_000)
                )
            }

        val generator = OrionDraftGenerator { task, previousDraft, feedback, attempt ->
            val prompt = buildString {
                append("Tu es le moteur de rédaction d'ORION. Réponds en français sauf demande contraire. ")
                append("Produis une réponse utile, exacte et prudente à la demande suivante.\n")
                append("Demande : ").append(task).append('\n')
                if (attempt > 1) {
                    append("Brouillon précédent :\n").append(previousDraft.orEmpty()).append('\n')
                    append("Retour du réviseur à prendre en compte :\n").append(feedback).append('\n')
                    append("Révise réellement le brouillon en tenant compte du retour.\n")
                }
                append("N'invente ni sources, ni vérifications, ni capacités.")
            }
            val result = modelGateway.generate(
                OrionModelRequest(
                    userMessage = prompt,
                    conversation = emptyList(),
                    memories = emptyList(),
                    knowledge = boundedKnowledge
                )
            ) ?: throw IllegalStateException("model_unavailable")
            result.answer.trim().takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("empty_draft")
        }

        val critic = OrionDraftCritic { task, draft, _ ->
            val prompt = buildString {
                append("Évalue la qualité du brouillon pour ORION. Vérifie pertinence, cohérence, ")
                append("prudence, exactitude apparente et respect de la demande. ")
                append("Ne prétends pas vérifier des faits sans source.\n")
                append("Demande : ").append(task).append('\n')
                append("Brouillon :\n").append(draft).append('\n')
                append("Réponds impérativement sur la première ligne par APPROVED si le brouillon ")
                append("est suffisamment bon, sinon par REVISE. Sur les lignes suivantes, ")
                append("donne un retour bref et concret. Aucun autre verdict n'est accepté.")
            }
            val result = modelGateway.generate(
                OrionModelRequest(
                    userMessage = prompt,
                    conversation = emptyList(),
                    memories = emptyList(),
                    knowledge = boundedKnowledge,
                    maxOutputCharacters = 2_000
                )
            ) ?: throw IllegalStateException("critic_unavailable")
            val lines = result.answer.trim().lines()
            val verdict = lines.firstOrNull { it.isNotBlank() }?.trim()
            val feedback = lines.dropWhile { it.isBlank() }.drop(1).joinToString("\n").trim()
            OrionReviewAssessment(
                approved = verdict == "APPROVED",
                feedback = feedback.ifBlank {
                    if (verdict == "APPROVED") "Brouillon accepté." else "Verdict de révision absent ou ambigu."
                }.take(4_096)
            )
        }

        return OrionBoundedReviewCycle(
            generator = generator,
            critic = critic,
            maxAttempts = maxAttempts
        )
    }
}
