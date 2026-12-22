package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionTextConflictDetectorTest {
    @Test
    fun detectsSamePropositionWithExplicitFrenchNegation() {
        val conflicts = OrionTextConflictDetector.detect(
            listOf(
                OrionTextEvidence("Le réseau est actif.", "mémoire"),
                OrionTextEvidence("Le réseau n'est pas actif.", "document")
            )
        )

        assertEquals(1, conflicts.size)
        assertEquals("mémoire", conflicts.single().firstSource)
        assertEquals("document", conflicts.single().secondSource)
    }

    @Test
    fun detectsKnownOppositeAdjectivesWithoutNegation() {
        val conflicts = OrionTextConflictDetector.detect(
            listOf(
                OrionTextEvidence("Le service est disponible.", "source A"),
                OrionTextEvidence("Le service est indisponible.", "source B")
            )
        )

        assertEquals(1, conflicts.size)
    }

    @Test
    fun ignoresSamePolarityAndDifferentSubjects() {
        val conflicts = OrionTextConflictDetector.detect(
            listOf(
                OrionTextEvidence("Le réseau est actif.", "source A"),
                OrionTextEvidence("Le réseau est actif.", "source B"),
                OrionTextEvidence("Le service est indisponible.", "source C")
            )
        )

        assertTrue(conflicts.isEmpty())
    }

    @Test
    fun limitsNumberOfReportedConflicts() {
        val conflicts = OrionTextConflictDetector.detect(
            listOf(
                OrionTextEvidence("Le réseau est actif. Le service est ouvert.", "source A"),
                OrionTextEvidence("Le réseau est inactif. Le service est fermé.", "source B")
            ),
            limit = 1
        )

        assertEquals(1, conflicts.size)
    }
}
