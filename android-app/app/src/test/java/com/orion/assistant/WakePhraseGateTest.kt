package com.orion.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseGateTest {
    @Test
    fun ignoresSpeechUntilWakePhraseIsHeard() {
        val gate = WakePhraseGate()
        assertFalse(gate.evaluate("Bonjour ORION", true, 100L).accepted)
    }

    @Test
    fun wakePhraseCanCarryTheCommand() {
        val gate = WakePhraseGate()
        val result = gate.evaluate("ORION, réveille-toi ouvre les paramètres", true, 100L)
        assertTrue(result.accepted)
        assertTrue(result.activated)
        assertEquals("ouvre les paramètres", result.command)
    }

    @Test
    fun wakePhraseArmsOneFollowUpCommandForTwelveSeconds() {
        val gate = WakePhraseGate()
        val wake = gate.evaluate("Orion réveille-toi", true, 100L)
        assertFalse(wake.accepted)
        assertTrue(wake.activated)
        val command = gate.evaluate("ouvre les paramètres", true, 5_000L)
        assertTrue(command.accepted)
        assertEquals("ouvre les paramètres", command.command)
        assertFalse(gate.evaluate("encore une commande", true, 5_001L).accepted)
    }

    @Test
    fun wakePhraseWorksWithoutAccentAndDoesNotAcceptSpeechAtTimeZero() {
        val gate = WakePhraseGate()
        assertFalse(gate.evaluate("commande libre", true, 0L).accepted)
        val result = gate.evaluate("orion reveille toi lance la recherche", true, 100L)
        assertTrue(result.accepted)
        assertEquals("lance la recherche", result.command)
    }

    @Test
    fun expiredWakeWindowRejectsTheNextCommand() {
        val gate = WakePhraseGate()
        gate.evaluate("Orion réveille-toi", true, 100L)
        assertFalse(gate.evaluate("ouvre les paramètres", true, 12_101L).accepted)
    }

    @Test
    fun disabledGatePassesThroughSpeech() {
        val gate = WakePhraseGate()
        val result = gate.evaluate("Bonjour ORION", false, 100L)
        assertTrue(result.accepted)
        assertEquals("Bonjour ORION", result.command)
    }
}
