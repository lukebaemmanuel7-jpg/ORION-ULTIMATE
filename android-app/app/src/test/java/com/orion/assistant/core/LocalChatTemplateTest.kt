package com.orion.assistant.core

import com.orion.assistant.OrionAiClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalChatTemplateTest {
    @Test
    fun keepsLatestQuestionAndFrenchSystemInstructions() {
        val prompt = LocalChatTemplate.build(
            listOf(
                OrionAiClient.Turn("user", "Ancienne question"),
                OrionAiClient.Turn("assistant", "Ancienne réponse"),
                OrionAiClient.Turn("user", "Explique la photosynthèse en français")
            )
        )

        assertTrue(prompt.contains("Explique la photosynthèse en français"))
        assertTrue(prompt.contains("Réponds en français"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun includesRelevantMemoryAndRetrievedDocumentContext() {
        val prompt = LocalChatTemplate.build(
            listOf(OrionAiClient.Turn("user", "Que dit mon document ?")),
            memories = listOf("Préférence de réponse : français"),
            retrievedContext = "[Source : cours.md]\nLa photosynthèse utilise la lumière."
        )

        assertTrue(prompt.contains("Préférence de réponse : français"))
        assertTrue(prompt.contains("cours.md"))
        assertTrue(prompt.contains("La photosynthèse utilise la lumière."))
    }

    @Test
    fun boundsPromptAndPreservesLatestQuestionWhenHistoryIsLarge() {
        val longHistory = listOf(
            OrionAiClient.Turn("user", "x".repeat(8000)),
            OrionAiClient.Turn("assistant", "y".repeat(8000)),
            OrionAiClient.Turn("user", "QUESTION FINALE À CONSERVER")
        )

        val prompt = LocalChatTemplate.build(longHistory)

        assertTrue(prompt.length <= 1_000)
        assertTrue(prompt.contains("QUESTION FINALE À CONSERVER"))
        assertFalse(prompt.contains("x".repeat(100)))
    }
}
