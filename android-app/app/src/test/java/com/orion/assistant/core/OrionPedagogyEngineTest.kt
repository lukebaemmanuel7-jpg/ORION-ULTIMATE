package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionPedagogyEngineTest {
    private val engine = OrionPedagogyEngine()

    @Test
    fun flashcardsRetainTheirKnowledgeSourcesAndSkipEmptyItems() {
        val cards = engine.createFlashcards(
            listOf(
                OrionKnowledgeItem("Loi d'Ohm", "La tension est égale au produit de la résistance par le courant.", "cours://electricite"),
                OrionKnowledgeItem("   ", "Contenu sans titre"),
                OrionKnowledgeItem("Puissance", "La puissance électrique se mesure en watts.", "cours://puissance")
            )
        )

        assertEquals(2, cards.size)
        assertEquals("cours://electricite", cards.first().source)
        assertTrue(cards.first().question.contains("Loi d'Ohm"))
    }

    @Test
    fun assessmentIdentifiesMatchedAndMissingConcepts() {
        val card = OrionFlashcard(
            id = "ohm-1",
            question = "Énonce la loi d'Ohm.",
            answer = "La tension électrique dépend de la résistance et du courant dans un conducteur."
        )

        val assessment = engine.assessAnswer(
            card,
            "La tension électrique dépend du courant."
        )

        assertTrue(assessment.scorePercent in 1..99)
        assertTrue(assessment.matchedConcepts.contains("tension"))
        assertTrue(assessment.missingConcepts.contains("resistance"))
    }

    @Test
    fun progressCountsOnlyKnownCardsAndMasteryThreshold() {
        val cards = listOf(
            OrionFlashcard("a", "Question A", "Réponse avec concepts essentiels"),
            OrionFlashcard("b", "Question B", "Autre réponse avec concepts essentiels")
        )
        val assessments = mapOf(
            "a" to OrionAnswerAssessment(90, listOf("a"), emptyList(), "Bien"),
            "b" to OrionAnswerAssessment(40, emptyList(), listOf("b"), "À revoir"),
            "unknown" to OrionAnswerAssessment(100, listOf("x"), emptyList(), "Ignoré")
        )

        val progress = engine.progress(cards, assessments)

        assertEquals(2, progress.totalCards)
        assertEquals(2, progress.attemptedCards)
        assertEquals(1, progress.masteredCards)
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedAnswerIsRejected() {
        val smallEngine = OrionPedagogyEngine(maxAnswerCharacters = 100)
        smallEngine.assessAnswer(
            OrionFlashcard("a", "Question", "Une réponse de référence suffisamment longue."),
            "x".repeat(101)
        )
    }
}
