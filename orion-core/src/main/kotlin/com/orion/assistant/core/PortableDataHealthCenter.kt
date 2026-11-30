package com.orion.assistant.core

import java.nio.file.Path

enum class PortableDataHealthLevel { HEALTHY, NOTICE, WARNING, CRITICAL }

data class PortableDataHealthCategory(
    val name: String,
    val count: Int,
    val paths: List<String>
)

data class PortableDataHealthReport(
    val level: PortableDataHealthLevel,
    val generatedAtMillis: Long,
    val filesScanned: Int,
    val bytesScanned: Long,
    val findingCount: Int,
    val categories: List<PortableDataHealthCategory>,
    val findings: List<PortableDataIntegrityFinding>,
    val recommendations: List<String>
) {
    val isHealthy: Boolean get() = level == PortableDataHealthLevel.HEALTHY
}

/**
 * Read-only aggregation layer for portable-data integrity diagnostics.
 * It does not repair, delete, quarantine, or mutate any data.
 */
class PortableDataHealthCenter(
    private val auditor: PortableDataIntegrityAuditor = PortableDataIntegrityAuditor()
) {
    fun inspect(
        rootDirectory: Path,
        expected: Map<String, PortableDataExpectedFile> = emptyMap(),
        generatedAtMillis: Long
    ): PortableDataHealthReport {
        require(generatedAtMillis >= 0L) { "generatedAtMillis must be non-negative" }
        val audit = auditor.audit(rootDirectory, expected)
        val grouped = audit.findings.groupBy { it.code.name }
        val categories = grouped.toSortedMap().map { (name, items) ->
            PortableDataHealthCategory(name, items.size, items.map { it.path }.distinct().sorted())
        }
        val criticalCodes = setOf(
            PortableDataIntegrityCode.DATA_ROOT_MISSING,
            PortableDataIntegrityCode.DATA_ROOT_NOT_DIRECTORY,
            PortableDataIntegrityCode.SYMBOLIC_LINK_REJECTED,
            PortableDataIntegrityCode.SHA256_MISMATCH,
            PortableDataIntegrityCode.SIZE_MISMATCH
        )
        val warningCodes = setOf(
            PortableDataIntegrityCode.INVALID_RELATIVE_PATH,
            PortableDataIntegrityCode.ENTRY_QUOTA_EXCEEDED,
            PortableDataIntegrityCode.TOTAL_QUOTA_EXCEEDED,
            PortableDataIntegrityCode.TOO_MANY_ENTRIES,
            PortableDataIntegrityCode.EXPECTED_FILE_MISSING,
            PortableDataIntegrityCode.UNEXPECTED_FILE,
            PortableDataIntegrityCode.NON_REGULAR_ENTRY,
            PortableDataIntegrityCode.READ_FAILED
        )
        val level = when {
            audit.findings.any { it.code in criticalCodes } -> PortableDataHealthLevel.CRITICAL
            audit.findings.any { it.code in warningCodes } -> PortableDataHealthLevel.WARNING
            audit.findings.isNotEmpty() -> PortableDataHealthLevel.NOTICE
            else -> PortableDataHealthLevel.HEALTHY
        }
        val recommendations = buildList {
            if (audit.findings.isEmpty()) {
                add("Aucune anomalie détectée pendant cet audit en lecture seule.")
                if (expected.isEmpty()) add("Fournir un index de confiance pour vérifier l'authenticité historique des fichiers.")
            } else {
                if (audit.findings.any { it.code == PortableDataIntegrityCode.SHA256_MISMATCH ||
                            it.code == PortableDataIntegrityCode.SIZE_MISMATCH ||
                            it.code == PortableDataIntegrityCode.EXPECTED_FILE_MISSING })
                    add("Comparer les fichiers concernés à une sauvegarde dont la provenance et l'empreinte sont vérifiées.")
                if (audit.findings.any { it.code == PortableDataIntegrityCode.SYMBOLIC_LINK_REJECTED ||
                            it.code == PortableDataIntegrityCode.INVALID_RELATIVE_PATH ||
                            it.code == PortableDataIntegrityCode.NON_REGULAR_ENTRY })
                    add("Isoler les chemins non conformes et demander une revue avant toute modification.")
                if (audit.findings.any { it.code == PortableDataIntegrityCode.ENTRY_QUOTA_EXCEEDED ||
                            it.code == PortableDataIntegrityCode.TOTAL_QUOTA_EXCEEDED ||
                            it.code == PortableDataIntegrityCode.TOO_MANY_ENTRIES })
                    add("Examiner les quotas et l'espace disponible avant un nouvel import.")
                if (audit.findings.any { it.code == PortableDataIntegrityCode.READ_FAILED })
                    add("Répéter le diagnostic lorsque le stockage est accessible; ne pas conclure que les fichiers illisibles sont intacts.")
                add("Ne lancer aucune restauration automatique sur la seule base de ce rapport.")
            }
        }
        return PortableDataHealthReport(
            level, generatedAtMillis, audit.filesScanned, audit.bytesScanned,
            audit.findings.size, categories, audit.findings, recommendations
        )
    }
}
