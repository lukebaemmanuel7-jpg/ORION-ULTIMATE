package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionIntelligencePipelineTest {
    @Test
    fun recognizesEquivalentInformalFrenchQuestion() {
        val result = OrionIntelligencePipeline().analyze("C koi la télécommunication ?", emptyList())
        assertEquals(OrionIntent.EXPLANATION, result.primaryIntent)
        assertTrue(result.normalizedMessage.contains("c est quoi"))
    }

    @Test
    fun recognizesComparisonIntent() {
        val result = OrionIntelligencePipeline().analyze("Compare Android et iOS", emptyList())
        assertEquals(OrionIntent.COMPARISON, result.primaryIntent)
    }

    @Test
    fun decomposesExplicitMultiPartRequest() {
        val result = OrionIntelligencePipeline().analyze(
            "Compare Android ; puis explique Linux ; ensuite donne les différences",
            emptyList()
        )
        assertEquals(OrionIntent.MULTIPLE, result.primaryIntent)
        assertEquals(3, result.subtasks.size)
    }

    @Test
    fun asksForMissingReferenceOnlyWhenConversationHasNoContext() {
        val pipeline = OrionIntelligencePipeline()
        val unclear = pipeline.analyze("Explique ça", emptyList())
        assertTrue(unclear.requiresClarification)
        assertFalse(pipeline.analyze(
            "Explique ça",
            listOf(OrionConversationTurn(OrionTurnRole.USER, "La télécommunication"))
        ).requiresClarification)
    }

    @Test
    fun detectsCorrectionSignalAndAdaptsReasoningDepth() {
        val pipeline = OrionIntelligencePipeline()
        val correction = pipeline.analyze("Tu te trompes, corrige ta réponse", emptyList())
        assertTrue(correction.correctionSignal)
        val deep = pipeline.analyze(
            "Analyse en détail ce problème complexe étape par étape avec plusieurs facteurs à examiner.",
            emptyList()
        )
        assertEquals(OrionReasoningDepth.DEEP, deep.reasoningDepth)
    }

    @Test
    fun coreReturnsClarificationInsteadOfCallingModelForUnresolvedReference() {
        var called = false
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                called = true
                return OrionModelResult("Réponse", "test")
            }
        }
        val reply = OrionCore(gateway).respond("Fais ça", emptyList())
        assertEquals(OrionReplyState.CLARIFICATION_REQUIRED, reply.state)
        assertFalse(called)
    }

    @Test
    fun modelGatewayReceivesStructuredAnalysis() {
        var captured: OrionModelRequest? = null
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                captured = request
                return OrionModelResult("Comparaison prête", "test")
            }
        }
        OrionCore(gateway).respond("Compare Android et iOS", emptyList())
        assertEquals(OrionIntent.COMPARISON, captured?.analysis?.primaryIntent)
        assertEquals(OrionReasoningDepth.QUICK, captured?.analysis?.reasoningDepth)
    }

    @Test
    fun resolvesFollowUpAgainstMostRecentUserTurn() {
        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Présente Android"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "Android est un système mobile."),
            OrionConversationTurn(OrionTurnRole.USER, "Présente iOS")
        )
        val result = OrionIntelligencePipeline().analyze("Et pour la sécurité ?", history)
        assertTrue(result.isFollowUp)
        assertEquals("Présente iOS", result.contextualReference)
    }

    @Test
    fun assistantOnlyHistoryDoesNotCountAsUserContextForUnresolvedReference() {
        val result = OrionIntelligencePipeline().analyze(
            "Fais ça",
            listOf(OrionConversationTurn(OrionTurnRole.ASSISTANT, "Je peux vous aider."))
        )
        assertTrue(result.requiresClarification)
        assertEquals(null, result.contextualReference)
    }


    @Test
    fun recognizesGreetingWithAssistantName() {
        val result = OrionIntelligencePipeline().analyze("Bonjour ORION", emptyList())
        assertEquals(OrionIntent.GREETING, result.primaryIntent)
    }

    @Test
    fun corePassesResolvedFollowUpReferenceToModelGateway() {
        var captured: OrionModelRequest? = null
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                captured = request
                return OrionModelResult("Réponse de suivi", "test")
            }
        }
        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Présente Android"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "Android est un système mobile.")
        )
        OrionCore(gateway).respond("Et pour la sécurité ?", history)
        assertTrue(captured?.analysis?.isFollowUp == true)
        assertEquals("Présente Android", captured?.analysis?.contextualReference)
    }


    @Test
    fun corePassesRelevantMemoryConflictsToModelGateway() {
        var captured: OrionModelRequest? = null
        val memory = object : OrionConflictAwareMemoryRepository {
            override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
            override fun findConflicts(query: String, limit: Int) = listOf(
                OrionMemoryConflict(
                    subject = "ORION",
                    predicate = "network",
                    previousValue = "enabled",
                    currentValue = "disabled",
                    previousSource = "user",
                    currentSource = "device"
                )
            )
        }
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                captured = request
                return OrionModelResult("Conflit signalé", "test")
            }
        }

        OrionCore(gateway, memoryRepository = memory).respond("Quel est l'état du réseau ORION ?", emptyList())

        assertEquals(1, captured?.memoryConflicts?.size)
        assertEquals("enabled", captured?.memoryConflicts?.single()?.previousValue)
        assertEquals("disabled", captured?.memoryConflicts?.single()?.currentValue)
    }

}
