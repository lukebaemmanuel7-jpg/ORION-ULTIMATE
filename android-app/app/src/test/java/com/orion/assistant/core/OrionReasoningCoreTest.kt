package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionReasoningCoreTest {
    @Test
    fun recognizesComparisonAndExplanationIntents() {
        assertEquals(
            OrionReasoningCore.Intent.COMPARISON,
            OrionReasoningCore.plan("Compare les planètes telluriques et gazeuses").intent
        )
        assertEquals(
            OrionReasoningCore.Intent.EXPLANATION,
            OrionReasoningCore.plan("Explique le fonctionnement du moteur").intent
        )
    }

    @Test
    fun detectsPersonalQuestionsForLocalOnlyHandling() {
        assertEquals(
            OrionReasoningCore.Intent.PERSONAL,
            OrionReasoningCore.plan("Que sais-tu de moi ?").intent
        )
    }

    @Test
    fun ranksEvidenceByCoverageAndTitleRelevance() {
        val score = OrionReasoningCore.score(
            listOf("planete", "orbite"),
            "Une planète suit une orbite elliptique autour de son étoile.",
            "Mécanique céleste"
        )
        assertTrue(score >= 8)
    }

    @Test
    fun extractsRelevantSentencesFromLongPassage() {
        val text = "Les océans couvrent une grande partie de la surface terrestre et influencent le climat mondial. " +
            "Une planète peut suivre une orbite elliptique autour de son étoile selon les lois de la gravitation. " +
            "Les forêts abritent de nombreuses espèces et participent aux cycles naturels."
        val excerpt = OrionReasoningCore.selectEvidence(text, listOf("planete", "orbite"), maxChars = 150)
        assertTrue(excerpt.contains("orbite elliptique"))
        assertTrue(excerpt.length <= 150)
    }
}
