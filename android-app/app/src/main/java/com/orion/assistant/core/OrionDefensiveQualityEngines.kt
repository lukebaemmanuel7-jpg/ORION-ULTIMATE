package com.orion.assistant.core

import java.security.MessageDigest

/**
 * Deterministic, local-only review helpers for ARGUS and HYGIEIA.
 *
 * These engines inspect text supplied to CORE. They do not execute code,
 * probe hosts, access devices, or claim that a test was run.
 */
internal object OrionDefensiveAuditEngine {
    data class Finding(
        val id: String,
        val ruleId: String,
        val severity: String,
        val lineNumber: Int,
        val evidence: String,
        val recommendation: String
    )

    fun review(input: String): String {
        val text = input.take(MAX_INPUT_CHARACTERS)
        val truncated = input.length > MAX_INPUT_CHARACTERS
        val findings = mutableListOf<Finding>()

        fun firstMatchingLine(pattern: Regex): Pair<Int, String>? =
            text.lineSequence().withIndex()
                .firstOrNull { pattern.containsMatchIn(it.value) }
                ?.let { (index, line) -> (index + 1) to line }

        fun add(
            ruleId: String,
            severity: String,
            match: Pair<Int, String>,
            evidence: String,
            recommendation: String
        ) {
            val normalizedLine = match.second.trim().replace(Regex("\\s+"), " ").take(300)
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest("$ruleId|$normalizedLine".toByteArray(Charsets.UTF_8))
                .take(6)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            findings += Finding(
                id = "ARGUS-${ruleId.uppercase()}-$fingerprint",
                ruleId = ruleId,
                severity = severity,
                lineNumber = match.first,
                evidence = evidence,
                recommendation = recommendation
            )
        }

        firstMatchingLine(Regex("(?i)http://"))?.let { match ->
            add(
                "cleartext_transport",
                "HIGH",
                match,
                "Une URL HTTP en clair apparaît dans le contenu fourni.",
                "Remplacer par HTTPS et vérifier la validation du certificat ainsi que la politique de redirection."
            )
        }
        firstMatchingLine(
            Regex("(?i)(api[_-]?key|access[_-]?token|client[_-]?secret|password)\\s*[:=]\\s*['\"][^'\"]{8,}['\"]")
        )?.let { match ->
            add(
                "embedded_secret",
                "CRITICAL",
                match,
                "Une valeur ressemblant à un secret est affectée directement dans le texte fourni; sa valeur n'est pas reproduite.",
                "Considérer la valeur comme exposée, la révoquer si elle est réelle et utiliser un stockage de secrets adapté."
            )
        }
        firstMatchingLine(Regex("(?i)android:exported\\s*=\\s*['\"]true['\"]"))?.let { match ->
            add(
                "exported_component",
                "MEDIUM",
                match,
                "Un composant Android est déclaré exported=true.",
                "Vérifier que l'exposition est nécessaire, limiter les intent-filters et protéger les points d'entrée sensibles."
            )
        }
        firstMatchingLine(
            Regex("(?i)uses-permission[^>]+(READ_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE|REQUEST_INSTALL_PACKAGES)")
        )?.let { match ->
            add(
                "broad_android_permission",
                "MEDIUM",
                match,
                "Une permission Android à portée étendue apparaît dans le manifeste fourni.",
                "Confirmer le besoin fonctionnel, préférer l'accès ciblé et documenter le consentement utilisateur."
            )
        }
        firstMatchingLine(
            Regex("(?i)(trustAll|allowAllHostnameVerifier|hostnameVerifier\\s*\\{\\s*_,\\s*_\\s*->\\s*true)")
        )?.let { match ->
            add(
                "tls_identity_bypass",
                "CRITICAL",
                match,
                "Une configuration semble désactiver la vérification de l'identité TLS.",
                "Supprimer le contournement et rétablir la validation standard du nom d'hôte et du certificat."
            )
        }

        val status = when {
            findings.any { it.severity == "CRITICAL" } -> "RISQUE CRITIQUE À TRAITER"
            findings.any { it.severity == "HIGH" } -> "RISQUE ÉLEVÉ À TRAITER"
            findings.isNotEmpty() -> "POINTS DE CONTRÔLE IDENTIFIÉS"
            else -> "AUCUN INDICATEUR CIBLÉ DÉTECTÉ"
        }
        return buildString {
            appendLine("ARGUS — AUDIT DÉFENSIF STATIQUE")
            appendLine("Verdict : $status")
            appendLine("Périmètre : texte fourni uniquement; aucune exécution ni analyse réseau.")
            if (findings.isEmpty()) {
                appendLine("Aucun des motifs ciblés n'a été détecté. Cela ne constitue pas une certification de sécurité.")
            } else {
                findings.forEachIndexed { index, finding ->
                    appendLine()
                    appendLine("${index + 1}. ${finding.id} [${finding.severity}] (ligne ${finding.lineNumber}) ${finding.evidence}")
                    appendLine("   Règle : ${finding.ruleId}")
                    appendLine("   Mesure : ${finding.recommendation}")
                }
            }
            if (truncated) {
                appendLine()
                appendLine("Avertissement : entrée tronquée à $MAX_INPUT_CHARACTERS caractères; audit partiel.")
            }
            append("Limite : revue heuristique, non exhaustive; confirmer chaque constat dans son contexte.")
        }
    }

    private const val MAX_INPUT_CHARACTERS = 20_000
}

internal object OrionQualityAssuranceEngine {
    private data class TestCounts(
        val passed: Int,
        val failed: Int,
        val errors: Int,
        val skipped: Int,
        val source: String
    ) {
        val total: Int get() = passed + failed + errors + skipped
    }

    fun review(input: String): String {
        val text = input.take(MAX_INPUT_CHARACTERS)
        val truncated = input.length > MAX_INPUT_CHARACTERS
        val explicitFailure = Regex("(?i)(\\bFAILED\\b|\\bFAILURE:|\\bERROR\\b|échec)")
            .containsMatchIn(text)
        val counts = parseCounts(text)
        val hasTestEvidence = counts != null || explicitFailure

        return buildString {
            appendLine("HYGIEIA — RAPPORT DE QUALITÉ")
            if (counts != null) {
                appendLine("Preuves de résultats présentes dans l'entrée fournie (non vérifiées indépendamment).")
                appendLine("Format détecté : ${counts.source}")
                appendLine("Tests détectés : ${counts.total}")
                appendLine("Tests réussis détectés : ${counts.passed}")
                appendLine("Tests échoués détectés : ${counts.failed}")
                appendLine("Erreurs détectées : ${counts.errors}")
                appendLine("Tests ignorés détectés : ${counts.skipped}")
                appendLine(if (counts.failed > 0 || counts.errors > 0 || explicitFailure) {
                    "État : ÉCHEC OU ERREUR À INVESTIGUER."
                } else if (counts.passed > 0) {
                    "État : RÉSULTATS POSITIFS RAPPORTÉS; vérifier le périmètre et les suites omises."
                } else {
                    "État : RÉSULTAT INCOMPLET."
                })
            } else if (hasTestEvidence) {
                appendLine("Un marqueur d'échec/erreur est présent, mais aucun compteur fiable n'a été extrait.")
                appendLine("État : ÉCHEC OU ERREUR À INVESTIGUER.")
            } else {
                appendLine("Aucun résultat d'exécution explicite détecté.")
                appendLine("État : NON VALIDÉ — HYGIEIA ne prétend pas avoir exécuté les tests.")
            }
            appendLine()
            appendLine("Contrôles de couverture à prévoir :")
            appendLine("- chemin nominal et erreurs attendues;")
            appendLine("- entrées vides, limites et données malformées;")
            appendLine("- concurrence, annulation et reprise;")
            appendLine("- permissions refusées et absence de réseau;")
            appendLine("- persistance, isolation des sessions et régression.")
            if (truncated) {
                appendLine()
                appendLine("Avertissement : entrée tronquée à $MAX_INPUT_CHARACTERS caractères; rapport partiel.")
            }
            append("Limite : analyse du texte fourni; aucun dépôt ni environnement de test n'a été exécuté.")
        }
    }

    private fun parseCounts(text: String): TestCounts? {
        val junitXml = Regex(
            """tests\\s*=\\s*["'](\\d+)["']\\s+failures\\s*=\\s*["'](\\d+)["']\\s+errors\\s*=\\s*["'](\\d+)["']\\s+skipped\\s*=\\s*["'](\\d+)["']""",
            RegexOption.IGNORE_CASE
        ).findAll(text).toList()
        if (junitXml.isNotEmpty()) {
            fun total(group: Int): Int = junitXml.fold(0L) { sum, match ->
                sum + (match.groupValues[group].toLongOrNull() ?: 0L)
            }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val all = total(1)
            val failed = total(2)
            val errors = total(3)
            val skipped = total(4)
            return TestCounts(
                passed = (all - failed - errors - skipped).coerceAtLeast(0),
                failed = failed,
                errors = errors,
                skipped = skipped,
                source = "XML JUnit"
            )
        }

        val instrumentation = Regex(
            """Tests\\s+run:\\s*(\\d+)\\s*,\\s*Failures:\\s*(\\d+)\\s*,\\s*Errors:\\s*(\\d+)\\s*,\\s*Skipped:\\s*(\\d+)""",
            RegexOption.IGNORE_CASE
        ).findAll(text).lastOrNull()
        if (instrumentation != null) {
            val values = (1..4).map { instrumentation.groupValues[it].toIntOrNull() ?: 0 }
            return TestCounts(
                passed = (values[0] - values[1] - values[2] - values[3]).coerceAtLeast(0),
                failed = values[1],
                errors = values[2],
                skipped = values[3],
                source = "résumé Android/JUnit"
            )
        }

        val gradle = Regex(
            """(\\d+)\\s+tests?\\s+completed(?:,\\s*(\\d+)\\s+failed)?""",
            RegexOption.IGNORE_CASE
        ).findAll(text).lastOrNull()
        if (gradle != null) {
            val all = gradle.groupValues[1].toIntOrNull() ?: 0
            val failed = gradle.groupValues[2].toIntOrNull() ?: 0
            return TestCounts(
                passed = (all - failed).coerceAtLeast(0),
                failed = failed,
                errors = 0,
                skipped = 0,
                source = "résumé Gradle"
            )
        }

        val passed = Regex("(?i)(\\d+)\\s+(?:tests?\\s+)?(?:passed|réussis?)")
            .findAll(text).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        val failed = Regex("(?i)(\\d+)\\s+(?:tests?\\s+)?(?:failed|échoués?)")
            .findAll(text).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        val skipped = Regex("(?i)(\\d+)\\s+(?:tests?\\s+)?(?:skipped|ignorés?)")
            .findAll(text).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        return if (passed + failed + skipped > 0) {
            TestCounts(passed, failed, 0, skipped, "compteurs explicites")
        } else null
    }

    private const val MAX_INPUT_CHARACTERS = 20_000
}
