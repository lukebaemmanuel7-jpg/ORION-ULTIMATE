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
    fun recognizesNaturalFrenchInformationAndFollowUpPhrasings() {
        val pipeline = OrionIntelligencePipeline()
        val information = pipeline.analyze("Que sais-tu de la télécommunication ?", emptyList())
        assertEquals(OrionIntent.INFORMATION, information.primaryIntent)

        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Présente ORION"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "ORION est un assistant numérique.")
        )
        val followUp = pipeline.analyze("Explique ça plus simplement", history)
        assertTrue(followUp.isFollowUp)
        assertEquals("Présente ORION", followUp.contextualReference)
    }

    @Test
    fun decomposesRequestsUsingOrdinalAndClosingConnectors() {
        val result = OrionIntelligencePipeline().analyze(
            "D'abord explique Android, puis compare Linux, enfin résume les différences",
            emptyList()
        )
        assertEquals(OrionIntent.MULTIPLE, result.primaryIntent)
        assertEquals(3, result.subtasks.size)
    }

    @Test
    fun preservesEveryClauseWhenRequestExceedsSubtaskLimit() {
        val request = "D'abord explique Android ; puis compare Linux ; ensuite présente Windows ; " +
            "par ailleurs explique macOS ; de plus compare iOS ; enfin résume les différences"
        val result = OrionIntelligencePipeline(maxSubtasks = 4).analyze(request, emptyList())

        assertEquals(OrionIntent.MULTIPLE, result.primaryIntent)
        assertEquals(4, result.subtasks.size)
        assertTrue(result.subtasks[0].contains("explique Android"))
        assertTrue(result.subtasks[1].contains("compare Linux"))
        assertTrue(result.subtasks[2].contains("présente Windows"))
        assertTrue(result.subtasks[3].contains("explique macOS"))
        assertTrue(result.subtasks[3].contains("compare iOS"))
        assertTrue(result.subtasks[3].contains("résume les différences"))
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
    fun taskExecutionDirectivePreservesEverySubtaskInOrder() {
        val pipeline = OrionIntelligencePipeline()
        val analysis = pipeline.analyze(
            "Compare Android ; puis explique Linux ; ensuite donne les différences",
            emptyList()
        )
        val directive = pipeline.taskExecutionDirective(analysis)

        assertTrue(directive!!.contains("1. Compare Android"))
        assertTrue(directive.contains("2. explique Linux"))
        assertTrue(directive.contains("3. donne les différences"))
        assertTrue(directive.indexOf("1. Compare Android") < directive.indexOf("2. explique Linux"))
        assertTrue(directive.indexOf("2. explique Linux") < directive.indexOf("3. donne les différences"))
        assertEquals(null, pipeline.taskExecutionDirective(
            pipeline.analyze("Explique Linux", emptyList())
        ))
    }

    @Test
    fun correctionDirectiveIncludesPreviousAnswerAndDoesNotTrustIt() {
        val pipeline = OrionIntelligencePipeline()
        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Quelle est la capitale de l'Australie ?"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "Sydney est la capitale de l'Australie.")
        )
        val analysis = pipeline.analyze("Tu te trompes, corrige ta réponse.", history)
        val directive = pipeline.correctionDirective(analysis)

        assertTrue(analysis.correctionSignal)
        assertEquals("Sydney est la capitale de l'Australie.", analysis.previousAssistantAnswer)
        assertTrue(directive!!.contains("Sydney est la capitale de l'Australie."))
        assertTrue(directive.contains("non considérée comme vérité"))
        assertEquals(null, pipeline.correctionDirective(
            pipeline.analyze("Explique le réseau.", history)
        ))
    }

    @Test
    fun sharedModelInstructionsCarryCorrectionFollowUpDepthAndConflictPolicy() {
        val pipeline = OrionIntelligencePipeline()
        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Question initiale"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "Ancienne réponse à corriger")
        )
        val analysis = pipeline.analyze("Et pour ce sujet, tu te trompes, corrige ta réponse en détail", history)
        val conflicts = listOf(
            OrionMemoryConflict("ORION", "réseau", "actif", "inactif", "mémoire", "système")
        )
        val instructions = pipeline.modelInstructions(analysis, conflicts)

        assertTrue(instructions.any { it.contains("Ancienne réponse à corriger") })
        assertTrue(instructions.any { it.contains("poursuit ce sujet") })
        assertTrue(instructions.any { it.contains("DEEP") })
        assertTrue(instructions.any { it.contains("valeurs contradictoires") })
        assertTrue(instructions.any { it.contains("Politique de preuve") })
    }

    @Test
    fun coreAttachesSharedInstructionsToModelRequest() {
        var captured: OrionModelRequest? = null
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                captured = request
                return OrionModelResult("Réponse", "test")
            }
        }
        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "Question"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "Réponse erronée")
        )

        OrionCore(gateway).respond("Tu te trompes, corrige ta réponse", history)

        assertTrue(captured?.instructions?.any { it.contains("Réponse erronée") } == true)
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
    fun doesNotMistakeFrenchDefiniteArticleForMissingReference() {
        val pipeline = OrionIntelligencePipeline()
        assertFalse(pipeline.analyze("Explique le réseau", emptyList()).requiresClarification)
        assertFalse(pipeline.analyze("Explique la télécommunication", emptyList()).requiresClarification)
        assertTrue(pipeline.analyze("Explique-le", emptyList()).requiresClarification)
        assertTrue(pipeline.analyze("Fais ça", emptyList()).requiresClarification)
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


    @Test
    fun coreDisclosesMemoryConflictsEvenWhenModelChoosesOneValue() {
        val memory = object : OrionConflictAwareMemoryRepository {
            override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
            override fun findConflicts(query: String, limit: Int) = listOf(
                OrionMemoryConflict(
                    subject = "ORION",
                    predicate = "réseau",
                    previousValue = "activé",
                    currentValue = "désactivé",
                    previousSource = "préférence enregistrée",
                    currentSource = "état système"
                )
            )
        }
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest) =
                OrionModelResult("Le réseau est activé.", "test")
        }

        val reply = OrionCore(gateway, memoryRepository = memory)
            .respond("Quel est l'état du réseau ?", emptyList())

        assertTrue(reply.text.startsWith("Attention : ORION a repéré des informations contradictoires ou potentiellement contradictoires."))
        assertTrue(reply.text.contains("activé"))
        assertTrue(reply.text.contains("désactivé"))
        assertTrue(reply.text.endsWith("Le réseau est activé."))
    }

    @Test
    fun coreDetectsAndDisclosesDirectTextContradictionsAcrossKnowledgeSources() {
        var captured: OrionModelRequest? = null
        val knowledge = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int) = listOf(
                OrionKnowledgeItem("État réseau A", "Le réseau est actif.", "source-A"),
                OrionKnowledgeItem("État réseau B", "Le réseau n'est pas actif.", "source-B")
            )
        }
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                captured = request
                return OrionModelResult("Je ne peux pas confirmer l'état.", "test")
            }
        }

        val reply = OrionCore(gateway, knowledgeRepository = knowledge)
            .respond("Quel est l'état du réseau ?", emptyList())

        assertEquals(1, captured?.textConflicts?.size)
        assertTrue(captured?.instructions?.any { it.contains("contradictions textuelles possibles") } == true)
        assertTrue(reply.text.contains("Contradictions textuelles possibles"))
        assertTrue(reply.text.contains("source-A"))
        assertTrue(reply.text.contains("source-B"))
    }

    @Test
    fun coreDoesNotAddConflictNoticeWhenMemoryHasNoConflict() {
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest) =
                OrionModelResult("Tout est cohérent.", "test")
        }

        val reply = OrionCore(gateway).respond("Explique le réseau.", emptyList())

        assertEquals("Tout est cohérent.", reply.text)
    }


    @Test
    fun coreExecutesEachSubtaskIndependentlyAndPassesEarlierResultsForward() {
        val requests = mutableListOf<OrionModelRequest>()
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult {
                requests += request
                return OrionModelResult("Résultat ${requests.size}", "test", "model-test")
            }
        }

        val reply = OrionCore(gateway).respond(
            "Compare Android ; puis explique Linux ; ensuite donne les différences",
            emptyList()
        )

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertEquals(4, requests.size)
        assertEquals(
            listOf("Compare Android", "explique Linux", "donne les différences"),
            requests.take(3).map { it.userMessage }
        )
        assertTrue(requests[1].conversation.any {
            it.role == OrionTurnRole.ASSISTANT && it.content.contains("Résultat de la sous-tâche 1 : Résultat 1")
        })
        assertTrue(requests[2].conversation.any {
            it.role == OrionTurnRole.ASSISTANT && it.content.contains("Résultat de la sous-tâche 2 : Résultat 2")
        })
        assertTrue(reply.text.contains("1. Compare Android"))
        assertTrue(reply.text.contains("2. explique Linux"))
        assertTrue(reply.text.contains("3. donne les différences"))
        assertTrue(reply.text.contains("Résultat 3"))
        assertTrue(requests[3].userMessage.contains("revue de cohérence interne"))
        assertTrue(reply.text.contains("Contrôle de cohérence interne"))
        assertTrue(reply.text.contains("non vérification factuelle"))
    }

    @Test
    fun coreReportsFailedSubtaskWithoutDiscardingSuccessfulResults() {
        var calls = 0
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                calls++
                if (calls == 2) error("simulated provider failure")
                return OrionModelResult("Réponse $calls", "test")
            }
        }

        val reply = OrionCore(gateway).respond(
            "Explique Android ; puis explique Linux ; ensuite compare les deux",
            emptyList()
        )

        assertEquals(4, calls)
        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertTrue(reply.text.contains("Réponse 1"))
        assertTrue(reply.text.contains("Non exécutée : le fournisseur d'intelligence a rencontré une erreur."))
        assertTrue(reply.text.contains("Réponse 3"))
    }

    @Test
    fun coreDoesNotClaimMultiTaskSuccessWhenEverySubtaskFails() {
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? = null
        }

        val reply = OrionCore(gateway).respond(
            "Explique Android ; puis explique Linux",
            emptyList()
        )

        assertEquals(OrionReplyState.MODEL_UNAVAILABLE, reply.state)
        assertTrue(reply.text.contains("Aucun modèle d'intelligence"))
    }


    @Test
    fun offersNextStepOnlyForIntentsWhereItCanAddValue() {
        val pipeline = OrionIntelligencePipeline()
        val planning = pipeline.analyze("Établis un plan pour apprendre Kotlin", emptyList())
        val analysis = pipeline.analyze("Analyse les avantages et les risques de cette architecture", emptyList())
        val fact = pipeline.analyze("Quelle est la capitale du Japon ?", emptyList())
        val greeting = pipeline.analyze("Bonjour ORION", emptyList())

        assertTrue(planning.suggestionOpportunity)
        assertTrue(analysis.suggestionOpportunity)
        assertFalse(fact.suggestionOpportunity)
        assertFalse(greeting.suggestionOpportunity)
    }

    @Test
    fun respectsExplicitRequestToAvoidSuggestions() {
        val result = OrionIntelligencePipeline().analyze(
            "Compare Android et iOS, réponds uniquement",
            emptyList()
        )
        assertEquals(OrionIntent.COMPARISON, result.primaryIntent)
        assertFalse(result.suggestionOpportunity)
    }

    @Test
    fun sendsBoundedNextStepPolicyToModelGateway() {
        var captured: OrionModelRequest? = null
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                captured = request
                return OrionModelResult("Analyse terminée.", "test")
            }
        }

        OrionCore(gateway).respond("Établis un plan pour sécuriser mon projet", emptyList())

        assertTrue(captured?.instructions?.any {
            it.contains("prochaine étape") && it.contains("n'ajoute pas de suggestion artificielle")
        } == true)
    }


    @Test
    fun requestsClarificationForAdditionalUnresolvedReferences() {
        val pipeline = OrionIntelligencePipeline()
        listOf(
            "Résume ça",
            "Fais pareil",
            "Compare les deux",
            "Continue",
            "Développe davantage"
        ).forEach { phrase ->
            assertTrue("Expected clarification for: $phrase",
                pipeline.analyze(phrase, emptyList()).requiresClarification)
        }
    }

    @Test
    fun doesNotMistakeExplicitObjectsForMissingContext() {
        val pipeline = OrionIntelligencePipeline()
        listOf(
            "Explique le réseau",
            "Compare les deux téléphones",
            "Résume ce document"
        ).forEach { phrase ->
            assertFalse("Unexpected clarification for: $phrase",
                pipeline.analyze(phrase, emptyList()).requiresClarification)
        }
    }

}
