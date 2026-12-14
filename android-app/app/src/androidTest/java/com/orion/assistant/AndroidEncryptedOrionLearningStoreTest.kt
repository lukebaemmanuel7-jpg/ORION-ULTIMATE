package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionAnswerAssessment
import com.orion.assistant.core.OrionFlashcard
import com.orion.assistant.core.OrionPedagogyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionLearningStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun replacingDeckAtomicallyClearsOldAssessmentsEvenWhenCardIdsRepeat() {
        val file = File(context.cacheDir, "orion-learning-atomic/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val store = AndroidEncryptedOrionLearningStore(AndroidEncryptedOrionPreferences(file))
            store.saveDeck(listOf(OrionFlashcard("source-card-1", "Question initiale", "Réponse initiale")))
            store.saveAssessment(
                "source-card-1",
                OrionAnswerAssessment(100, listOf("réponse"), emptyList(), "Maîtrisé.")
            )

            store.saveDeck(listOf(OrionFlashcard("source-card-1", "Nouvelle question", "Nouvelle réponse")))

            assertTrue(store.loadAssessments().isEmpty())
            assertEquals("Nouvelle question", store.loadDeck().single().question)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun upsertingSOPHIACardsPreservesExistingAssessments() {
        val file = File(context.cacheDir, "orion-learning-upsert/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val store = AndroidEncryptedOrionLearningStore(AndroidEncryptedOrionPreferences(file))
            val first = OrionFlashcard("card-a", "Question A", "Réponse A", "source://a")
            val second = OrionFlashcard("card-b", "Question B", "Réponse B", "source://b")
            store.saveDeck(listOf(first))
            store.saveAssessment(
                first.id,
                OrionAnswerAssessment(90, listOf("réponse"), emptyList(), "Maîtrisé.")
            )

            store.upsertDeck(listOf(second))

            assertEquals(listOf(first, second), store.loadDeck())
            assertEquals(90, store.loadAssessments().getValue(first.id).scorePercent)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun revisionDeckAndAssessmentsSurviveRecreationEncrypted() {
        val file = File(context.cacheDir, "orion-learning-test/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val first = AndroidEncryptedOrionLearningStore(AndroidEncryptedOrionPreferences(file))
            val cards = listOf(
                OrionFlashcard("ohm-1", "Énonce la loi d'Ohm.", "La tension dépend de la résistance et du courant.", "cours://ohm"),
                OrionFlashcard("power-1", "Unité de puissance ?", "Le watt est l'unité SI de puissance.")
            )
            first.saveDeck(cards)
            first.saveAssessment(
                "ohm-1",
                OrionAnswerAssessment(80, listOf("tension", "resistance"), listOf("courant"), "Bonne réponse.")
            )

            val reloaded = AndroidEncryptedOrionLearningStore(AndroidEncryptedOrionPreferences(file))
            assertEquals(cards, reloaded.loadDeck())
            assertEquals(80, reloaded.loadAssessments().getValue("ohm-1").scorePercent)
            assertEquals(2, reloaded.progress(OrionPedagogyEngine()).totalCards)
            assertTrue(!String(file.readBytes(), Charsets.UTF_8).contains("ohm-1"))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}
