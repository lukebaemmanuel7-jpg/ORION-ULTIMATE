package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAgentCollaborationTest {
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
    fun messagesCannotBeSentOutsideMissionParticipants() {
        val session = OrionAgentCollaborationHub().openMission(setOf("athena", "seshat"))
        val athena = session.contextFor("athena")!!
        val receipt = athena.send(
            "unknown-agent",
            OrionAgentMessageKind.QUESTION,
            "Request outside the plan",
            "Please help"
        )

        assertFalse(receipt.accepted)
        assertEquals("agent_not_in_mission", receipt.errorCode)
        assertTrue(session.auditSnapshot().single().errorCode == "agent_not_in_mission")
        assertTrue(session.receive("unknown-agent", 10).isEmpty())
    }

    @Test
    fun missionMessageBudgetIsEnforcedAndAudited() {
        val session = OrionAgentCollaborationHub(maxMessagesPerMission = 1)
            .openMission(setOf("athena", "seshat"))
        val athena = session.contextFor("athena")!!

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

        firstMission.contextFor("athena")!!.send(
            "seshat", OrionAgentMessageKind.RESULT, "Mission one result", "Private result"
        )

        assertEquals("Private result", firstMission.receive("seshat", 5).single().content)
        assertTrue(firstMission.receive("seshat", 5).isEmpty())
        assertEquals(1, firstMission.messageCount())
        assertTrue(secondMission.receive("seshat", 5).isEmpty())
        assertNotNull(firstMission.missionId)
        assertTrue(firstMission.missionId != secondMission.missionId)
    }

    @Test
    fun selfMessagesAndOversizedMessagesAreRejected() {
        val session = OrionAgentCollaborationHub(maxMessageCharacters = 32)
            .openMission(setOf("athena", "seshat"))
        val athena = session.contextFor("athena")!!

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
}
