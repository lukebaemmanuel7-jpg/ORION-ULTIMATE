package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceActivationPolicyTest {
    @Test fun frenchAccentsAndPunctuationAreNormalized() {
        assertEquals(VoiceActivationPolicy.Event.WAKE,
            VoiceActivationPolicy.evaluate("ORION, réveille-toi !", VoiceActivationPolicy.State.STANDBY).event)
    }
    @Test fun wakePhraseCanOmitOrionPrefix() {
        assertEquals(VoiceActivationPolicy.Event.WAKE,
            VoiceActivationPolicy.evaluate("Réveille-toi", VoiceActivationPolicy.State.STANDBY).event)
    }
    @Test fun commonAliasesWakeOnlyFromStandby() {
        listOf("Bonjour ORION", "Démarre ORION", "ORION écoute", "Active-toi ORION").forEach {
            assertEquals(VoiceActivationPolicy.Event.WAKE,
                VoiceActivationPolicy.evaluate(it, VoiceActivationPolicy.State.STANDBY).event, it)
        }
        assertEquals(VoiceActivationPolicy.Event.NONE,
            VoiceActivationPolicy.evaluate("Bonjour ORION", VoiceActivationPolicy.State.ACTIVE).event)
    }
    @Test fun wakeCommandSuffixIsPreserved() {
        assertEquals("quelle heure est il",
            VoiceActivationPolicy.evaluate("ORION réveille-toi, quelle heure est-il ?", VoiceActivationPolicy.State.STANDBY).command)
    }
    @Test fun sleepRequiresActiveSession() {
        assertEquals(VoiceActivationPolicy.Event.NONE,
            VoiceActivationPolicy.evaluate("ORION veille", VoiceActivationPolicy.State.STANDBY).event)
        assertEquals(VoiceActivationPolicy.Event.SLEEP,
            VoiceActivationPolicy.evaluate("ORION, mets-toi en veille", VoiceActivationPolicy.State.ACTIVE).event)
    }
    @Test fun unrelatedSpeechDoesNotWake() {
        assertEquals(VoiceActivationPolicy.State.STANDBY,
            VoiceActivationPolicy.evaluate("Bonjour, comment vas-tu ?", VoiceActivationPolicy.State.STANDBY).state)
    }
    @Test fun customWakePhraseIsNormalizedAndBounded() {
        assertEquals(VoiceActivationPolicy.Event.WAKE,
            VoiceActivationPolicy.evaluate("Salut ordinateur", VoiceActivationPolicy.State.STANDBY,
                listOf("Salut ordinateur")).event)
        assertEquals(VoiceActivationPolicy.Event.NONE,
            VoiceActivationPolicy.evaluate("ab", VoiceActivationPolicy.State.STANDBY,
                listOf("ab")).event)
    }
    @Test fun wakePhraseMustStartAtBeginningAndRespectWordBoundary() {
        assertEquals(VoiceActivationPolicy.Event.NONE,
            VoiceActivationPolicy.evaluate("Dis bonjour ORION", VoiceActivationPolicy.State.STANDBY).event)
        assertEquals(VoiceActivationPolicy.Event.NONE,
            VoiceActivationPolicy.evaluate("orionique", VoiceActivationPolicy.State.STANDBY).event)
    }

    @Test fun englishWakePhrasesWorkFromStandby() {
        listOf("ORION, wake up!", "Hey Orion", "Hello Orion", "Wake up Orion").forEach {
            assertEquals(VoiceActivationPolicy.Event.WAKE,
                VoiceActivationPolicy.evaluate(it, VoiceActivationPolicy.State.STANDBY).event, it)
        }
    }
    @Test fun englishWakePhrasePreservesFollowingCommand() {
        assertEquals("what time is it",
            VoiceActivationPolicy.evaluate("Hey Orion, what time is it?",
                VoiceActivationPolicy.State.STANDBY).command)
    }
    @Test fun englishSleepPhrasesOnlyWorkDuringActiveSession() {
        assertEquals(VoiceActivationPolicy.Event.SLEEP,
            VoiceActivationPolicy.evaluate("Orion, go to sleep",
                VoiceActivationPolicy.State.ACTIVE).event)
        assertEquals(VoiceActivationPolicy.Event.NONE,
            VoiceActivationPolicy.evaluate("Good night Orion",
                VoiceActivationPolicy.State.STANDBY).event)
    }
}
