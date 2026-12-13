package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionModelGatewayReviewCycleFactoryTest {
    @Test
    fun routesDraftAndCritiqueThroughTheConfiguredModelGateway() {
        val responses = ArrayDeque(
            listOf(
                OrionModelResult("Voici un premier brouillon.", "local-qwen"),
                OrionModelResult("REVISE\nAjoute une limite explicite.", "local-qwen"),
                OrionModelResult("Voici une version corrigée avec une limite.", "local-qwen"),
                OrionModelResult("APPROVED\nLa réponse est claire et prudente.", "local-qwen")
            )
        )
        val requests = mutableListOf<OrionModelRequest>()
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                requests += request
                return responses.removeFirstOrNull()
            }
        }

        val result = OrionModelGatewayReviewCycleFactory.create(
            modelGateway = gateway,
            knowledge = listOf(OrionKnowledgeItem("Source", "Contenu", "https://example.org")),
            maxAttempts = 2
        ).run("Explique le fonctionnement")

        assertEquals(OrionReviewStatus.APPROVED, result.status)
        assertEquals(2, result.attempts.size)
        assertTrue(result.finalDraft!!.contains("version corrigée"))
        assertEquals(4, requests.size)
        assertTrue(requests.all { it.knowledge.single().source == "https://example.org" })
    }

    @Test
    fun ambiguousCriticVerdictFailsClosedAndStopsAtTheAttemptLimit() {
        val responses = ArrayDeque(
            listOf(
                OrionModelResult("Brouillon.", "local-qwen"),
                OrionModelResult("Cela semble plutôt bon.", "local-qwen")
            )
        )
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? =
                responses.removeFirstOrNull()
        }

        val result = OrionModelGatewayReviewCycleFactory.create(
            modelGateway = gateway,
            maxAttempts = 1
        ).run("Réponds prudemment")

        assertEquals(OrionReviewStatus.REVISION_LIMIT_REACHED, result.status)
        assertEquals(1, result.attempts.size)
        assertTrue(!result.approved)
    }
}
