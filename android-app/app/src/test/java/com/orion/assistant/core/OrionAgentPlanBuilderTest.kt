package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAgentPlanBuilderTest {
    @Test
    fun memoryAndResearchIntentArePlannedAsDependenciesOfSynthesis() {
        val plan = OrionAgentPlanBuilder.build(
            "Recherche sur Internet et rappelle-moi ce que je t'ai déjà dit sur ORION."
        )

        assertEquals(
            listOf("retrieve-memory", "research-web", "synthesize-response"),
            plan.tasks.map { it.id }
        )
        assertEquals(
            setOf("retrieve-memory", "research-web"),
            plan.tasks.last().dependsOn
        )
    }

    @Test
    fun explicitLearningRequestsRouteToPedagogySpecialist() {
        val plan = OrionAgentPlanBuilder.build(
            "Prépare-moi un cours de physique sur la loi d'Ohm avec un exercice corrigé."
        )

        assertEquals(1, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.PEDAGOGY, plan.tasks.single().agentId)
    }

    @Test
    fun explicitMonitoringRequestRoutesToWatchtower() {
        val plan = OrionAgentPlanBuilder.build(
            "Surveille les mises à jour des bourses japonaises et alerte-moi quand une date change."
        )

        assertEquals(2, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.WATCHTOWER, plan.tasks.first().agentId)
        assertEquals(setOf("register-watches"), plan.tasks.last().dependsOn)
    }

    @Test
    fun ordinaryConversationDoesNotInventRetrievalTasks() {
        val plan = OrionAgentPlanBuilder.build("Explique-moi la différence entre un fait et une opinion.")
        assertEquals(1, plan.tasks.size)
        assertEquals(OrionBuiltInSpecialists.CONVERSATION, plan.tasks.single().agentId)
        assertTrue(plan.tasks.single().dependsOn.isEmpty())
    }

    @Test
    fun coreOrchestratesUsingConnectedMemoryResearchAndModelProviders() {
        val memoryItem = OrionKnowledgeItem("Souvenir", "La mémoire ORION contient une note.", "memory://note")
        val webItem = OrionKnowledgeItem("Documentation", "Documentation publique ORION.", "https://example.org/orion")
        var modelRequest: OrionModelRequest? = null

        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    modelRequest = request
                    return OrionModelResult("Synthèse des deux sources.", "test-provider")
                }
            },
            memoryRepository = object : OrionMemoryRepository {
                override fun search(query: String, limit: Int) = listOf(memoryItem).take(limit)
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(webItem).take(limit)
            }
        )
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            masterAgent = OrionMasterAgent(specialists)
        )

        val result = core.orchestrateRequest(
            "Recherche sur Internet et rappelle-moi ce que je t'ai déjà dit sur ORION."
        )

        assertNotNull(result)
        assertTrue(result!!.success)
        assertEquals(
            listOf("retrieve-memory", "research-web", "synthesize-response"),
            result.executionOrder
        )
        assertEquals("Synthèse des deux sources.", result.taskResults["synthesize-response"]?.content)
        assertEquals(2, modelRequest?.knowledge?.size)
        assertTrue(modelRequest?.knowledge?.any { it.source == "memory://note" } == true)
        assertTrue(modelRequest?.knowledge?.any { it.source == "https://example.org/orion" } == true)
    }

    @Test
    fun coreWithoutConfiguredMasterAgentDoesNotPretendOrchestrationExists() {
        val core = OrionCore(modelGateway = UnavailableOrionModelGateway)
        assertNull(core.orchestrateRequest("Organise cette demande"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankRequestIsRejectedByPlanner() {
        OrionAgentPlanBuilder.build("   ")
    }
}
