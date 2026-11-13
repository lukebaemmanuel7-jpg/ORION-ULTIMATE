package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionReasoningCoreTest {
    @Test
    fun recognizesComparisonAndExplanationIntents() {
        assertEquals(OrionReasoningCore.Intent.COMPARISON, OrionReasoningCore.plan("Compare les planètes telluriques et gazeuses").intent)
        assertEquals(OrionReasoningCore.Intent.EXPLANATION, OrionReasoningCore.plan("Explique le fonctionnement du moteur").intent)
    }

    @Test
    fun detectsPersonalQuestionsForLocalOnlyHandling() {
        assertEquals(OrionReasoningCore.Intent.PERSONAL, OrionReasoningCore.plan("Que sais-tu de moi ?").intent)
        assertEquals(OrionReasoningCore.Intent.PERSONAL, OrionReasoningCore.plan("Parle-moi de mes souvenirs").intent)
    }

    @Test
    fun broadPersonalRecallDoesNotKeepConversationalVerbsAsTopics() {
        val plan = OrionReasoningCore.plan("Que sais-tu de moi ?")
        assertEquals(OrionReasoningCore.Intent.PERSONAL, plan.intent)
        assertTrue(plan.terms.isEmpty())
    }

    @Test
    fun removesFrenchGrammarWordsFromSearchTerms() {
        val terms = OrionReasoningCore.plan("Comment fonctionne le moteur dans la voiture ?").terms
        assertTrue(terms.contains("moteur"))
        assertTrue(terms.contains("voiture"))
        assertFalse(terms.contains("dans"))
        assertFalse(terms.contains("comment"))
        assertFalse(terms.contains("la"))
    }

    @Test
    fun recognizesShortTechnicalTermsInFrenchQuestions() {
        assertTrue(OrionReasoningCore.plan("Qu'est-ce que l'IA ?").terms.contains("ia"))
        assertTrue(OrionReasoningCore.plan("Comment fonctionne une adresse IP ?").terms.contains("ip"))
        val wifiTerms = OrionReasoningCore.plan("Pourquoi le Wi-Fi ne fonctionne pas ?").terms
        assertTrue(wifiTerms.contains("wi"))
        assertTrue(wifiTerms.contains("fi"))
    }

    @Test
    fun recognizesStepByStepRequestsWithNaturalFrenchWording() {
        assertEquals(OrionReasoningCore.Intent.STEPS, OrionReasoningCore.plan("Quelles sont les étapes pour installer ORION ?").intent)
    }


    @Test
    fun recognizesTroubleshootingRecommendationPlanningAndCalculationIntents() {
        assertEquals(OrionReasoningCore.Intent.TROUBLESHOOTING, OrionReasoningCore.plan("Mon téléphone ne fonctionne pas, comment le réparer ?").intent)
        assertEquals(OrionReasoningCore.Intent.RECOMMENDATION, OrionReasoningCore.plan("Quelle application me recommandes-tu ?").intent)
        assertEquals(OrionReasoningCore.Intent.PLANNING, OrionReasoningCore.plan("Planifie mes tâches de la semaine").intent)
        assertEquals(OrionReasoningCore.Intent.CALCULATION, OrionReasoningCore.plan("Calcule 15 pourcentage de 240").intent)
    }

    @Test
    fun recognizesNaturalRepairAndPlanningPhrases() {
        assertEquals(OrionReasoningCore.Intent.TROUBLESHOOTING, OrionReasoningCore.plan("Comment réparer mon téléphone ?").intent)
        assertEquals(OrionReasoningCore.Intent.TROUBLESHOOTING, OrionReasoningCore.plan("Aide-moi à résoudre ce problème").intent)
        assertEquals(OrionReasoningCore.Intent.PLANNING, OrionReasoningCore.plan("Fais un programme pour mes révisions").intent)
    }

    @Test
    fun practicalIntentsAreMarkedForStructuredAnswers() {
        listOf(
            "Mon ordinateur ne démarre pas",
            "Quel outil me conseilles-tu ?",
            "Organise mon programme",
            "Calcule 20 pourcentage de 50"
        ).forEach { question ->
            assertTrue(OrionReasoningCore.plan(question).needsStructuredAnswer)
        }
    }


    @Test
    fun treatsPastedBehaviorChartersAsInstructionsNotDiagnostics() {
        assertEquals(
            OrionReasoningCore.Intent.FACTUAL,
            OrionReasoningCore.plan(
                "À partir de maintenant, ne transforme pas mes messages en diagnostics. " +
                    "Ne produis aucun diagnostic sauf lorsque je te le demande explicitement. " +
                    "Réponds naturellement et comprends d'abord mon intention."
            ).intent
        )
        assertEquals(
            OrionReasoningCore.Intent.FACTUAL,
            OrionReasoningCore.plan(
                "Les diagnostics ne doivent être présentés que lorsque je les demande. " +
                    "Ne me présente pas systématiquement des rapports sur les erreurs et problèmes."
            ).intent
        )
    }

    @Test
    fun ranksInflectedFrenchEvidenceAndRelevantTitles() {
        val score = OrionReasoningCore.score(
            listOf("planete", "orbite"),
            "Les planètes suivent des orbites elliptiques autour de leur étoile.",
            "Mécanique céleste"
        )
        assertTrue(score >= 6)
    }

    @Test
    fun matchesFrenchInflectionsWithoutBroadPrefixCollisions() {
        assertTrue(OrionReasoningCore.score(listOf("planete"), "Les planètes sont étudiées.") >= 2)
        assertTrue(OrionReasoningCore.score(listOf("orbite"), "Les orbites sont elliptiques.") >= 2)
        assertEquals(0, OrionReasoningCore.score(listOf("organisation"), "Le système organique est complexe."))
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