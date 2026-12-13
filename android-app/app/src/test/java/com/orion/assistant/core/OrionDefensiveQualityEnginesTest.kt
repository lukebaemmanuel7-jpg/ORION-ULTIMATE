package com.orion.assistant.core

import org.junit.Assert.assertTrue
import org.junit.Test

class OrionDefensiveQualityEnginesTest {
    @Test
    fun argusFlagsCleartextTransportAndEmbeddedSecretPatterns() {
        val report = OrionDefensiveAuditEngine.review(
            """endpoint = "http://example.invalid/api"
                |api_key = "0123456789abcdef"
            """.trimMargin()
        )
        assertTrue(report.contains("[HIGH]"))
        assertTrue(report.contains("[CRITICAL]"))
        assertTrue(report.contains("aucune exécution", ignoreCase = true))
    }

    @Test
    fun argusDoesNotTreatSafeHttpsOnlySnippetAsAConfirmedFinding() {
        val report = OrionDefensiveAuditEngine.review("endpoint = \"https://example.invalid/api\"")
        assertTrue(report.contains("AUCUN INDICATEUR CIBLÉ DÉTECTÉ"))
        assertTrue(report.contains("non exhaustive"))
    }

    @Test
    fun hygieiaReportsOnlyEvidencePresentInSuppliedTestOutput() {
        val report = OrionQualityAssuranceEngine.review("12 tests passed, 2 tests failed, 1 tests skipped")
        assertTrue(report.contains("Tests réussis détectés : 12"))
        assertTrue(report.contains("Tests échoués détectés : 2"))
        assertTrue(report.contains("ÉCHEC OU ERREUR"))
    }

    @Test
    fun hygieiaNeverClaimsTestsWereExecutedWithoutEvidence() {
        val report = OrionQualityAssuranceEngine.review("Analyse le module mémoire et propose des tests.")
        assertTrue(report.contains("NON VALIDÉ"))
        assertTrue(report.contains("ne prétend pas avoir exécuté"))
    }
}
