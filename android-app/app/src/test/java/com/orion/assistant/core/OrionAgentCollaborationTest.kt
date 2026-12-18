package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAgentCollaborationTest {
    private fun context(
        session: OrionAgentCollaborationSession,
        agentId: String,
        vararg allowed: Pair<OrionAgentMessageKind, Set<String>>
    ): OrionAgentCollaborationContext = session.contextFor(
        agentId, "test-task", allowed.toMap(), setOf("test-task")
    )!!

    @Test
    fun specialistsExchangePurposeBoundMessagesThroughMasterAgent() {
        var receivedContent: String? = null
        val master = OrionMasterAgent(
            specialists = mapOf(
                "researcher" to OrionSpecialistAgent { context ->
                    val receipt = context.collaboration!!.send(
                        toAgentId = "analyst",
                        kind = OrionAgentMessageKind.KNOWLEDGE,
                        purpose = "Provide verified research",
                        content = "Two reliable sources were found."
                    )
                    OrionAgentTaskOutcome(receipt.accepted, "Research complete")
                },
                "analyst" to OrionSpecialistAgent { context ->
                    receivedContent = context.inboxKnowledge.singleOrNull()?.content
                    OrionAgentTaskOutcome(
                        receivedContent?.endsWith("Two reliable sources were found.") == true,
                        "Analysis complete"
                    )
                }
            )
        )

        val result = master.execute(
            "Research and analyse",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("research", "researcher", "Research the subject"),
                    OrionAgentTask("analysis", "analyst", "Analyse the findings", setOf("research"))
                )
            )
        )

        assertTrue(result.success)
        assertEquals("Two reliable sources were found.", receivedContent)
        assertEquals(1, result.collaborationAudit.size)
        assertTrue(result.collaborationAudit.single().accepted)
        assertEquals("researcher", result.collaborationAudit.single().fromAgentId)
        assertEquals("analyst", result.collaborationAudit.single().toAgentId)
    }

    @Test
    fun completedSpecialistResultsAreDeliveredToHarmoniaForSynthesis() {
        var receivedResult = false
        val master = OrionMasterAgent(
            specialists = mapOf(
                "researcher" to OrionSpecialistAgent {
                    OrionAgentTaskOutcome(true, "Source comparison completed.")
                },
                "harmonia" to OrionSpecialistAgent { context ->
                    receivedResult = context.inboxKnowledge.any {
                        it.content.contains("Source comparison completed.")
                    }
                    OrionAgentTaskOutcome(receivedResult, "Collective synthesis completed.")
                }
            )
        )

        val result = master.execute(
            "Coordinate research",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("research", "researcher", "Compare sources"),
                    OrionAgentTask("coordination", "harmonia", "Synthesize the work", setOf("research"))
                )
            )
        )

        assertTrue(result.success)
        assertTrue(receivedResult)
        assertTrue(result.collaborationAudit.any {
            it.fromAgentId == "researcher" &&
                it.toAgentId == "harmonia" &&
                it.kind == OrionAgentMessageKind.RESULT
        })
    }

    @Test
    fun builtInHarmoniaReceivesPeerProvenanceAndEvidenceArbitrationInstructions() {
        var capturedPrompt = ""
        val gateway = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                capturedPrompt = request.userMessage
                return OrionModelResult(
                    answer = "Deux résultats reçus; leur compatibilité reste à examiner.",
                    provider = "test"
                )
            }
        }
        val builtIns = OrionBuiltInSpecialists.create(
            modelGateway = gateway,
            memoryRepository = EmptyOrionMemoryRepository,
            searchProvider = EmptyOrionSearchProvider
        )
        val specialists = builtIns + (
            "researcher" to OrionSpecialistAgent {
                OrionAgentTaskOutcome(
                    success = true,
                    content = "Affirmation A : la valeur mesurée est 12.",
                    artifacts = listOf(
                        OrionKnowledgeItem(
                            title = "Mesure A",
                            content = "Valeur mesurée : 12.",
                            source = "https://example.org/measure-a"
                        )
                    )
                )
            }
        )
        val master = OrionMasterAgent(specialists)
        val result = master.execute(
            "Coordonner et arbitrer les résultats",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("research", "researcher", "Fournir la mesure"),
                    OrionAgentTask("synthesis", "harmonia", "Arbitrer les résultats", setOf("research"))
                )
            )
        )

        assertTrue(result.success)
        assertTrue(capturedPrompt.contains("researcher"))
        assertTrue(capturedPrompt.contains("Affirmation A : la valeur mesurée est 12."))
        assertTrue(capturedPrompt.contains("avis minoritaire"))
        assertTrue(capturedPrompt.contains("hypothèses"))
        assertTrue(capturedPrompt.contains("désaccords"))
        assertTrue(capturedPrompt.contains("orion://iacs/"))
    }


    @Test
    fun specialistCannotMessageMissionPeerWithoutCoreTaskAuthorization() {
        val session = OrionAgentCollaborationHub()
            .openMission(setOf("athena", "seshat", "harmonia"))
        val athena = context(
            session,
            "athena",
            OrionAgentMessageKind.KNOWLEDGE to setOf("seshat"),
            OrionAgentMessageKind.RESULT to setOf("seshat", "harmonia")
        )

        val unauthorizedQuestion = athena.send(
            "harmonia",
            OrionAgentMessageKind.QUESTION,
            "Bypass task dependency",
            "Please review this before your scheduled task."
        )
        val authorizedResult = athena.send(
            "harmonia",
            OrionAgentMessageKind.RESULT,
            "CORE-approved synthesis handoff",
            "Research result."
        )

        assertFalse(unauthorizedQuestion.accepted)
        assertEquals("recipient_not_authorized_for_task", unauthorizedQuestion.errorCode)
        assertTrue(authorizedResult.accepted)
        assertEquals(1, session.messageCount())
    }


    @Test
    fun harmoniaExplicitDependenciesAreStrictResultRecipientAllowlist() {
        var declaredReceipt: OrionAgentMessageReceipt? = null
        var unrelatedReceipt: OrionAgentMessageReceipt? = null
        var receivedByHarmonia = emptyList<String>()
        val master = OrionMasterAgent(
            specialists = mapOf(
                "researcher" to OrionSpecialistAgent { context ->
                    declaredReceipt = context.collaboration!!.send(
                        "harmonia",
                        OrionAgentMessageKind.RESULT,
                        "Declared synthesis dependency",
                        "Declared research result"
                    )
                    OrionAgentTaskOutcome(true, "Research completed")
                },
                "analyst" to OrionSpecialistAgent { context ->
                    unrelatedReceipt = context.collaboration!!.send(
                        "harmonia",
                        OrionAgentMessageKind.RESULT,
                        "Undeclared synthesis dependency",
                        "Unrelated analysis result"
                    )
                    OrionAgentTaskOutcome(true, "Analysis completed")
                },
                "harmonia" to OrionSpecialistAgent { context ->
                    receivedByHarmonia = context.collaboration!!.receive(8).map { it.content }
                    OrionAgentTaskOutcome(true, "Synthesis completed")
                }
            )
        )

        val result = master.execute(
            "Synthesize only declared dependencies",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("research", "researcher", "Research"),
                    OrionAgentTask("analysis", "analyst", "Independent analysis"),
                    OrionAgentTask("synthesis", "harmonia", "Synthesize", setOf("research"))
                )
            )
        )

        assertTrue(result.success)
        assertTrue(declaredReceipt?.accepted == true)
        assertFalse(unrelatedReceipt?.accepted ?: true)
        assertEquals("recipient_not_authorized_for_task", unrelatedReceipt?.errorCode)
        assertEquals(listOf("Declared research result"), receivedByHarmonia)
    }

    @Test
    fun failedAttemptMessagesAreDiscardedBeforeRetry() {
        var attempts = 0
        var receivedByAnalyst = emptyList<String>()
        val master = OrionMasterAgent(
            specialists = mapOf(
                "researcher" to OrionSpecialistAgent { context ->
                    attempts++
                    val content = if (attempts == 1) "STALE failed-attempt finding" else "Fresh verified finding"
                    val receipt = context.collaboration!!.send(
                        "analyst",
                        OrionAgentMessageKind.KNOWLEDGE,
                        "Attempt-scoped evidence",
                        content
                    )
                    if (attempts == 1) {
                        OrionAgentTaskOutcome(false, "Temporary failure", retryable = true)
                    } else {
                        OrionAgentTaskOutcome(receipt.accepted, "Research complete")
                    }
                },
                "analyst" to OrionSpecialistAgent { context ->
                    receivedByAnalyst = context.inboxKnowledge
                        .filter { it.source?.startsWith("orion://iacs/") == true }
                        .map { it.content }
                    OrionAgentTaskOutcome(
                        receivedByAnalyst.any { it.contains("Fresh verified finding") } &&
                            receivedByAnalyst.none { it.contains("STALE") },
                        "Analysis complete"
                    )
                }
            )
        )

        val result = master.execute(
            "Retry research safely",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("research", "researcher", "Research the subject"),
                    OrionAgentTask("analysis", "analyst", "Analyse verified findings", setOf("research"))
                )
            )
        )

        assertTrue(result.success)
        assertEquals(2, attempts)
        assertEquals(listOf("Fresh verified finding"), receivedByAnalyst)
    }


    @Test
    fun recipientOnlyReceivesMessagesFromItsAuthorizedDependencyTasks() {
        val session = OrionAgentCollaborationHub()
            .openMission(setOf("researcher", "analyst"))
        val senderOne = session.contextFor(
            "researcher", "research-one",
            mapOf(OrionAgentMessageKind.KNOWLEDGE to setOf("analyst")), emptySet()
        )!!
        val senderTwo = session.contextFor(
            "researcher", "research-two",
            mapOf(OrionAgentMessageKind.KNOWLEDGE to setOf("analyst")), emptySet()
        )!!
        assertTrue(senderOne.send(
            "analyst", OrionAgentMessageKind.KNOWLEDGE, "Declared dependency", "Finding one"
        ).accepted)
        assertTrue(senderTwo.send(
            "analyst", OrionAgentMessageKind.KNOWLEDGE, "Unrelated task", "Finding two"
        ).accepted)

        val firstAnalysis = session.contextFor(
            "analyst", "analysis-one", emptyMap(), setOf("research-one")
        )!!
        assertEquals(listOf("Finding one"), firstAnalysis.receive().map { it.content })

        val secondAnalysis = session.contextFor(
            "analyst", "analysis-two", emptyMap(), setOf("research-two")
        )!!
        assertEquals(listOf("Finding two"), secondAnalysis.receive().map { it.content })
        assertTrue(firstAnalysis.receive().isEmpty())
    }

    @Test
    fun onlyCoreCanAdmitBoundedNewParticipantsToAnOpenMission() {
        val session = OrionAgentCollaborationHub().openMission(setOf("athena"))
        assertFalse(session.participantIds().contains("seshat"))
        assertTrue(session.addCoreAuthorizedParticipants(setOf("seshat")))
        assertTrue(session.participantIds().contains("seshat"))
        assertFalse(session.addCoreAuthorizedParticipants(setOf("invalid agent")))
        assertFalse(session.addCoreAuthorizedParticipants((1..32).map { "agent_$it" }.toSet()))
        session.close()
        assertFalse(session.addCoreAuthorizedParticipants(setOf("harmonia")))
        assertFalse(session.participantIds().contains("harmonia"))
    }
    @Test
    fun messagesCannotBeSentOutsideMissionParticipants() {
        val session = OrionAgentCollaborationHub().openMission(setOf("athena", "seshat"))
        val athena = context(session, "athena", OrionAgentMessageKind.QUESTION to setOf("seshat"))
        val receipt = athena.send(
            "unknown-agent",
            OrionAgentMessageKind.QUESTION,
            "Request outside the plan",
            "Please help"
        )

        assertFalse(receipt.accepted)
        assertEquals("agent_not_in_mission", receipt.errorCode)
        assertTrue(session.auditSnapshot().single().errorCode == "agent_not_in_mission")
        assertTrue(session.receive("unknown-agent", setOf("test-task"), 10).isEmpty())
    }

    @Test
    fun missionMessageBudgetIsEnforcedAndAudited() {
        val session = OrionAgentCollaborationHub(maxMessagesPerMission = 1)
            .openMission(setOf("athena", "seshat"))
        val athena = context(session, "athena", OrionAgentMessageKind.KNOWLEDGE to setOf("seshat"))

        val first = athena.send(
            "seshat", OrionAgentMessageKind.KNOWLEDGE, "Share finding", "Finding A"
        )
        val second = athena.send(
            "seshat", OrionAgentMessageKind.KNOWLEDGE, "Share another finding", "Finding B"
        )

        assertTrue(first.accepted)
        assertFalse(second.accepted)
        assertEquals("mission_message_budget_exhausted", second.errorCode)
        assertEquals(1, session.messageCount())
        assertEquals(2, session.auditSnapshot().size)
    }

    @Test
    fun messagesAreIsolatedBetweenMissions() {
        val hub = OrionAgentCollaborationHub()
        val firstMission = hub.openMission(setOf("athena", "seshat"))
        val secondMission = hub.openMission(setOf("athena", "seshat"))

        context(firstMission, "athena", OrionAgentMessageKind.RESULT to setOf("seshat")).send(
            "seshat", OrionAgentMessageKind.RESULT, "Mission one result", "Private result"
        )

        assertEquals("Private result", firstMission.receive("seshat", setOf("test-task"), 5).single().content)
        assertTrue(firstMission.receive("seshat", setOf("test-task"), 5).isEmpty())
        assertEquals(1, firstMission.messageCount())
        assertTrue(secondMission.receive("seshat", setOf("test-task"), 5).isEmpty())
        assertNotNull(firstMission.missionId)
        assertTrue(firstMission.missionId != secondMission.missionId)
    }

    @Test
    fun selfMessagesAndOversizedMessagesAreRejected() {
        val session = OrionAgentCollaborationHub(maxMessageCharacters = 32)
            .openMission(setOf("athena", "seshat"))
        val athena = context(session, "athena", OrionAgentMessageKind.PROGRESS to setOf("seshat"), OrionAgentMessageKind.KNOWLEDGE to setOf("seshat"))

        val self = athena.send(
            "athena", OrionAgentMessageKind.PROGRESS, "Status", "Working"
        )
        val oversized = athena.send(
            "seshat", OrionAgentMessageKind.KNOWLEDGE, "Share data", "x".repeat(33)
        )

        assertEquals("self_message_not_allowed", self.errorCode)
        assertEquals("invalid_message_content", oversized.errorCode)
        assertEquals(0, session.messageCount())
    }

    @Test
    fun harmoniaRunsAfterAllIndependentlyReadyPeersHavePublishedResults() {
        var synthesizedMessages: Set<String> = emptySet()
        val master = OrionMasterAgent(
            specialists = mapOf(
                "researcher" to OrionSpecialistAgent {
                    OrionAgentTaskOutcome(true, "Research finding A")
                },
                "analyst" to OrionSpecialistAgent {
                    OrionAgentTaskOutcome(true, "Analysis finding B")
                },
                "harmonia" to OrionSpecialistAgent { context ->
                    synthesizedMessages = context.inboxKnowledge
                        .filter { it.source?.startsWith("orion://iacs/") == true }
                        .map { it.content.substringAfter("\\n") }
                        .toSet()
                    OrionAgentTaskOutcome(
                        synthesizedMessages.containsAll(
                            setOf("Research finding A", "Analysis finding B")
                        ),
                        "Synthesis complete"
                    )
                }
            )
        )

        val result = master.execute(
            "Coordinate parallel specialist work",
            OrionAgentPlan(
                listOf(
                    OrionAgentTask("research", "researcher", "Research the subject"),
                    OrionAgentTask("analysis", "analyst", "Analyse the subject"),
                    OrionAgentTask("synthesis", "harmonia", "Synthesize all findings")
                )
            )
        )

        assertTrue(result.success)
        assertTrue(synthesizedMessages.contains("Research finding A"))
        assertTrue(synthesizedMessages.contains("Analysis finding B"))
        assertEquals(2, result.collaborationAudit.count {
            it.toAgentId == "harmonia" &&
                it.kind == OrionAgentMessageKind.RESULT &&
                it.accepted
        })
    }


    @Test
    fun expiredMessagesArePurgedBeforeAnyNewSendOrReceive() {
        val session = OrionAgentCollaborationHub(messageTtlMillis = 1_000L)
            .openMission(setOf("athena", "seshat"))
        val athena = context(
            session,
            "athena",
            OrionAgentMessageKind.KNOWLEDGE to setOf("seshat")
        )

        val first = athena.send(
            "seshat",
            OrionAgentMessageKind.KNOWLEDGE,
            "Short-lived finding",
            "This message must expire"
        )
        assertTrue(first.accepted)

        Thread.sleep(1_100L)
        assertTrue(session.receive("seshat", setOf("test-task"), 8).isEmpty())

        val fresh = athena.send(
            "seshat",
            OrionAgentMessageKind.KNOWLEDGE,
            "Fresh finding",
            "This message is still valid"
        )
        assertTrue(fresh.accepted)
        assertEquals("This message is still valid", session.receive("seshat", setOf("test-task"), 8).single().content)
    }

    @Test
    fun closingMissionClearsPendingMessagesAndRejectsFurtherTraffic() {
        val session = OrionAgentCollaborationHub()
            .openMission(setOf("athena", "seshat"))
        val athena = context(
            session,
            "athena",
            OrionAgentMessageKind.KNOWLEDGE to setOf("seshat")
        )
        val accepted = athena.send(
            "seshat",
            OrionAgentMessageKind.KNOWLEDGE,
            "Mission result",
            "Pending private result"
        )
        assertTrue(accepted.accepted)

        session.close()

        assertTrue(session.receive("seshat", setOf("test-task"), 8).isEmpty())
        val rejected = athena.send(
            "seshat",
            OrionAgentMessageKind.KNOWLEDGE,
            "Late mission result",
            "Must not be delivered"
        )
        assertFalse(rejected.accepted)
        assertEquals("mission_closed", rejected.errorCode)
        assertEquals(1, session.messageCount())
    }
}
