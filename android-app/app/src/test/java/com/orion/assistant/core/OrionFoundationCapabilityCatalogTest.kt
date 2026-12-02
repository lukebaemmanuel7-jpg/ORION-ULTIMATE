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
    fun everyCapabilityHasAUniqueStableIdAndAnExplicitAuditState() {
        val entries = OrionFoundationCapabilityCatalog.required
        assertEquals(entries.size, entries.map { it.id }.distinct().size)
        assertTrue(entries.all { it.id.isNotBlank() && it.name.isNotBlank() })
        assertTrue(entries.all {
            it.status == OrionFoundationCapabilityStatus.AUDIT_REQUIRED
        })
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
