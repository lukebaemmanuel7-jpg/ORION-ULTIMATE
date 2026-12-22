package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class CapturingGateway(
    private val failure: Boolean = false
) : OrionModelGateway {
    var called = false
    var request: OrionModelRequest? = null

    override fun generate(request: OrionModelRequest): OrionModelResult? {
        called = true
        this.request = request
        if (failure) error("simulated model failure")
        return OrionModelResult("Réponse de test", "unit-test")
    }
}

class OrionCoreConversationBoundsTest {
    @Test
    fun emptyMessageDoesNotCallModel() {
        val gateway = CapturingGateway()
        val reply = OrionCore(gateway).respond("   \n  ", emptyList())

        assertEquals(OrionReplyState.EMPTY_INPUT, reply.state)
        assertFalse(gateway.called)
    }

    @Test
    fun historyIsBoundedByCountPerMessageAndTotalCharacters() {
        val gateway = CapturingGateway()
        val core = OrionCore(
            modelGateway = gateway,
            maxHistoryMessages = 2,
            maxCharactersPerMessage = 4,
            maxContextCharacters = 5
        )
        val history = listOf(
            OrionConversationTurn(OrionTurnRole.USER, "ancien"),
            OrionConversationTurn(OrionTurnRole.USER, "123456"),
            OrionConversationTurn(OrionTurnRole.ASSISTANT, "abcdef")
        )

        val reply = core.respond("question", history)
        val bounded = gateway.request?.conversation.orEmpty()

        assertEquals(OrionReplyState.MODEL_ANSWER, reply.state)
        assertEquals(2, bounded.size)
        assertEquals("123", bounded[0].content)
        assertEquals("ab", bounded[1].content)
        assertTrue(bounded.all { it.content.length <= 4 })
        assertEquals(5, bounded.sumOf { it.content.length })
    }

    @Test
    fun modelExceptionReturnsProviderErrorWithoutCrashingCore() {
        val gateway = CapturingGateway(failure = true)
        val reply = OrionCore(gateway).respond("question utile", emptyList())

        assertEquals(OrionReplyState.PROVIDER_ERROR, reply.state)
        assertTrue(reply.text.contains("rencontré une erreur"))
    }
}
