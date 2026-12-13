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
    @Test
    fun argusReviewsEvidenceReturnedByAnUpstreamCoreSpecialist() {
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult =
                OrionModelResult("endpoint = \"http://example.invalid/api\"", "local-qwen")
        }
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val result = OrionMasterAgent(specialists).execute(
            "Audite le résultat du spécialiste.",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("source", "hephaestus", "Fournis le contenu à auditer."),
                    OrionAgentTask("audit", "argus", "Audite les preuves.", dependsOn = setOf("source"))
                )
            )
        )
        val audit = result.taskResults.getValue("audit").content
        assertTrue(result.success)
        assertTrue(audit.contains("ARGUS-CLEAR_TEXT_TRANSPORT-"))
        assertTrue(audit.contains("ligne"))
    }

    @Test
    fun hygieiaReadsTestEvidenceFromAnUpstreamCoreSpecialist() {
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult =
                OrionModelResult("Tests run: 65, Failures: 0, Errors: 0, Skipped: 0", "local-qwen")
        }
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val result = OrionMasterAgent(specialists).execute(
            "Vérifie les résultats de tests.",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("source", "hephaestus", "Fournis le résumé de tests."),
                    OrionAgentTask("qa", "hygieia", "Évalue les preuves de tests.", dependsOn = setOf("source"))
                )
            )
        )
        val report = result.taskResults.getValue("qa").content
        assertTrue(result.success)
        assertTrue(report.contains("Tests détectés : 65"))
        assertTrue(report.contains("Tests réussis détectés : 65"))
    }

}
