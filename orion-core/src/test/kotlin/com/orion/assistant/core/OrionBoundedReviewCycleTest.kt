package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionBoundedReviewCycleTest {
    @Test
    fun approvesAfterRevisionAndPassesFeedbackToNextDraft() {
        val receivedFeedback = mutableListOf<String>()
        val cycle = OrionBoundedReviewCycle(
            generator = OrionDraftGenerator { _, previous, feedback, attempt ->
                receivedFeedback += feedback
                if (attempt == 1) "premier brouillon" else "version corrigée de ${previous}"
            },
            critic = OrionDraftCritic { _, _, attempt ->
                OrionReviewAssessment(approved = attempt == 2, feedback = "Précise la source")
            }
        )

        val result = cycle.run("Prépare une synthèse")

        assertEquals(OrionReviewStatus.APPROVED, result.status)
        assertEquals(2, result.attempts.size)
        assertTrue(result.finalDraft!!.contains("version corrigée"))
        assertEquals("", receivedFeedback[0])
        assertEquals("Précise la source", receivedFeedback[1])
    }

    @Test
    fun stopsAtConfiguredAttemptLimitWithoutKeywordHeuristics() {
        var generated = 0
        val cycle = OrionBoundedReviewCycle(
            generator = OrionDraftGenerator { _, _, _, _ -> "draft-${++generated}" },
            critic = OrionDraftCritic { _, _, _ ->
                OrionReviewAssessment(approved = false, feedback = "Pas encore satisfaisant")
            },
            maxAttempts = 2
        )

        val result = cycle.run("Analyse")

        assertEquals(OrionReviewStatus.REVISION_LIMIT_REACHED, result.status)
        assertEquals(2, generated)
        assertEquals(2, result.attempts.size)
        assertFalse(result.approved)
        assertEquals("draft-2", result.finalDraft)
    }

    @Test
    fun rejectsInvalidInputBeforeCallingProviders() {
        var calls = 0
        val cycle = OrionBoundedReviewCycle(
            generator = OrionDraftGenerator { _, _, _, _ -> calls++; "draft" },
            critic = OrionDraftCritic { _, _, _ -> calls++; OrionReviewAssessment(true, "") }
        )

        val result = cycle.run("   ")

        assertEquals(OrionReviewStatus.INVALID_INPUT, result.status)
        assertNull(result.finalDraft)
        assertEquals(0, calls)
    }

    @Test
    fun reportsGenerationAndReviewFailuresExplicitly() {
        val generationFailure = OrionBoundedReviewCycle(
            generator = OrionDraftGenerator { _, _, _, _ -> error("provider offline") },
            critic = OrionDraftCritic { _, _, _ -> OrionReviewAssessment(true, "") }
        ).run("Tâche")

        val reviewFailure = OrionBoundedReviewCycle(
            generator = OrionDraftGenerator { _, _, _, _ -> "draft" },
            critic = OrionDraftCritic { _, _, _ -> error("critic offline") }
        ).run("Tâche")

        assertEquals(OrionReviewStatus.GENERATION_FAILED, generationFailure.status)
        assertEquals("draft_generation_failed", generationFailure.errorCode)
        assertEquals(OrionReviewStatus.REVIEW_FAILED, reviewFailure.status)
        assertEquals("draft_review_failed", reviewFailure.errorCode)
    }

    @Test
    fun boundsDraftAndFeedbackSizes() {
        val result = OrionBoundedReviewCycle(
            generator = OrionDraftGenerator { _, _, _, _ -> "x".repeat(20) },
            critic = OrionDraftCritic { _, _, _ -> OrionReviewAssessment(false, "y".repeat(20)) },
            maxDraftCharacters = 10,
            maxFeedbackCharacters = 5
        ).run("Tâche")

        assertEquals(OrionReviewStatus.GENERATION_FAILED, result.status)
        assertEquals("invalid_draft", result.errorCode)
    }
}
