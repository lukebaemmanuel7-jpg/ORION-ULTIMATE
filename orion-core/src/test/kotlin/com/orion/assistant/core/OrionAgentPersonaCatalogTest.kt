package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OrionAgentPersonaCatalogTest {
    @Test
    fun catalogHasUniqueStableIdsAndOneMasterIdentity() {
        val personas = OrionAgentPersonaCatalog.all()
        assertTrue(personas.size >= 20)
        assertEquals(personas.size, personas.map { it.id }.distinct().size)
        assertEquals(1, personas.count { it.isMaster })
        assertEquals(OrionAgentPersonaCatalog.MASTER_ID, personas.single { it.isMaster }.id)
    }

    @Test
    fun personaLookupIsCaseInsensitiveAndUnknownIdsStayUnknown() {
        assertNotNull(OrionAgentPersonaCatalog.find("ATHENA"))
        assertNull(OrionAgentPersonaCatalog.find("imaginary-agent"))
    }

    @Test
    fun connectedScienceResearchAndTeachingAdaptersUseCanonicalPersonaIds() {
        val available = OrionAgentPersonaCatalog.availableSpecialists(
            setOf("seshat", "sophia", "thoth")
        )

        assertEquals(setOf("seshat", "sophia", "thoth"), available.map { it.id }.toSet())
    }

    @Test
    fun thothAndSeshatHaveDistinctCanonicalMissions() {
        val thoth = OrionAgentPersonaCatalog.find("thoth")
        val seshat = OrionAgentPersonaCatalog.find("seshat")

        assertNotNull(thoth)
        assertNotNull(seshat)
        assertTrue(thoth!!.domain.contains("physique"))
        assertTrue(thoth.domain.contains("chimie"))
        assertTrue(seshat!!.domain.contains("Recherche"))
        assertTrue(seshat.mission.contains("provenance"))
    }

    @Test
    fun onlyRegisteredExecutableAdaptersAreReportedAsAvailable() {
        val available = OrionAgentPersonaCatalog.availableSpecialists(
            setOf("conversation", "memory", "research", "athena", "hephaestus")
        )
        assertEquals(setOf("athena", "hephaestus"), available.map { it.id }.toSet())
        assertFalse(available.any { it.isMaster })
        assertFalse(available.any { it.id == "argus" })
    }
}
