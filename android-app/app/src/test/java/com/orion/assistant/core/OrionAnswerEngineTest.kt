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
