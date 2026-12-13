package com.orion.assistant.core

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCoreAgentPersonaTest {
    @Test
    fun selectedPersonaIsIncludedInTheTrustedModelInstruction() {
        var captured: OrionModelRequest? = null
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    captured = request
                    return OrionModelResult("Réponse ATHENA.", "test")
                }
            }
        )

        val result = core.respond("Compare ces deux options.", emptyList(), agentId = "athena")

        assertTrue(result.state == OrionReplyState.MODEL_ANSWER)
        val instruction = captured?.personaInstruction
        assertNotNull(instruction)
        assertTrue(instruction!!.contains("ATHENA"))
        assertTrue(instruction.contains("Style écrit"))
        assertTrue(instruction.contains("Style oral"))
        assertTrue(instruction.contains("Ne fabrique ni source"))
    }

    @Test
    fun unknownPersonaFallsBackToTheSingleMasterIdentity() {
        var captured: OrionModelRequest? = null
        val core = OrionCore(
            modelGateway = object : OrionModelGateway {
                override fun generate(request: OrionModelRequest): OrionModelResult? {
                    captured = request
                    return OrionModelResult("Réponse ORION.", "test")
                }
            }
        )

        core.respond("Bonjour.", emptyList(), agentId = "unknown-persona")

        assertTrue(captured?.personaInstruction?.contains("ORION") == true)
    }
}
