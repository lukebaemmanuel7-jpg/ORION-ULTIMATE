package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OrionLearningEngineTest {
    private val now = 1_800_000_000_000L
    private val candidate = OrionLearningCandidate(
        "Réseaux mobiles", "Résumé documenté sur les réseaux mobiles.",
        "https://example.org/article", "provider-a", 0.9, now - 1_000
    )
    private val evidence = ResearchEvidenceAssessment(
        ResearchEvidenceLevel.MULTIPLE_DOMAINS, 2, 2, 4,
        ResearchFreshness.CURRENT_ENOUGH, now - 2_000, emptyList()
    )

    @Test fun requiresSelectionOrExplicitAutoSave() {
        var saves = 0
        val engine = OrionLearningEngine(OrionLearningSink { saves++; true })
        val result = engine.acquire(candidate, evidence, false, false, now)
        assertEquals(OrionLearningStatus.REVIEW_REQUIRED, result.status)
        assertNotNull(result.record)
        assertEquals(0, saves)
    }

    @Test fun savesOnlyWithConsentAndKeepsProvenanceAndFingerprint() {
        var stored: OrionLearningRecord? = null
        val engine = OrionLearningEngine(OrionLearningSink { stored = it; true })
        val result = engine.acquire(candidate, evidence, true, false, now)
        assertEquals(OrionLearningStatus.STORED, result.status)
        assertEquals("https://example.org/article", stored?.canonicalSourceUrl)
        assertEquals(OrionLearningConfidence.STRONG, stored?.confidence)
        assertEquals(64, stored?.contentFingerprint?.length)
    }

    @Test fun rejectsUnsafeSourceAndInvalidEvidence() {
        val engine = OrionLearningEngine(OrionLearningSink { true })
        val unsafe = engine.acquire(candidate.copy(sourceUrl = "http://127.0.0.1/private"), evidence, true, false, now)
        assertEquals(OrionLearningStatus.REJECTED, unsafe.status)
        assertNull(unsafe.record)
        val invalidEvidence = engine.acquire(candidate, evidence.copy(resultCount = 0), true, false, now)
        assertEquals(OrionLearningStatus.REJECTED, invalidEvidence.status)
    }

    @Test fun reportsStorageFailureWithoutClaimingSuccess() {
        val engine = OrionLearningEngine(OrionLearningSink { false })
        val result = engine.acquire(candidate, evidence, false, true, now)
        assertEquals(OrionLearningStatus.STORAGE_FAILED, result.status)
    }
}
