package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OrionAgentEcosystemTest {
    @Test
    fun everyPersonaHasBothCommunicationModesAndAUniqueVoiceProfile() {
        val profiles = OrionAgentEcosystem.allProfiles()
        assertEquals(21, profiles.size)
        assertEquals(OrionAgentPersonaCatalog.all().map { it.id }.toSet(), profiles.map { it.persona.id }.toSet())
        assertTrue(profiles.all {
            it.communicationModes == setOf(
                OrionAgentCommunicationMode.WRITTEN,
                OrionAgentCommunicationMode.VOCAL
            )
        })
        assertEquals(profiles.size, profiles.map { it.voice.id }.distinct().size)
        assertEquals(
            profiles.size,
            profiles.map { "${it.voice.fallbackPitch}:${it.voice.fallbackSpeechRate}" }.distinct().size
        )
        assertEquals(profiles.map { it.persona.voiceProfile }.toSet(), profiles.map { it.voice.id }.toSet())
        assertTrue(profiles.all { it.writtenStyle != it.spokenStyle })
    }

    @Test
    fun primaryAndSecondaryTiersAreExplicitAndCoverTheWholeCatalog() {
        val primary = OrionAgentEcosystem.primaryAgents()
        val secondary = OrionAgentEcosystem.secondaryAgents()
        assertEquals(7, primary.size)
        assertEquals(14, secondary.size)
        assertTrue(primary.any { it.persona.id == "orion" })
        assertTrue(primary.any { it.persona.id == "athena" })
        assertTrue(primary.any { it.persona.id == "thoth" })
        assertTrue(primary.any { it.persona.id == "seshat" })
        assertTrue(primary.any { it.persona.id == "harmonia" })
        assertTrue(secondary.any { it.persona.id == "argus" })
        assertEquals(OrionAgentPersonaCatalog.all().size, primary.size + secondary.size)
        assertTrue((primary + secondary).map { it.persona.id }.distinct().size == primary.size + secondary.size)
    }

    @Test
    fun voiceResolutionUsesMatchingInstalledVoiceAndReportsFallback() {
        val exact = OrionAgentEcosystem.resolveVoice(
            "athena",
            listOf(OrionAvailableVoice("fr-FR-athena-neural", "fr-FR"))
        )
        assertNotNull(exact)
        assertEquals("fr-FR-athena-neural", exact.installedVoiceName)
        assertFalse(exact.usesEngineDefault)

        val fallback = OrionAgentEcosystem.resolveVoice(
            "athena",
            listOf(OrionAvailableVoice("fr-FR-default", "fr-FR"))
        )
        assertNotNull(fallback)
        assertNull(fallback.installedVoiceName)
        assertTrue(fallback.usesEngineDefault)

        // A generic system voice must not be mistaken for a unique ATHENA voice.
        val generic = OrionAgentEcosystem.resolveVoice(
            "athena",
            listOf(OrionAvailableVoice("fr-FR-female-local", "fr-FR"))
        )
        assertNotNull(generic)
        assertNull(generic.installedVoiceName)
        assertTrue(generic.usesEngineDefault)
        assertNull(OrionAgentEcosystem.resolveVoice("unknown", emptyList()))
    }

    @Test
    fun collaborationRequiresRealRegisteredHandlers() {
        val bus = OrionInterAgentCommunicationSystem()
        assertTrue(bus.register("orion") { })
        assertFalse(bus.register("not-a-persona") { })
        assertEquals(
            OrionAgentSendStatus.NOT_REGISTERED,
            bus.send("orion", "athena", "mission-1", "Analyse ceci").status
        )
        assertTrue(bus.register("athena") { })
        assertEquals(
            OrionAgentSendStatus.QUEUED,
            bus.send("orion", "athena", "mission-1", "Analyse ceci").status
        )
    }

    @Test
    fun messagesAreDispatchedByPriorityAndKeepMissionIsolation() {
        val bus = OrionInterAgentCommunicationSystem()
        val received = mutableListOf<String>()
        bus.register("orion") { }
        bus.register("athena") { received += "athena:${it.content}" }
        bus.register("seshat") { received += "seshat:${it.content}" }

        bus.send("orion", "athena", "mission-A", "normal")
        bus.send(
            "orion", "seshat", "mission-A", "urgent",
            priority = OrionAgentMessagePriority.CRITICAL
        )
        bus.send("orion", "athena", "mission-B", "other mission")

        assertEquals(2, bus.dispatchMission("mission-A", maxDispatches = 2).dispatched)
        assertEquals(listOf("seshat:urgent", "athena:normal"), received)
        assertEquals(1, bus.pendingCount("mission-B"))
        assertEquals(OrionAgentDispatchStatus.DELIVERED, bus.dispatchNext("mission-B").status)
    }

    @Test
    fun messageRoutesPreventLoopsAndMissionBudgetsBoundTraffic() {
        val bus = OrionInterAgentCommunicationSystem(maxMessagesPerMission = 2, maxRouteLength = 4)
        var followUp: OrionAgentSendStatus? = null
        bus.register("orion") { }
        bus.register("athena") { message ->
            followUp = bus.send(
                senderId = "athena",
                recipientId = "orion",
                missionId = message.missionId,
                content = "Retour",
                route = message.route
            ).status
        }
        assertEquals(
            OrionAgentSendStatus.QUEUED,
            bus.send("orion", "athena", "bounded", "Départ").status
        )
        bus.dispatchNext("bounded")
        assertEquals(OrionAgentSendStatus.INVALID_ROUTE, followUp)

        assertEquals(
            OrionAgentSendStatus.QUEUED,
            bus.send("orion", "athena", "budget", "one").status
        )
        assertEquals(
            OrionAgentSendStatus.QUEUED,
            bus.send("orion", "athena", "budget", "two").status
        )
        assertEquals(
            OrionAgentSendStatus.LIMIT_REACHED,
            bus.send("orion", "athena", "budget", "three").status
        )
    }

    @Test
    fun handlerFailuresAreContainedAndReported() {
        val bus = OrionInterAgentCommunicationSystem()
        bus.register("orion") { }
        bus.register("athena") { error("controlled test failure") }
        bus.send("orion", "athena", "mission-failure", "Test")
        val result = bus.dispatchNext("mission-failure")
        assertEquals(OrionAgentDispatchStatus.HANDLER_FAILED, result.status)
        assertEquals("IllegalStateException", result.errorType)
        assertEquals(0, bus.pendingCount("mission-failure"))
    }
}
