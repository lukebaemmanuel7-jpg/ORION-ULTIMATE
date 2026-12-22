package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionInitiativeSuggestionEngineTest {
    private val engine = OrionInitiativeSuggestionEngine()

    @Test fun simpleGreetingDoesNotReceiveUnsolicitedSuggestions() {
        assertTrue(engine.suggest("Bonjour", "Bonjour.").isEmpty())
    }

    @Test fun projectRequestReceivesConcreteNextStep() {
        val suggestions = engine.suggest(
            "Aide-moi à organiser ce projet en étapes.",
            "Voici une première proposition."
        )
        assertEquals(1, suggestions.size)
        assertTrue(suggestions.first().contains("étapes suivables"))
    }

    @Test fun conflictingEvidenceIsFlaggedAsFollowUp() {
        val suggestions = engine.suggest(
            "Compare ces informations.",
            "Deux éléments divergent.",
            hasTextConflicts = true
        )
        assertTrue(suggestions.any { it.contains("contradictoires") })
    }

    @Test fun uncertainWebAnswerSuggestsVerifiableEvidence() {
        val suggestions = engine.suggest(
            "Vérifie cette information avec des sources.",
            "Je ne peux pas confirmer cette affirmation.",
            hasWebEvidence = true
        )
        assertTrue(suggestions.size <= 2)
        assertTrue(suggestions.any { it.contains("références") || it.contains("source") })
        assertTrue(suggestions.any { it.contains("vérifiable") })
    }
}
