package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionFoundationCapabilityCatalogTest {
    @Test
    fun importsExactlyFiftyPhaseOneAndFourteenPhaseTwoRequirements() {
        assertEquals(50, OrionFoundationCapabilityCatalog.phaseOne.size)
        assertEquals(14, OrionFoundationCapabilityCatalog.phaseTwo.size)
        assertEquals(64, OrionFoundationCapabilityCatalog.required.size)
    }

    @Test
    fun phaseOneNamesMatchTheApprovedSpecificationVerbatim() {
        val expected = listOf(
            "Compréhension des phrases complexes",
            "Compréhension des synonymes et formulations équivalentes",
            "Interprétation des fautes de frappe et de langue",
            "Reconnaissance de l'intention d'une demande",
            "Demande de précisions lorsque nécessaire",
            "Identification des relations entre différents éléments",
            "Révision d'une réponse après réception de nouvelles informations",
            "Adaptation de la profondeur du raisonnement selon la demande",
            "Gestion de demandes comportant plusieurs objectifs",
            "Amélioration d'une réponse à partir des corrections reçues"
        )
        val indexes = listOf(2, 3, 5, 7, 20, 27, 32, 43, 47, 50)
        indexes.zip(expected).forEach { (number, name) ->
            assertEquals(name, OrionFoundationCapabilityCatalog.phaseOne[number - 1].name)
        }
    }

    @Test
    fun everyCapabilityHasAUniqueStableIdAndAnExplicitAuditState() {
        val entries = OrionFoundationCapabilityCatalog.required
        assertEquals(entries.size, entries.map { it.id }.distinct().size)
        assertTrue(entries.all { it.id.isNotBlank() && it.name.isNotBlank() })
        assertTrue(entries.any { it.phase == 1 && it.number == 1 && it.status == OrionFoundationCapabilityStatus.PARTIAL })
        assertTrue(entries.any { it.phase == 2 && it.number == 14 && it.status == OrionFoundationCapabilityStatus.PARTIAL })
        assertTrue(entries.any { it.phase == 2 && it.number == 13 && it.status == OrionFoundationCapabilityStatus.AUDIT_REQUIRED })
        assertEquals(42, entries.count { it.status == OrionFoundationCapabilityStatus.PARTIAL })
        assertEquals(22, entries.count { it.status == OrionFoundationCapabilityStatus.AUDIT_REQUIRED })
        assertTrue(entries.none { it.status == OrionFoundationCapabilityStatus.TESTED ||
            it.status == OrionFoundationCapabilityStatus.VALIDATED_ON_DEVICE })
        assertTrue(entries.all { it.id.startsWith("intelligence.2_1.") })
    }

    @Test
    fun catalogIsAccessibleThroughTheCore() {
        val core = OrionCore(UnavailableOrionModelGateway)
        assertEquals(64, core.foundationCapabilities().size)
        assertNotNull(core.foundationCapabilities().firstOrNull {
            it.name == "Gestion de demandes multiples"
        })
    }
}
