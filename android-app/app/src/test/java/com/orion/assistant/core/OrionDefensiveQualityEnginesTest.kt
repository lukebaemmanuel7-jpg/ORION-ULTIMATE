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
    @Test
    fun argusProducesStableFindingIdsAndLineReferencesWithoutEchoingSecrets() {
        val input = "configuration sûre\napi_key = \"super-secret-value-123\""
        val first = OrionDefensiveAuditEngine.review(input)
        val second = OrionDefensiveAuditEngine.review(input)
        val idPattern = Regex("ARGUS-EMBEDDED_SECRET-[a-f0-9]{12}")

        val firstId = idPattern.find(first)?.value
        val secondId = idPattern.find(second)?.value
        assertTrue(firstId != null)
        assertTrue(firstId == secondId)
        assertTrue(first.contains("ligne 2"))
        assertTrue(!first.contains("super-secret-value-123"))
    }

    @Test
    fun argusReportsCleartextHttpEvenWhenNoHttpsUrlIsPresent() {
        val report = OrionDefensiveAuditEngine.review("endpoint = \"http://example.invalid\"")
        assertTrue(report.contains("cleartext_transport"))
        assertTrue(report.contains("[HIGH]"))
    }

    @Test
    fun argusDisclosesWhenInputWasTruncated() {
        val report = OrionDefensiveAuditEngine.review("x".repeat(20_001))
        assertTrue(report.contains("entrée tronquée"))
        assertTrue(report.contains("audit partiel"))
    }

    @Test
    fun hygieiaParsesJUnitXmlCountersWithoutClaimingIndependentVerification() {
        val report = OrionQualityAssuranceEngine.review(
            """<testsuite tests="65" failures="1" errors="0" skipped="2"></testsuite>"""
        )
        assertTrue(report.contains("Format détecté : XML JUnit"))
        assertTrue(report.contains("Tests détectés : 65"))
        assertTrue(report.contains("Tests réussis détectés : 62"))
        assertTrue(report.contains("Tests échoués détectés : 1"))
        assertTrue(report.contains("Tests ignorés détectés : 2"))
        assertTrue(report.contains("non vérifiées indépendamment"))
    }

    @Test
    fun hygieiaParsesAndroidInstrumentationSummary() {
        val report = OrionQualityAssuranceEngine.review(
            "Tests run: 65, Failures: 0, Errors: 0, Skipped: 0"
        )
        assertTrue(report.contains("résumé Android/JUnit"))
        assertTrue(report.contains("Tests réussis détectés : 65"))
        assertTrue(report.contains("RÉSULTATS POSITIFS RAPPORTÉS"))
    }

    @Test
    fun hygieiaDisclosesTruncatedInput() {
        val report = OrionQualityAssuranceEngine.review("x".repeat(20_001))
        assertTrue(report.contains("entrée tronquée"))
        assertTrue(report.contains("rapport partiel"))
    }

}
