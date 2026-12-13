package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionMasterAgentCollaborationTest {
    @Test
    fun specialistCanRequestAndReceiveHelpFromAnotherRegisteredSpecialist() {
        var receivedRequest = ""
        val master = OrionMasterAgent(
            mapOf(
                "athena" to OrionSpecialistAgent { context ->
                    val help = context.communication?.request(
                        targetAgentId = "seshat",
                        instruction = "Trouve les références pertinentes."
                    )
                    OrionAgentTaskOutcome(
                        success = help?.success == true,
                        content = "Analyse ATHENA + ${help?.content.orEmpty()}"
                    )
                },
                "seshat" to OrionSpecialistAgent { context ->
                    receivedRequest = context.task.instruction
                    OrionAgentTaskOutcome(true, "Références vérifiées par SESHAT.")
                }
            )
        )

        val result = master.execute(
            "Préparer une analyse",
            OrionAgentPlan(listOf(OrionAgentTask("analysis", "athena", "Analyser le sujet")))
        )

        assertTrue(result.success)
        assertEquals("Trouve les références pertinentes.", receivedRequest)
        assertEquals(
            "Analyse ATHENA + Références vérifiées par SESHAT.",
            result.taskResults.getValue("analysis").content
        )
    }

    @Test
    fun collaborationRouteRejectsCircularPeerRequests() {
        var reverseRequestError: String? = null
        val master = OrionMasterAgent(
            mapOf(
                "athena" to OrionSpecialistAgent { context ->
                    val help = context.communication?.request("seshat", "Vérifie ce point.")
                    OrionAgentTaskOutcome(help?.success == true, help?.content.orEmpty())
                },
                "seshat" to OrionSpecialistAgent { context ->
                    val circular = context.communication?.request("athena", "Renvoie-moi le même travail.")
                    reverseRequestError = circular?.errorCode
                    OrionAgentTaskOutcome(true, "Vérification indépendante terminée.")
                }
            )
        )

        val result = master.execute(
            "Éviter les échanges circulaires",
            OrionAgentPlan(listOf(OrionAgentTask("review", "athena", "Demander une vérification")))
        )

        assertTrue(result.success)
        assertEquals("collaboration_invalid_route", reverseRequestError)
        assertEquals(
            "Vérification indépendante terminée.",
            result.taskResults.getValue("review").content
        )
    }

    @Test
    fun builtInConversationAgentRequestsMemoryAndResearchPeersWhenExplicitlyNeeded() {
        var memoryCalls = 0
        var searchCalls = 0
        var modelRequest: OrionModelRequest? = null
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    modelRequest = request
                    return OrionModelResult("Synthèse collaborative.", "test")
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    memoryCalls++
                    return listOf(OrionKnowledgeItem("Préférences", "Préférence retrouvée."))
                }
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    searchCalls++
                    return listOf(
                        OrionKnowledgeItem("Source récente", "Information vérifiée.", "https://example.org")
                    )
                }
            }
        )
        val master = OrionMasterAgent(specialists)

        val result = master.execute(
            "Rappelle-moi mes préférences et recherche sur le web des sources récentes.",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask(
                        "synthesize",
                        OrionBuiltInSpecialists.CONVERSATION,
                        "Rappelle-moi mes préférences et recherche sur le web des sources récentes."
                    )
                )
            )
        )

        assertTrue(result.success)
        assertEquals(1, memoryCalls)
        assertEquals(1, searchCalls)
        assertEquals(2, modelRequest?.knowledge?.size)
        assertTrue(modelRequest?.knowledge?.any { it.title == "Préférences" } == true)
        assertTrue(modelRequest?.knowledge?.any { it.title == "Source récente" } == true)
    }

    @Test
    fun ordinaryConversationDoesNotCreateUnneededPeerRequests() {
        var memoryCalls = 0
        var searchCalls = 0
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? =
                    OrionModelResult("Explication générale.", "test")
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    memoryCalls++
                    return emptyList()
                }
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    searchCalls++
                    return emptyList()
                }
            }
        )
        val result = OrionMasterAgent(specialists).execute(
            "Explique simplement la gravité.",
            OrionAgentPlan(
                listOf(OrionAgentTask("answer", OrionBuiltInSpecialists.CONVERSATION, "Explique simplement la gravité."))
            )
        )

        assertTrue(result.success)
        assertEquals(0, memoryCalls)
        assertEquals(0, searchCalls)
    }

    @Test
    fun specialistCanExecuteNormallyWithoutRequestingPeerHelp() {
        val master = OrionMasterAgent(
            mapOf("athena" to OrionSpecialistAgent { context ->
                OrionAgentTaskOutcome(true, "Réponse locale.")
            })
        )
        val result = master.execute(
            "Mission simple",
            OrionAgentPlan(listOf(OrionAgentTask("simple", "athena", "Répondre")))
        )
        assertTrue(result.success)
    }
}
