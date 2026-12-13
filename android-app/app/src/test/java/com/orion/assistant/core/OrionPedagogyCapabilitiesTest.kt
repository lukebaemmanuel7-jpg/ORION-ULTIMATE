package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class OrionPedagogyCapabilitiesTest {
    private class LearningStore : OrionLearningProgressRepository {
        private val cards = linkedMapOf<String, OrionFlashcard>()
        private val assessments = linkedMapOf<String, OrionAnswerAssessment>()

        override fun upsertDeck(cards: List<OrionFlashcard>) {
            cards.forEach { this.cards[it.id] = it }
        }

        override fun saveAssessment(cardId: String, assessment: OrionAnswerAssessment) {
            require(cardId in cards)
            assessments[cardId] = assessment
        }

        override fun loadDeck(): List<OrionFlashcard> = cards.values.toList()
        override fun loadAssessments(): Map<String, OrionAnswerAssessment> = assessments.toMap()
    }

    @Test
    fun createAssessAndReadProgressThroughCoreRegistry() {
        val learning = LearningStore()
        val knowledge = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem(
                    title = "Loi d'Ohm",
                    content = "La loi d'Ohm relie la tension, le courant et la résistance électrique.",
                    source = "https://example.org/ohm"
                )
            )
        }
        val registry = OrionCapabilityRegistry(
            permissionChecker = OrionCapabilityPermissionChecker { true }
        )
        val registered = OrionPedagogyCapabilities.register(
            registry, OrionPedagogyEngine(), knowledge, learning
        )
        assertTrue(registered.values.all { it })

        val created = registry.execute(
            OrionCapabilityRequest(
                OrionPedagogyCapabilities.CREATE_DECK_ID,
                mapOf("query" to "loi d'Ohm")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, created.status)
        assertEquals("true", created.data["source_backed"])
        val card = learning.loadDeck().single()

        val assessed = registry.execute(
            OrionCapabilityRequest(
                OrionPedagogyCapabilities.ASSESS_ANSWER_ID,
                mapOf(
                    "card_id" to card.id,
                    "answer" to "La loi d'Ohm relie la tension le courant et la résistance électrique."
                )
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, assessed.status)
        assertEquals("indicative_not_expert", assessed.data["grading"])

        val progress = registry.execute(
            OrionCapabilityRequest(OrionPedagogyCapabilities.PROGRESS_ID)
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, progress.status)
        assertEquals("1", progress.data["total_cards"])
        assertEquals("1", progress.data["attempted_cards"])
    }

    @Test
    fun refusesLearningOperationsWithoutPermission() {
        val registry = OrionCapabilityRegistry()
        val registered = OrionPedagogyCapabilities.register(
            registry,
            OrionPedagogyEngine(),
            object : OrionKnowledgeRepository {
                override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
            },
            LearningStore()
        )
        assertTrue(registered.values.all { it })
        val result = registry.execute(
            OrionCapabilityRequest(
                OrionPedagogyCapabilities.CREATE_DECK_ID,
                mapOf("query" to "physique")
            )
        )
        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, result.status)
        assertFalse(result.status == OrionCapabilityStatus.SUCCESS)
    }
    @Test
    fun refusesDeckCreationWhenWritePermissionIsMissing() {
        val learning = LearningStore()
        val registry = OrionCapabilityRegistry(
            permissionChecker = OrionCapabilityPermissionChecker { permission ->
                permission == OrionCapabilityPermission.READ_MEMORY
            }
        )
        val knowledge = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("Électricité", "La tension électrique se mesure en volts.", "https://example.org/electricite")
            )
        }
        OrionPedagogyCapabilities.register(registry, OrionPedagogyEngine(), knowledge, learning)

        val result = registry.execute(
            OrionCapabilityRequest(
                OrionPedagogyCapabilities.CREATE_DECK_ID,
                mapOf("query" to "électricité")
            )
        )

        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, result.status)
        assertTrue(learning.loadDeck().isEmpty())
    }

}
