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
    const val THOTH = "thoth"
    const val SESHAT = "seshat"

    fun create(
        modelGateway: OrionModelGateway,
        memoryRepository: OrionMemoryRepository,
        searchProvider: OrionSearchProvider,
        retrievalLimit: Int = 5,
        reviewCycleFactory: ((List<OrionKnowledgeItem>) -> OrionBoundedReviewCycle)? = null,
        knowledgeRepository: OrionKnowledgeRepository = EmptyOrionKnowledgeRepository,
        knowledgeDeliveryPort: OrionKnowledgeDeliveryPort = NoOpOrionKnowledgeDeliveryPort
    ): Map<String, OrionSpecialistAgent> {
        require(retrievalLimit > 0)

        val seshatService = OrionSeshatKnowledgeService(
            repository = knowledgeRepository,
            searchProvider = searchProvider,
            deliveryPort = knowledgeDeliveryPort
        )

        val seshatAgent = OrionSpecialistAgent { context ->
            val request = OrionKnowledgeRequest.decode(
                context.task.instruction,
                fallbackRequester = "orion"
            )
            val result = seshatService.acquire(request)
            val summary = when (result.status) {
                OrionKnowledgeAcquisitionStatus.DELIVERED ->
                    "Connaissances acquises et distribuées."
                OrionKnowledgeAcquisitionStatus.PARTIAL ->
                    "Connaissances acquises ; distribution partielle ou non confirmée."
                OrionKnowledgeAcquisitionStatus.NOT_FOUND ->
                    "Aucune connaissance suffisamment vérifiable n'a été trouvée."
            }
            val details = buildString {
                append(summary)
                append("\\nDomaine : ").append(request.domain)
                append("\\nRésultats : ").append(result.items.size)
                append("\\nRecherche locale : ").append(result.searchedLocal)
                append("\\nRecherche en ligne : ").append(result.searchedOnline)
                if (result.deliveredTo.isNotEmpty()) {
                    append("\\nDistribué à : ")
                    append(result.deliveredTo.entries.joinToString { it.key + " (" + it.value + ")" })
                }
                if (result.notes.isNotEmpty()) {
                    append("\\nNotes : ").append(result.notes.joinToString())
                }
            }
            OrionAgentTaskOutcome(
                success = result.items.isNotEmpty(),
                content = details,
                retryable = false,
                artifacts = result.items
            )
        }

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

        val thothAgent = OrionSpecialistAgent { context ->
            val solution = OrionThothScientificEngine.solve(context.task.instruction)
            if (solution == null) {
                OrionAgentTaskOutcome(success = false, content = "", retryable = false)
            } else {
                val explanation = buildString {
                    append(solution.answer)
                    append("\\n\\nFormule : ").append(solution.formula)
                    append("\\nDémonstration :")
                    solution.steps.forEachIndexed { index, step ->
                        append("\\n").append(index + 1).append(". ").append(step)
                    }
                }
                OrionAgentTaskOutcome(
                    success = true,
                    content = explanation,
                    artifacts = listOf(
                        OrionKnowledgeItem(
                            title = "Résultat THOTH — ${solution.domain}",
                            content = explanation,
                            source = "orion://thoth/${solution.domain}"
                        )
                    )
                )
            }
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

        return mapOf(
            CONVERSATION to conversationAgent,
            MEMORY to memoryAgent,
            RESEARCH to researchAgent,
            THOTH to thothAgent,
            SESHAT to seshatAgent
        )
    }
}
