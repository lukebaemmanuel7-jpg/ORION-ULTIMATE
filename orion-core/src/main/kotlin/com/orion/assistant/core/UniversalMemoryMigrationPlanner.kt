package com.orion.assistant.core

/** A migration decision never deletes or mutates the source record. */
enum class MemoryMigrationAction { IMPORT, ALREADY_PRESENT, CONFLICT, INVALID }

data class MemoryMigrationItem(
    val sourceId: String,
    val action: MemoryMigrationAction,
    val targetId: String? = null,
    val reason: String = ""
)

data class MemoryMigrationPlan(
    val items: List<MemoryMigrationItem>,
    val importCount: Int,
    val alreadyPresentCount: Int,
    val conflictCount: Int,
    val invalidCount: Int
)

/**
 * Pure, deterministic preflight for legacy-to-universal memory migration.
 * Callers must review conflicts and execute IMPORT items through the target
 * repository; this planner never writes, deletes, or rewrites either side.
 */
object UniversalMemoryMigrationPlanner {
    fun plan(
        sourceRecords: List<MemoryRecord>,
        targetRecords: List<MemoryRecord>
    ): MemoryMigrationPlan {
        val targetById = targetRecords.associateBy { it.id }
        val targetByFingerprint = targetRecords.groupBy { it.domain to it.fingerprint }
        val seenSource = HashSet<String>()
        val items = sourceRecords.sortedWith(compareBy<MemoryRecord> { it.domain.name }.thenBy { it.id })
            .map { source ->
                when {
                    !valid(source) -> MemoryMigrationItem(source.id, MemoryMigrationAction.INVALID, reason = "Enregistrement source invalide.")
                    !seenSource.add(source.id) -> MemoryMigrationItem(source.id, MemoryMigrationAction.CONFLICT, reason = "Identifiant dupliqué dans la source.")
                    targetById[source.id] != null && targetById[source.id] == source ->
                        MemoryMigrationItem(source.id, MemoryMigrationAction.ALREADY_PRESENT, source.id)
                    targetById[source.id] != null ->
                        MemoryMigrationItem(source.id, MemoryMigrationAction.CONFLICT, reason = "Identifiant cible déjà utilisé par un contenu différent.")
                    targetByFingerprint[source.domain to source.fingerprint].orEmpty().isNotEmpty() ->
                        MemoryMigrationItem(
                            source.id, MemoryMigrationAction.ALREADY_PRESENT,
                            targetByFingerprint[source.domain to source.fingerprint]!!.first().id,
                            "Même empreinte déjà présente dans le même domaine."
                        )
                    else -> MemoryMigrationItem(source.id, MemoryMigrationAction.IMPORT, source.id)
                }
            }
        return MemoryMigrationPlan(
            items = items,
            importCount = items.count { it.action == MemoryMigrationAction.IMPORT },
            alreadyPresentCount = items.count { it.action == MemoryMigrationAction.ALREADY_PRESENT },
            conflictCount = items.count { it.action == MemoryMigrationAction.CONFLICT },
            invalidCount = items.count { it.action == MemoryMigrationAction.INVALID }
        )
    }

    private fun valid(r: MemoryRecord): Boolean =
        r.id.matches(Regex("[a-f0-9]{32}")) &&
            r.fingerprint.matches(Regex("[a-f0-9]{64}")) &&
            r.category.isNotBlank() && r.category.length <= 50 &&
            r.subject.isNotBlank() && r.subject.length <= 300 &&
            r.content.isNotBlank() && r.content.length <= 10_000 &&
            r.source.length <= 1_000 && r.tags.size <= 32 &&
            r.tags.all { it.isNotBlank() && it.length <= 48 } &&
            r.createdAtEpochMillis >= 0 && r.updatedAtEpochMillis >= r.createdAtEpochMillis &&
            r.importance in 0..100
}
