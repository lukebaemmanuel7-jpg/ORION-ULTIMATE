package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionKnowledgeGapAuditTest {
    @Test
    fun emptyEvidenceCreatesNoArtificialRequests() {
        val store = InMemoryOrionKnowledgeGapStore()
        val created = OrionWeeklyKnowledgeAuditor(store).audit(
            agentIds = setOf("thoth", "sophia", "seshat"),
            nowMillis = 10_000_000L
        )

        assertTrue(created.isEmpty())
        assertTrue(store.listRequests().isEmpty())
    }

    @Test
    fun oneMissionIsInsufficientButRepeatedIndependentGapsCreateOneRequest() {
        val store = InMemoryOrionKnowledgeGapStore()
        val auditor = OrionWeeklyKnowledgeAuditor(store)
        val now = 10_000_000L
        val signal = OrionKnowledgeGapSignal(
            query = "Équations différentielles",
            domain = "mathematics",
            reason = "Le solveur ne couvre pas cette méthode."
        )
        store.record("thoth", "mission-1", signal, now - 2_000L)

        assertTrue(auditor.audit(setOf("thoth"), now).isEmpty())

        store.record("thoth", "mission-2", signal.copy(query = "equations differentielles"), now - 1_000L)
        val created = auditor.audit(setOf("thoth"), now)

        assertEquals(1, created.size)
        assertEquals("thoth", created.single().agentId)
        assertEquals(setOf("mission-1", "mission-2"), created.single().missionIds)
        assertEquals(OrionKnowledgePriority.NORMAL, created.single().priority)
        assertTrue(auditor.audit(setOf("thoth"), now + 1_000L).isEmpty())
    }

    @Test
    fun blockingRepeatedGapGetsHigherPriorityAndRequestsStayAgentSpecific() {
        val store = InMemoryOrionKnowledgeGapStore()
        val now = 20_000_000L
        val thothGap = OrionKnowledgeGapSignal(
            "Stoichiométrie avancée",
            "chemistry",
            "Une méthode requise manque.",
            blocking = true
        )
        val sophiaGap = OrionKnowledgeGapSignal(
            "Pédagogie différenciée",
            "education",
            "Aucune méthode adaptée n'est disponible."
        )
        listOf("mission-a", "mission-b").forEach {
            store.record("thoth", it, thothGap, now - 1_000L)
            store.record("sophia", it, sophiaGap, now - 1_000L)
        }

        val created = OrionWeeklyKnowledgeAuditor(store).audit(setOf("thoth", "sophia"), now)

        assertEquals(2, created.size)
        assertEquals(
            OrionKnowledgePriority.HIGH,
            created.single { it.agentId == "thoth" }.priority
        )
        assertEquals(
            setOf("thoth", "sophia"),
            created.map { it.agentId }.toSet()
        )
    }

    @Test
    fun existingAgentInboxKnowledgePreventsRedundantWeeklyRequest() {
        val store = InMemoryOrionKnowledgeGapStore()
        val now = 25_000_000L
        val signal = OrionKnowledgeGapSignal("Loi de Faraday", "physics", "Besoin observé deux fois.")
        store.record("thoth", "mission-1", signal, now - 1_000L)
        store.record("thoth", "mission-2", signal, now)

        val created = OrionWeeklyKnowledgeAuditor(
            store,
            knowledgeAlreadyInInbox = { agentId, query ->
                agentId == "thoth" && query.contains("Faraday")
            }
        ).audit(setOf("thoth"), now)

        assertTrue(created.isEmpty())
        assertTrue(store.pendingRequests().isEmpty())
    }

    @Test
    fun repeatedEvidenceUpgradesToBlockingWithoutCreatingDuplicates() {
        val store = InMemoryOrionKnowledgeGapStore()
        val normal = OrionKnowledgeGapSignal(
            "Équation de Schrödinger",
            "physics",
            "Une explication manque."
        )
        store.record("thoth", "mission-1", normal, 100L)
        store.record(
            "thoth",
            "mission-1",
            normal.copy(reason = "Le calcul est maintenant bloqué.", blocking = true),
            200L
        )

        val evidence = store.evidenceSince(0L)
        assertEquals(1, evidence.size)
        assertTrue(evidence.single().signal.blocking)
        assertTrue(evidence.single().signal.reason.contains("bloqué"))
        assertEquals(200L, evidence.single().observedAtMillis)
    }

    @Test
    fun evidenceOutsideWeeklyWindowIsIgnored() {
        val store = InMemoryOrionKnowledgeGapStore()
        val now = 30L * 24 * 60 * 60 * 1_000L
        val signal = OrionKnowledgeGapSignal("Analyse de Fourier", "mathematics", "Méthode absente.")
        store.record("thoth", "mission-1", signal, now - 9L * 24 * 60 * 60 * 1_000L)
        store.record("thoth", "mission-2", signal, now - 8L * 24 * 60 * 60 * 1_000L)

        assertTrue(OrionWeeklyKnowledgeAuditor(store).audit(setOf("thoth"), now).isEmpty())
    }

    @Test
    fun urgentRequestsForSameAgentAndNeedMergeAcrossMissions() {
        val store = InMemoryOrionKnowledgeGapStore()
        val first = OrionKnowledgeGapRequestRecord(
            requestId = "a".repeat(64),
            agentId = "thoth",
            query = "Équations différentielles",
            domain = "mathematics",
            need = "Méthode indisponible.",
            priority = OrionKnowledgePriority.HIGH,
            missionIds = setOf("mission-1"),
            createdAtMillis = 100L
        )
        val second = first.copy(
            requestId = "b".repeat(64),
            query = "equations differentielles",
            need = "Résolution numérique requise.",
            priority = OrionKnowledgePriority.CRITICAL,
            missionIds = setOf("mission-2"),
            createdAtMillis = 200L
        )

        store.saveRequest(first)
        store.saveRequest(second)

        val pending = store.pendingRequests()
        assertEquals(1, pending.size)
        assertEquals(OrionKnowledgePriority.CRITICAL, pending.single().priority)
        assertEquals(setOf("mission-1", "mission-2"), pending.single().missionIds)
        assertTrue(pending.single().need.contains("Résolution numérique requise."))
    }

    @Test
    fun requestQueueCanBeMarkedFulfilled() {
        val store = InMemoryOrionKnowledgeGapStore()
        val now = 40_000_000L
        val signal = OrionKnowledgeGapSignal("Thermodynamique", "physics", "Besoin récurrent.")
        store.record("thoth", "m1", signal, now)
        store.record("thoth", "m2", signal, now)
        val request = OrionWeeklyKnowledgeAuditor(store).audit(setOf("thoth"), now).single()

        assertEquals(1, store.pendingRequests().size)
        assertTrue(store.markFulfilled(request.requestId))
        assertTrue(store.pendingRequests().isEmpty())
        assertEquals(OrionKnowledgeGapRequestStatus.FULFILLED, store.listRequests().single().status)
    }
}
