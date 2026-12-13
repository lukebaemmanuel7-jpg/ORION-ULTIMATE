package com.orion.assistant.core

/**
 * Real adapters over the providers already used by ORION CORE.
 * They do not create external services: availability and errors come from the
 * injected model, memory and search providers.
 */
object OrionBuiltInSpecialists {
    const val CONVERSATION = "conversation"
    const val MEMORY = "memory"
    const val RESEARCH = "research"
    const val PEDAGOGY = "pedagogy"
    const val WATCHTOWER = "watchtower"

    fun create(
        modelGateway: OrionModelGateway,
        memoryRepository: OrionMemoryRepository,
        searchProvider: OrionSearchProvider,
        retrievalLimit: Int = 5,
        reviewCycleFactory: ((List<OrionKnowledgeItem>) -> OrionBoundedReviewCycle)? = null,
        watchStore: OrionWatchStore = InMemoryOrionWatchStore()
    ): Map<String, OrionSpecialistAgent> {
        require(retrievalLimit > 0)

        val memoryAgent = OrionSpecialistAgent { context ->
            val hits = memoryRepository.search(context.task.instruction, retrievalLimit)
                .filter { it.title.isNotBlank() && it.content.isNotBlank() }
            val output = if (hits.isEmpty()) {
                "Aucun élément correspondant trouvé dans la mémoire ORION."
            } else {
                hits.joinToString("\n\n") { hit ->
                    buildString {
                        append(hit.title)
                        append("\n")
                        append(hit.content)
                        hit.source?.let { append("\nSource : ").append(it) }
                    }
                }
            }
            OrionAgentTaskOutcome(true, output, artifacts = hits)
        }

        val researchAgent = OrionSpecialistAgent { context ->
            val hits = searchProvider.search(context.task.instruction, retrievalLimit)
                .filter { it.title.isNotBlank() && it.content.isNotBlank() }
            val output = if (hits.isEmpty()) {
                "Aucun résultat Web exploitable n'a été retourné par les fournisseurs connectés."
            } else {
                hits.joinToString("\n\n") { hit ->
                    buildString {
                        append(hit.title)
                        append("\n")
                        append(hit.content)
                        hit.source?.let { append("\nSource : ").append(it) }
                    }
                }
            }
            OrionAgentTaskOutcome(true, output, artifacts = hits)
        }

        val conversationAgent = OrionSpecialistAgent { context ->
            val dependencyKnowledge = context.dependencyResults.values.flatMapIndexed { index, result ->
                if (result.artifacts.isNotEmpty()) {
                    result.artifacts
                } else {
                    listOf(
                        OrionKnowledgeItem(
                            title = "Résultat de tâche dépendante ${index + 1}",
                            content = result.content
                        )
                    )
                }
            }
            val reviewCycle = reviewCycleFactory?.invoke(dependencyKnowledge)
            if (reviewCycle != null) {
                val reviewed = reviewCycle.run(context.task.instruction)
                val approvedDraft = reviewed.finalDraft
                if (reviewed.status == OrionReviewStatus.APPROVED && !approvedDraft.isNullOrBlank()) {
                    OrionAgentTaskOutcome(true, approvedDraft.trim())
                } else {
                    OrionAgentTaskOutcome(
                        success = false,
                        content = "",
                        retryable = false
                    )
                }
            } else {
                val result = modelGateway.generate(
                    OrionModelRequest(
                        userMessage = context.task.instruction,
                        conversation = emptyList(),
                        memories = emptyList(),
                        knowledge = dependencyKnowledge
                    )
                )
                if (result == null || result.answer.isBlank()) {
                    OrionAgentTaskOutcome(
                        success = false,
                        content = "",
                        retryable = false
                    )
                } else {
                    OrionAgentTaskOutcome(true, result.answer.trim())
                }
            }
        }


        val pedagogyAgent = OrionSpecialistAgent { context ->
            val sourceKnowledge = context.dependencyResults.values.flatMap { it.artifacts }
                .filter { it.title.isNotBlank() && it.content.isNotBlank() }
                .take(12)
            val revisionCards = OrionPedagogyEngine().createFlashcards(sourceKnowledge)
            val prompt = buildString {
                append("Agis comme le tuteur pédagogique THOTH/SOPHIA d'ORION. ")
                append("Explique avec rigueur, progressivement et dans la langue de la demande. ")
                append("Commence par les prérequis, explique les étapes, donne un exemple résolu, ")
                append("puis propose un exercice d'application avec sa correction séparée. ")
                append("Signale les incertitudes et n'invente aucune source. ")
                append("Demande pédagogique : ").append(context.task.instruction)
                if (sourceKnowledge.isNotEmpty()) {
                    append("\n\nDOCUMENTS ET CONNAISSANCES DISPONIBLES :")
                    sourceKnowledge.forEachIndexed { index, item ->
                        append("\n[").append(index + 1).append("] ")
                            .append(item.title.take(160)).append("\n")
                            .append(item.content.take(2_000))
                        item.source?.let { append("\nSource : ").append(it.take(500)) }
                    }
                    append("\nUtilise ces documents sans leur attribuer des affirmations absentes.")
                    if (revisionCards.isNotEmpty()) {
                        append("\n\nQUESTIONS DE RÉVISION À UTILISER :")
                        revisionCards.forEach { card -> append("\n- ").append(card.question) }
                    }
                }
            }
            val reviewCycle = reviewCycleFactory?.invoke(sourceKnowledge)
            if (reviewCycle != null) {
                val reviewed = reviewCycle.run(prompt)
                val draft = reviewed.finalDraft
                if (reviewed.status == OrionReviewStatus.APPROVED && !draft.isNullOrBlank()) {
                    OrionAgentTaskOutcome(true, draft.trim(), artifacts = sourceKnowledge)
                } else {
                    OrionAgentTaskOutcome(false, "", retryable = false)
                }
            } else {
                val result = modelGateway.generate(
                    OrionModelRequest(
                        userMessage = prompt,
                        conversation = emptyList(),
                        memories = emptyList(),
                        knowledge = sourceKnowledge
                    )
                )
                if (result == null || result.answer.isBlank()) {
                    OrionAgentTaskOutcome(false, "", retryable = false)
                } else {
                    OrionAgentTaskOutcome(true, result.answer.trim(), artifacts = sourceKnowledge)
                }
            }
        }

        val watchtowerAgent = OrionSpecialistAgent { context ->
            val discovered = runCatching {
                searchProvider.search(context.task.instruction, retrievalLimit)
            }.getOrElse { emptyList() }
            val engine = OrionWatchtowerEngine(watchStore)
            val registered = discovered.mapNotNull { item ->
                val source = item.source ?: return@mapNotNull null
                runCatching {
                    val watch = engine.addWatch(
                        url = source,
                        topic = item.title.ifBlank { context.task.instruction }
                    )
                    OrionKnowledgeItem(
                        title = "Veille enregistrée : ${watch.topic}",
                        content = "La source est inscrite dans la liste de veille. Fréquence prévue : ${watch.intervalMillis / 60_000} minutes. La récupération périodique dépend du planificateur et du fournisseur réseau de l'application hôte.",
                        source = watch.url
                    )
                }.getOrNull()
            }
            if (registered.isEmpty()) {
                OrionAgentTaskOutcome(
                    success = false,
                    content = "Aucune source HTTPS publique exploitable n'a pu être inscrite. Aucun suivi automatique n'est activé.",
                    retryable = false
                )
            } else {
                OrionAgentTaskOutcome(
                    success = true,
                    content = "Sources inscrites dans la liste de veille : ${registered.size}. Le moteur compare les instantanés lorsqu'un fournisseur hôte les transmet.",
                    artifacts = registered
                )
            }
        }

        return mapOf(
            CONVERSATION to conversationAgent,
            MEMORY to memoryAgent,
            RESEARCH to researchAgent,
            PEDAGOGY to pedagogyAgent,
            WATCHTOWER to watchtowerAgent
        )
    }
}
