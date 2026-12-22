package com.orion.assistant

import com.orion.assistant.core.OrionAgentOrganization
import com.orion.assistant.core.OrionModelGateway
import com.orion.assistant.core.OrionModelRequest
import com.orion.assistant.core.OrionModelResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AndroidOrionModelGatewayAgentProviderTest {
    private class FakeGateway : OrionModelGateway {
        var lastRequest: OrionModelRequest? = null
        override fun generate(request: OrionModelRequest): OrionModelResult? {
            lastRequest = request
            return OrionModelResult("Audit terminé.", "fake-provider", "fake-model")
        }
    }

    @Test fun wrapsTaskWithDeclaredAgentRoleAndUsesExistingCoreGateway() {
        val gateway = FakeGateway()
        val provider = AndroidOrionModelGatewayAgentProvider("core.architecture", gateway)
        assertEquals("Audit terminé.", provider.generate("Examiner les contrats du CORE."))
        val sent = gateway.lastRequest
        assertTrue(sent?.userMessage?.contains("Architecture Specialist") == true)
        assertTrue(sent?.userMessage?.contains("Examiner les contrats du CORE.") == true)
        assertEquals("fr", sent?.languageHint)
    }

    @Test fun rejectsUndeclaredAgentBeforeCallingGateway() {
        val gateway = FakeGateway()
        val provider = AndroidOrionModelGatewayAgentProvider("unknown.agent", gateway)
        assertFailsWith<IllegalArgumentException> { provider.generate("Inspecter") }
        assertEquals(null, gateway.lastRequest)
    }

    @Test fun reportsUnavailableModelInsteadOfInventingAnAgentResult() {
        val unavailable = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? = null
        }
        val provider = AndroidOrionModelGatewayAgentProvider("qa.regression", unavailable)
        assertFailsWith<IllegalStateException> { provider.generate("Exécuter les tests") }
    }
}
