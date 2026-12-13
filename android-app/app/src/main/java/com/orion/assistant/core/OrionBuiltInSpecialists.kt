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

    fun create(
        modelGateway: OrionModelGateway,
        memoryRepository: OrionMemoryRepository,
        searchProvider: OrionSearchProvider,
        retrievalLimit: Int = 5,
        reviewCycleFactory: ((List<OrionKnowledgeItem>) -> OrionBoundedReviewCycle)? = null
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
            val hasMemoryDependency = context.dependencyResults.values.any { it.agentId == MEMORY }
            val hasResearchDependency = context.dependencyResults.values.any { it.agentId == RESEARCH }
            val collaborativeKnowledge = mutableListOf<OrionKnowledgeItem>()

            if (!hasMemoryDependency && requiresMemoryContext(context.task.instruction)) {
                val assistance = context.communication?.request(
                    MEMORY,
                    context.task.instruction,
                    OrionAgentMessagePriority.HIGH
                )
                if (assistance?.success == true) {
                    collaborativeKnowledge += assistance.artifacts.ifEmpty {
                        listOf(OrionKnowledgeItem("Retour de MNEMOSYNE", assistance.content))
                    }
                }
            }

            if (!hasResearchDependency && requiresExternalResearch(context.task.instruction)) {
                val assistance = context.communication?.request(
                    RESEARCH,
                    context.task.instruction,
                    OrionAgentMessagePriority.HIGH
                )
                if (assistance?.success == true) {
                    collaborativeKnowledge += assistance.artifacts.ifEmpty {
                        listOf(OrionKnowledgeItem("Retour de recherche", assistance.content))
                    }
                }
            }

            val completeKnowledge = dependencyKnowledge + collaborativeKnowledge
            val reviewCycle = reviewCycleFactory?.invoke(completeKnowledge)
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
                        knowledge = completeKnowledge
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

        return mapOf(
            CONVERSATION to conversationAgent,
            MEMORY to memoryAgent,
            RESEARCH to researchAgent
        )
    }

    private val RESEARCH_REQUIRED_INTENT = listOf(
        "recherche sur le web", "sur internet", "en ligne", "source récente",
        "sources récentes", "actualité", "actualités", "compare les sources"
    )

    private val MEMORY_REQUIRED_INTENT = listOf(
        "souviens", "rappelle-moi", "mémoire", "historique", "ce que je t'ai dit",
        "mes préférences", "ce que tu sais de moi"
    )

    private fun requiresExternalResearch(instruction: String): Boolean {
        val normalized = instruction.lowercase()
        return RESEARCH_REQUIRED_INTENT.any(normalized::contains)
    }

    private fun requiresMemoryContext(instruction: String): Boolean {
        val normalized = instruction.lowercase()
        return MEMORY_REQUIRED_INTENT.any(normalized::contains)
    }
}
