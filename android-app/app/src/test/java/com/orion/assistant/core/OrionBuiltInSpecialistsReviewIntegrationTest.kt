package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionBuiltInSpecialistsReviewIntegrationTest {
    @Test
    fun conversationSpecialistUsesTheBoundedReviewCycleWhenConfigured() {
        val responses = ArrayDeque(
            listOf(
                OrionModelResult("Brouillon initial.", "local-qwen"),
                OrionModelResult("APPROVED\nRéponse suffisamment claire.", "local-qwen")
            )
        )
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? =
                responses.removeFirstOrNull()
        }
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider,
            reviewCycleFactory = { knowledge ->
                OrionModelGatewayReviewCycleFactory.create(gateway, knowledge, maxAttempts = 1)
            }
        )
        val result = OrionMasterAgent(specialists).execute(
            "Explique ORION",
            OrionAgentPlan(
                listOf(OrionAgentTask("answer", OrionBuiltInSpecialists.CONVERSATION, "Explique ORION"))
            )
        )

        assertTrue(result.success)
        assertEquals("Brouillon initial.", result.taskResults.getValue("answer").content)
        assertTrue(responses.isEmpty())
    }

    @Test
    fun conversationSpecialistDoesNotPublishUnapprovedDraftWhenReviewIsConfigured() {
        val responses = ArrayDeque(
            listOf(
                OrionModelResult("Brouillon à vérifier.", "local-qwen"),
                OrionModelResult("REVISE\nPrécise les limites.", "local-qwen")
            )
        )
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? =
                responses.removeFirstOrNull()
        }
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider,
            reviewCycleFactory = { knowledge ->
                OrionModelGatewayReviewCycleFactory.create(gateway, knowledge, maxAttempts = 1)
            }
        )
        val result = OrionMasterAgent(specialists).execute(
            "Explique ORION",
            OrionAgentPlan(
                listOf(OrionAgentTask("answer", OrionBuiltInSpecialists.CONVERSATION, "Explique ORION"))
            )
        )

        assertFalse(result.success)
        assertEquals(OrionAgentTaskState.FAILED, result.taskResults.getValue("answer").state)
        assertEquals("agent_execution_failed", result.taskResults.getValue("answer").errorCode)
    }
}
