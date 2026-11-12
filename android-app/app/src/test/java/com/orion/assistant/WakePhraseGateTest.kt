package com.orion.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseGateTest {
    @Test
    fun ignoresSpeechUntilAnActivationPhraseIsHeard() {
        val gate = WakePhraseGate()
        assertFalse(gate.evaluate("Bonjour ORION", true, 100L).accepted)
    }

    @Test
    fun wakePhraseCanCarryTheCommandAndPreservesItsText() {
        val gate = WakePhraseGate()
        val result = gate.evaluate("ORION, réveille-toi ouvre les paramètres", true, 100L)
        assertTrue(result.accepted)
        assertTrue(result.activated)
        assertEquals("ouvre les paramètres", result.command)
    }

    @Test
    fun acceptsActivationPhrasesWithAndWithoutOrionPrefix() {
        val phrases = listOf(
            "réveille-toi", "réveil toi", "active la session", "active toi",
            "démarre la session", "démarre", "ouverture",
            "ouverture de la session", "mise en marche", "activation"
        )
        phrases.forEachIndexed { index, phrase ->
            for (spoken in listOf(phrase, "ORION, $phrase")) {
                val result = WakePhraseGate().evaluate(spoken, true, 100L + index)
                assertFalse("Activation should arm, not submit an empty command: $spoken", result.accepted)
                assertTrue("Activation should be recognized: $spoken", result.activated)
            }
        }
    }

    @Test
    fun activationPhraseCanIncludeACommandInTheSameUtterance() {
        val gate = WakePhraseGate()
        val result = gate.evaluate("Ouverture de la session, ouvre les paramètres", true, 100L)
        assertTrue(result.accepted)
        assertTrue(result.activated)
        assertEquals("ouvre les paramètres", result.command)
    }

    @Test
    fun activationArmsOneFollowUpCommandForTwelveSecondsOnly() {
        val gate = WakePhraseGate()
        val wake = gate.evaluate("Active la session", true, 100L)
        assertFalse(wake.accepted)
        assertTrue(wake.activated)
        val command = gate.evaluate("ouvre les paramètres", true, 5_000L)
        assertTrue(command.accepted)
        assertEquals("ouvre les paramètres", command.command)
        assertFalse(gate.evaluate("encore une commande", true, 5_001L).accepted)
    }

    @Test
    fun sleepPhrasesWorkWithAndWithoutOrionPrefix() {
        val phrases = listOf(
            "mets-toi en veille", "mise en veille", "dors", "repose-toi",
            "suspends la session", "ferme la session", "termine la session",
            "arrête la session", "clôture la session", "mets la session en pause",
            "pause la session", "on reprend plus tard"
        )
        phrases.forEachIndexed { index, phrase ->
            for (spoken in listOf(phrase, "ORION, $phrase")) {
                val result = WakePhraseGate().evaluate(spoken, true, 200L + index)
                assertFalse(result.accepted)
                assertTrue("Sleep phrase should suspend: $spoken", result.suspended)
            }
        }
    }

    @Test
    fun sleepBlocksCommandsUntilAnActivationPhraseIsHeard() {
        val gate = WakePhraseGate()
        assertTrue(gate.evaluate("mets-toi en veille", false, 100L).suspended)
        assertFalse(gate.evaluate("ouvre les paramètres", false, 200L).accepted)
        val wake = gate.evaluate("ORION, réveille-toi", false, 300L)
        assertTrue(wake.activated)
        assertFalse(gate.evaluate("ouvre les paramètres", false, 400L).accepted)
        assertTrue(gate.evaluate("ORION, réveille-toi ouvre les paramètres", false, 500L).accepted)
    }

    @Test
    fun acceptsAccentlessAndHyphenatedForms() {
        val gate = WakePhraseGate()
        assertFalse(gate.evaluate("commande libre", true, 0L).accepted)
        val result = gate.evaluate("orion reveil toi lance la recherche", true, 100L)
        assertTrue(result.accepted)
        assertEquals("lance la recherche", result.command)
    }

    @Test
    fun expiredActivationWindowRejectsTheNextCommand() {
        val gate = WakePhraseGate()
        gate.evaluate("Orion réveille-toi", true, 100L)
        assertFalse(gate.evaluate("ouvre les paramètres", true, 12_101L).accepted)
    }

    @Test
    fun disabledGatePassesThroughSpeechUntilExplicitlyPutToSleep() {
        val gate = WakePhraseGate()
        val result = gate.evaluate("Bonjour ORION", false, 100L)
        assertTrue(result.accepted)
        assertEquals("Bonjour ORION", result.command)
        assertTrue(gate.evaluate("mets-toi en veille", false, 200L).suspended)
        assertFalse(gate.evaluate("ouvre les paramètres", false, 300L).accepted)
    }
}
