package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun sourceBackedFlashcardIdsAreStableAndChangeWhenSourceContentChanges() {
        val source = OrionKnowledgeItem(
            "Électricité",
            "La tension se mesure en volts.",
            "https://science.example/electricity"
        )
        val first = engine.createFlashcards(listOf(source)).single()
        val repeated = engine.createFlashcards(listOf(source)).single()
        val revised = engine.createFlashcards(listOf(source.copy(content = "La tension se mesure en volts et se note U."))).single()

        assertEquals(first.id, repeated.id)
        assertNotEquals(first.id, revised.id)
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

    @Test
    fun connectedPedagogySpecialistUsesRetrievedSourcesAndRevisionCards() {
        val source = OrionKnowledgeItem(
            "Loi d'Ohm",
            "La tension électrique est égale au produit de la résistance par le courant.",
            "cours://electricite"
        )
        var capturedPrompt = ""
        val persistedCards = mutableListOf<OrionFlashcard>()
        val learningRepository = object : OrionLearningProgressRepository {
            override fun upsertDeck(cards: List<OrionFlashcard>) {
                persistedCards += cards
            }
            override fun saveAssessment(cardId: String, assessment: OrionAnswerAssessment) = Unit
            override fun loadDeck(): List<OrionFlashcard> = persistedCards.toList()
            override fun loadAssessments(): Map<String, OrionAnswerAssessment> = emptyMap()
        }
        val specialists = OrionBuiltInSpecialists.create(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult {
                    capturedPrompt = request.userMessage
                    return OrionModelResult("Leçon structurée et exercice.", "test-model")
                }
            },
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val specialist = specialists.getValue(OrionBuiltInSpecialists.PEDAGOGY)
        val context = OrionAgentTaskContext(
            originalRequest = "Prépare un cours de physique.",
            task = OrionAgentTask("lesson", OrionBuiltInSpecialists.PEDAGOGY, "Cours sur la loi d'Ohm"),
            dependencyResults = mapOf(
                "research" to OrionAgentTaskResult(
                    taskId = "research",
                    agentId = OrionBuiltInSpecialists.RESEARCH,
                    state = OrionAgentTaskState.SUCCESS,
                    content = "Document trouvé",
                    attempts = 1,
                    artifacts = listOf(source)
                )
            ),
            learningProgressRepository = learningRepository
        )

        val outcome = specialist.execute(context)

        assertTrue(outcome.success)
        assertEquals("Leçon structurée et exercice.", outcome.content)
        assertTrue(capturedPrompt.contains("Loi d'Ohm"))
        assertTrue(capturedPrompt.contains("QUESTIONS DE RÉVISION À UTILISER"))
        assertEquals("cours://electricite", outcome.artifacts.single().source)
        assertEquals(1, persistedCards.size)
        assertEquals("cours://electricite", persistedCards.single().source)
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
