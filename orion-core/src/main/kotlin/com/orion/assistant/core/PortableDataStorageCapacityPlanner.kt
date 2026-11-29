package com.orion.assistant.core

/**
 * Pure preflight planner for imports, backups and recovery staging.
 *
 * It never reads disk, reserves space, deletes files or starts an import. Callers
 * must supply a fresh filesystem snapshot and re-check capacity immediately
 * before writing because free space can change concurrently.
 */
enum class PortableDataOperation {
    IMPORT,
    BACKUP,
    RECOVERY_STAGING,
    MODEL_IMPORT,
    DATA_MIGRATION
}

enum class PortableDataCapacityStatus {
    READY,
    INSUFFICIENT_FREE_SPACE,
    DATA_BUDGET_EXCEEDED,
    AREA_QUOTA_EXCEEDED,
    INVALID_REQUEST,
    STALE_SNAPSHOT
}

data class PortableDataCapacityRequest(
    val operation: PortableDataOperation,
    val freeBytes: Long,
    val requiredPayloadBytes: Long,
    val temporaryOverheadBytes: Long = 0L,
    val safetyReserveBytes: Long,
    val currentDataBytes: Long,
    val additionalBytesByArea: Map<PortableDataArea, Long>,
    /** Largest single incoming file per area, used for per-entry (not area-total) quotas. */
    val largestEntryBytesByArea: Map<PortableDataArea, Long> = emptyMap(),
    val observedAtMillis: Long,
    val nowMillis: Long,
    val maxSnapshotAgeMillis: Long = 60_000L,
    val dataBudgetBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
)

data class PortableDataCapacityReport(
    val status: PortableDataCapacityStatus,
    val operation: PortableDataOperation,
    val availableAfterReserveBytes: Long,
    val estimatedRequiredBytes: Long,
    val projectedDataBytes: Long,
    val remainingDataBudgetBytes: Long,
    val limitingArea: PortableDataArea?,
    val areaProjectedBytes: Map<PortableDataArea, Long>,
    val reasons: List<String>
) {
    val canProceed: Boolean get() = status == PortableDataCapacityStatus.READY
}

/** Deterministic, overflow-safe capacity estimation; no filesystem side effects. */
object PortableDataStorageCapacityPlanner {
    fun evaluate(request: PortableDataCapacityRequest): PortableDataCapacityReport {
        val emptyAreas = emptyMap<PortableDataArea, Long>()
        fun result(
            status: PortableDataCapacityStatus,
            reasons: List<String>,
            projected: Long = request.currentDataBytes.coerceAtLeast(0L),
            remaining: Long = 0L,
            limiting: PortableDataArea? = null,
            areas: Map<PortableDataArea, Long> = emptyAreas,
            required: Long = 0L,
            available: Long = 0L
        ) = PortableDataCapacityReport(
            status, request.operation, available, required, projected,
            remaining, limiting, areas.toMap(), reasons.toList()
        )

        if (request.freeBytes < 0L || request.requiredPayloadBytes < 0L ||
            request.temporaryOverheadBytes < 0L || request.safetyReserveBytes < 0L ||
            request.currentDataBytes < 0L || request.observedAtMillis < 0L ||
            request.nowMillis < 0L || request.maxSnapshotAgeMillis < 0L ||
            request.dataBudgetBytes !in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES ||
            request.additionalBytesByArea.values.any { it < 0L } ||
            request.largestEntryBytesByArea.values.any { it < 0L }) {
            return result(PortableDataCapacityStatus.INVALID_REQUEST,
                listOf("Les capacités, quotas et volumes doivent être non négatifs et cohérents."))
        }
        if (request.observedAtMillis > request.nowMillis ||
            request.nowMillis - request.observedAtMillis > request.maxSnapshotAgeMillis) {
            return result(PortableDataCapacityStatus.STALE_SNAPSHOT,
                listOf("La mesure de stockage est trop ancienne; un nouveau relevé est nécessaire."))
        }

        val required = safeAdd(request.requiredPayloadBytes, request.temporaryOverheadBytes)
            ?: return result(PortableDataCapacityStatus.INVALID_REQUEST,
                listOf("Débordement lors du calcul du volume requis."))
        val available = (request.freeBytes - request.safetyReserveBytes).coerceAtLeast(0L)

        val areaTotals = linkedMapOf<PortableDataArea, Long>()
        var projected = request.currentDataBytes
        for (area in PortableDataArea.entries) {
            val addition = request.additionalBytesByArea[area] ?: 0L
            val total = safeAdd(addition, 0L)
                ?: return result(PortableDataCapacityStatus.INVALID_REQUEST,
                    listOf("Volume invalide pour la zone ${area.directory}."))
            val largestEntry = request.largestEntryBytesByArea[area] ?: 0L
            if (largestEntry > area.maxEntryBytes) {
                return result(PortableDataCapacityStatus.AREA_QUOTA_EXCEEDED,
                    listOf("Un fichier entrant dans ${area.directory} dépasse le quota par entrée."),
                    limiting = area, areas = areaTotals, required = required, available = available)
            }
            areaTotals[area] = total
            projected = safeAdd(projected, addition)
                ?: return result(PortableDataCapacityStatus.INVALID_REQUEST,
                    listOf("Débordement du volume total projeté."),
                    areas = areaTotals, required = required, available = available)
        }

        if (projected > request.dataBudgetBytes) {
            return result(PortableDataCapacityStatus.DATA_BUDGET_EXCEEDED,
                listOf("Le volume ORION projeté dépasse le budget data/ configuré."),
                projected, (request.dataBudgetBytes - request.currentDataBytes).coerceAtLeast(0L),
                areas = areaTotals, required = required, available = available)
        }
        if (required > available) {
            return result(PortableDataCapacityStatus.INSUFFICIENT_FREE_SPACE,
                listOf("L'opération ne préserverait pas la réserve libre de sécurité."),
                projected, request.dataBudgetBytes - projected,
                areas = areaTotals, required = required, available = available)
        }
        return result(PortableDataCapacityStatus.READY,
            listOf("Capacité estimée suffisante; recontrôler l'espace juste avant l'écriture."),
            projected, request.dataBudgetBytes - projected,
            areas = areaTotals, required = required, available = available)
    }

    private fun safeAdd(left: Long, right: Long): Long? =
        if (left < 0L || right < 0L || left > Long.MAX_VALUE - right) null else left + right
}
