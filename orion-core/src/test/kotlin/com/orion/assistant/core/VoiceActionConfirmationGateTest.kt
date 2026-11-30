package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class VoiceActionConfirmationGateTest {
    @Test fun actionIsReleasedOnlyAfterExplicitAffirmation() {
        val gate = VoiceActionConfirmationGate()
        assertEquals(VoiceActionConfirmationGate.Status.PENDING,
            gate.request("task-42", "Ouvrir une application").status)
        assertEquals(VoiceActionConfirmationGate.Status.IGNORED, gate.resolve("peut-être").status)
        val result = gate.resolve("Oui, confirme !")
        assertEquals(VoiceActionConfirmationGate.Status.CONFIRMED, result.status)
        assertEquals("task-42", result.actionId)
        assertFalse(gate.hasPending())
        assertEquals(VoiceActionConfirmationGate.Status.NO_PENDING, gate.resolve("oui").status)
    }

    @Test fun refusalConsumesPendingAction() {
        val gate = VoiceActionConfirmationGate()
        gate.request("delete-1", "Supprimer un élément")
        assertEquals(VoiceActionConfirmationGate.Status.CANCELLED, gate.resolve("Non, annule").status)
        assertNull(gate.resolve("oui").actionId)
    }

    @Test fun pendingConfirmationExpires() {
        var now = 1_000L
        val gate = VoiceActionConfirmationGate(nowMillis = { now }, timeoutMillis = 5_000L)
        gate.request("send-1", "Envoyer un message")
        now += 5_000L
        assertEquals(VoiceActionConfirmationGate.Status.EXPIRED, gate.resolve("oui").status)
        assertFalse(gate.hasPending())
    }

    @Test fun invalidActionMetadataIsRejected() {
        val gate = VoiceActionConfirmationGate()
        assertFailsWith<IllegalArgumentException> { gate.request("", "Action") }
        assertFailsWith<IllegalArgumentException> { gate.request("id", "") }
    }

    @Test fun cancellationClearsPendingAction() {
        val gate = VoiceActionConfirmationGate()
        gate.request("open-1", "Ouvrir les paramètres")
        gate.cancelAll()
        assertFalse(gate.hasPending())
    }
}
