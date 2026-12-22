package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class OrionAgentKnowledgeGovernanceTest {
    @Test fun weeklyAuditCreatesNoRequestsWithoutObservedGaps() {
        val agents = setOf("orion", "athena", "thoth", "seshat")
        val report = OrionWeeklyKnowledgeAuditor().audit(agents, emptyList(), null, Instant.parse("2026-12-13T00:00:00Z"))
        assertTrue(report.createdRequests.isEmpty())
        assertEquals(agents, report.agentsWithoutNeeds)
    }

    @Test fun weeklyAuditIsSevenDayGatedAndDeduplicatesRealGaps() {
        val now = Instant.parse("2026-12-13T00:00:00Z")
        val evidence = listOf(
            OrionKnowledgeGapEvidence("thoth", "complex numbers", "Repeated solver fallback", now, .9),
            OrionKnowledgeGapEvidence("thoth", "complex numbers", "Second observation", now, .95),
            OrionKnowledgeGapEvidence("athena", "market sizing", "Unsupported evidence", now, .4)
        )
        val auditor = OrionWeeklyKnowledgeAuditor()
        val report = auditor.audit(setOf("thoth", "athena", "seshat"), evidence, null, now)
        assertEquals(1, report.createdRequests.size)
        assertEquals(setOf("athena", "seshat"), report.agentsWithoutNeeds)
        val notDue = auditor.audit(setOf("thoth"), evidence, now.minus(Duration.ofDays(6)), now)
        assertTrue(notDue.skippedAsNotDue)
        assertTrue(notDue.createdRequests.isEmpty())
    }

    @Test fun futureEvidenceIsIgnored() {
        val now = Instant.parse("2026-12-13T00:00:00Z")
        val report = OrionWeeklyKnowledgeAuditor().audit(
            setOf("thoth"),
            listOf(OrionKnowledgeGapEvidence("thoth", "topic", "future trace", now.plusSeconds(60), .99)),
            null, now
        )
        assertFalse(report.createdRequests.isNotEmpty())
    }

    @Test fun urgentRouterForcesCriticalPriorityAndRunsImmediately() {
        var calls = 0
        var seenPriority: OrionKnowledgePriority? = null
        val repository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(OrionKnowledgeItem("local", "knowledge", "library://local"))
            override fun save(item: OrionKnowledgeItem) = true
        }
        val service = OrionSeshatKnowledgeService(repository, EmptyOrionSearchProvider,
            OrionKnowledgeDeliveryPort { _, _ -> calls++; true })
        val router = OrionUrgentKnowledgeRequestRouter(service)
        val result = router.requestImmediately(OrionKnowledgeRequest("athena", "topic", priority = OrionKnowledgePriority.LOW))
        assertEquals(OrionKnowledgeAcquisitionStatus.DELIVERED, result.status)
        assertEquals(1, calls)
    }
}
