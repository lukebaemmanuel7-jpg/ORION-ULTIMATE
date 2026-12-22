package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCoreActivityEventsTest {
    @Test
    fun corePublishesRealConversationPhasesInExecutionOrder() {
        val events = mutableListOf<OrionActivityEvent>()
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse vérifiable.", "activity-test")
            },
            onActivityEvent = { event -> events.add(event) }
        )

        val reply = core.respond("Explique brièvement ce sujet.", emptyList())

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertTrue(events.any { it.symbol == "🧠" && it.label == "Réflexion" })
        assertTrue(events.any { it.symbol == "📚" && it.label == "Consultation" })
        assertTrue(events.any { it.symbol == "✍️" && it.label == "Génération" })
        assertTrue(events.any { it.label == "Finalisation" })
        assertFalse(events.any { it.label == "Recherche" })
        assertTrue(events.indexOfFirst { it.label == "Consultation" } <
            events.indexOfFirst { it.label == "Génération" })
    }

    @Test
    fun activityObserverFailureNeverChangesCoreResult() {
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse conservée.", "activity-test")
            },
            onActivityEvent = { error("UI observer unavailable") }
        )

        val reply = core.respond("Une demande simple.", emptyList())

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertEquals("Réponse conservée.", reply.text)
    }

    @Test
    fun capabilityOperationsPublishTheirRealCoreOutcome() {
        val events = mutableListOf<OrionActivityEvent>()
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            capabilityRegistry = OrionCapabilityRegistry(),
            onActivityEvent = { event -> events.add(event) }
        )

        val result = core.executeCapability(OrionCapabilityRequest("missing.capability"))

        assertEquals(OrionCapabilityStatus.NOT_FOUND, result.status)
        assertTrue(events.any { it.symbol == "⚙️" && it.label == "Traitement" })
        assertTrue(events.any { it.symbol == "⚠️" && it.label == "Action limitée" })
        assertTrue(events.all { it.detail.length <= 160 })
    }

    @Test
    fun onlineSearchActivityIsPublishedOnlyWhenSearchIsActuallyAuthorized() {
        val events = mutableListOf<OrionActivityEvent>()
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse avec recherche.", "activity-test")
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) = listOf(
                    OrionKnowledgeItem("Source", "Information utile.", "https://example.org/source")
                )
            },
            onlineSearchAllowed = { true },
            onActivityEvent = { event -> events.add(event) }
        )

        core.respond("Recherche une information récente.", emptyList())

        assertTrue(events.any { it.symbol == "🔎" && it.label == "Recherche" })

        val deniedEvents = mutableListOf<OrionActivityEvent>()
        val deniedCore = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest) =
                    OrionModelResult("Réponse locale.", "activity-test")
            },
            searchProvider = object : OrionSearchProvider {
                override fun search(query: String, limit: Int) =
                    error("Le fournisseur ne doit pas être appelé sans autorisation.")
            },
            onlineSearchAllowed = { false },
            onActivityEvent = { event -> deniedEvents.add(event) }
        )
        deniedCore.respond("Recherche une information récente.", emptyList())
        assertFalse(deniedEvents.any { it.label == "Recherche" })
    }
}
