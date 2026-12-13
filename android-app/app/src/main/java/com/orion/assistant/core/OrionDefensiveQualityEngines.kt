package com.orion.assistant.core

/**
 * Deterministic, local-only review helpers for ARGUS and HYGIEIA.
 *
 * These engines inspect text supplied to CORE. They do not execute code,
 * probe hosts, access devices, or claim that a test was run.
 */
internal object OrionDefensiveAuditEngine {
    data class Finding(
        val severity: String,
        val evidence: String,
        val recommendation: String
    )

    fun review(input: String): String {
        val text = input.take(20_000)
        val findings = mutableListOf<Finding>()

        fun add(severity: String, evidence: String, recommendation: String) {
            findings += Finding(severity, evidence, recommendation)
        }

        if (Regex("(?i)https?://").containsMatchIn(text) &&
            Regex("(?i)http://").containsMatchIn(text)
        ) {
            add(
                "HIGH",
                "Une URL HTTP en clair apparaît dans le contenu fourni.",
                "Remplacer par HTTPS et vérifier la validation du certificat ainsi que la politique de redirection."
            )
        }
        if (Regex("(?i)(api[_-]?key|access[_-]?token|client[_-]?secret|password)\\s*[:=]\\s*['\"][^'\"]{8,}['\"]")
                .containsMatchIn(text)
        ) {
            add(
                "CRITICAL",
                "Une valeur ressemblant à un secret est affectée directement dans le texte fourni.",
                "Considérer la valeur comme exposée, la révoquer si elle est réelle et utiliser un stockage de secrets adapté."
            )
        }
        if (Regex("(?i)android:exported\\s*=\\s*['\"]true['\"]").containsMatchIn(text)) {
            add(
                "MEDIUM",
                "Un composant Android est déclaré exported=true.",
                "Vérifier que l'exposition est nécessaire, limiter les intent-filters et protéger les points d'entrée sensibles."
            )
        }
        if (Regex("(?i)uses-permission[^>]+(READ_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE|REQUEST_INSTALL_PACKAGES)")
                .containsMatchIn(text)
        ) {
            add(
                "MEDIUM",
                "Une permission Android à portée étendue apparaît dans le manifeste fourni.",
                "Confirmer le besoin fonctionnel, préférer l'accès ciblé et documenter le consentement utilisateur."
            )
        }
        if (Regex("(?i)(trustAll|allowAllHostnameVerifier|hostnameVerifier\\s*\\{\\s*_,\\s*_\\s*->\\s*true)")
                .containsMatchIn(text)
        ) {
            add(
                "CRITICAL",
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
                    appendLine("${index + 1}. [${finding.severity}] ${finding.evidence}")
                    appendLine("   Mesure : ${finding.recommendation}")
                }
            }
            append("Limite : revue heuristique, non exhaustive; confirmer chaque constat dans son contexte.")
        }
    }
}

internal object OrionQualityAssuranceEngine {
    fun review(input: String): String {
        val text = input.take(20_000)
        val passed = Regex("(?i)(\\d+)\\s+(?:tests?\\s+)?(?:passed|réussis?)")
            .findAll(text).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        val failed = Regex("(?i)(\\d+)\\s+(?:tests?\\s+)?(?:failed|échoués?)")
            .findAll(text).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        val skipped = Regex("(?i)(\\d+)\\s+(?:tests?\\s+)?(?:skipped|ignorés?)")
            .findAll(text).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
        val explicitFailure = Regex("(?i)(\\bFAILED\\b|\\bFAILURE:|\\bERROR\\b|échec)")
            .containsMatchIn(text)
        val hasTestEvidence = passed + failed + skipped > 0 || explicitFailure

        return buildString {
            appendLine("HYGIEIA — RAPPORT DE QUALITÉ")
            if (hasTestEvidence) {
                appendLine("Preuves de résultats présentes dans l'entrée fournie (non vérifiées indépendamment).")
                appendLine("Tests réussis détectés : $passed")
                appendLine("Tests échoués détectés : $failed")
                appendLine("Tests ignorés détectés : $skipped")
                if (explicitFailure && failed == 0) {
                    appendLine("Un marqueur d'échec/erreur est présent, mais aucun nombre d'échecs fiable n'a été extrait.")
                }
                appendLine(if (failed > 0 || explicitFailure) {
                    "État : ÉCHEC OU ERREUR À INVESTIGUER."
                } else if (passed > 0) {
                    "État : RÉSULTATS POSITIFS RAPPORTÉS; vérifier le périmètre et les suites omises."
                } else {
                    "État : RÉSULTAT INCOMPLET."
                })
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
            append("Limite : analyse du texte fourni; aucun dépôt ni environnement de test n'a été exécuté.")
        }
    }
}
