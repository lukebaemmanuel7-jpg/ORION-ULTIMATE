package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAnswerEngineTest {
    @Test
    fun broadPersonalQuestionUsesRecentLocalMemoriesAndNeverWeb() {
        val answer = OrionAnswerEngine().answer(
            question = "Que sais-tu de moi ?",
            memories = listOf(
                "L'utilisateur étudie l'électronique.",
                "L'utilisateur développe le projet ORION."
            ),
            passages = emptyList(),
            internetAvailable = true
        )

        assertEquals(2, answer.usedLocal)
        assertEquals(0, answer.usedWeb)
        assertTrue(answer.text.contains("électronique"))
        assertTrue(answer.text.contains("ORION"))
    }

    @Test
    fun personalQuestionWithNoMatchingMemoryDoesNotLeakToWeb() {
        val answer = OrionAnswerEngine().answer(
            question = "Que sais-tu de mes animaux préférés ?",
            memories = emptyList(),
            passages = emptyList(),
            internetAvailable = true
        )

        assertEquals(0, answer.usedLocal)
        assertEquals(0, answer.usedWeb)
        assertTrue(answer.text.contains("mémoire locale"))
    }
}

    @Test
    fun basicFaqAnswersApiDefinitionFromLocalKnowledge() {
        val faq = LocalKnowledgeBase.Passage(
            source = "orion_questions_reponses_base_fr.md",
            text = "Q : Qu'est-ce qu'une API ? R : Une API est une interface définissant comment un logiciel peut demander des services ou échanger des données avec un autre logiciel.",
            tokens = emptyList()
        )
        val answer = OrionAnswerEngine().answer(
            question = "C'est quoi une API ?",
            memories = emptyList(),
            passages = listOf(faq),
            internetAvailable = false
        )

        assertEquals(1, answer.usedLocal)
        assertEquals(0, answer.usedWeb)
        assertTrue(answer.text.contains("interface définissant"))
        assertTrue(answer.text.contains("orion_questions_reponses_base_fr.md"))
        assertTrue(!answer.text.contains("Q : Qu'est-ce qu'une API"))
    }

    @Test
    fun basicFaqAnswersEverydayPercentageQuestionFromLocalKnowledge() {
        val faq = LocalKnowledgeBase.Passage(
            source = "orion_questions_reponses_base_fr.md",
            text = "Q : Comment calculer un pourcentage d'une quantité ? R : Multiplier la quantité par le pourcentage, puis diviser par 100. Exemple : 20 % de 50 = 10.",
            tokens = emptyList()
        )
        val answer = OrionAnswerEngine().answer(
            question = "Comment calculer un pourcentage ?",
            memories = emptyList(),
            passages = listOf(faq),
            internetAvailable = false
        )

        assertEquals(1, answer.usedLocal)
        assertEquals(0, answer.usedWeb)
        assertTrue(answer.text.contains("diviser par 100"))
    }

