package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OrionCommunicationEngineTest {
    @Test fun sendsOnlyAfterExplicitOneShotConfirmation() {
        var sends = 0
        var now = 1_800_000_000_000L
        val engine = OrionCommunicationEngine(
            OrionCommunicationProvider { sends++; true },
            OrionCommunicationPermission { true },
            nowEpochMillis = { now }
        )
        val pending = engine.request(
            OrionCommunicationRequest(OrionCommunicationChannel.WHATSAPP, "+243 812 345 678", "Bonjour")
        )
        assertEquals(OrionCommunicationStatus.NEEDS_CONFIRMATION, pending.status)
        assertEquals(0, sends)
        assertTrue(engine.hasPending())
        val sent = engine.confirm(pending.actionId!!, true)
        assertEquals(OrionCommunicationStatus.SENT, sent.status)
        assertEquals(1, sends)
        assertFalse(engine.hasPending())
        assertEquals(OrionCommunicationStatus.REJECTED, engine.confirm(pending.actionId, true).status)
    }

    @Test fun cancellationAndPermissionRevocationPreventSending() {
        var sends = 0
        var granted = true
        val engine = OrionCommunicationEngine(
            OrionCommunicationProvider { sends++; true },
            OrionCommunicationPermission { granted }
        )
        val cancelled = engine.request(
            OrionCommunicationRequest(OrionCommunicationChannel.SMS, "0812345678", "Test")
        )
        assertEquals(OrionCommunicationStatus.CANCELLED, engine.confirm(cancelled.actionId!!, false).status)

        val revoked = engine.request(
            OrionCommunicationRequest(OrionCommunicationChannel.EMAIL, "user@example.com", "Test")
        )
        granted = false
        assertEquals(OrionCommunicationStatus.REJECTED, engine.confirm(revoked.actionId!!, true).status)
        assertEquals(0, sends)
    }

    @Test fun rejectsInvalidRecipientsAndUnavailableProviders() {
        val permission = OrionCommunicationPermission { true }
        val engine = OrionCommunicationEngine(OrionCommunicationProvider { true }, permission)
        assertEquals(
            OrionCommunicationStatus.REJECTED,
            engine.request(OrionCommunicationRequest(OrionCommunicationChannel.SMS, "not-a-phone", "Hello")).status
        )
        assertEquals(
            OrionCommunicationStatus.UNAVAILABLE,
            OrionCommunicationEngine(null, permission).request(
                OrionCommunicationRequest(OrionCommunicationChannel.EMAIL, "a@example.com", "Hello")
            ).status
        )
    }

    @Test fun expiredConfirmationNeverCallsProvider() {
        var now = 1_800_000_000_000L
        var sends = 0
        val engine = OrionCommunicationEngine(
            OrionCommunicationProvider { sends++; true },
            OrionCommunicationPermission { true },
            nowEpochMillis = { now },
            confirmationLifetimeMillis = 5_000L
        )
        val pending = engine.request(
            OrionCommunicationRequest(OrionCommunicationChannel.EMAIL, "a@example.com", "Hello")
        )
        assertNotNull(pending.actionId)
        now += 5_001L
        assertEquals(OrionCommunicationStatus.REJECTED, engine.confirm(pending.actionId!!, true).status)
        assertEquals(0, sends)
    }
}
