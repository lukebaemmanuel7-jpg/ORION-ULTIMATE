package com.orion.assistant.core

/**
 * Relations are references only: deleting a record never implicitly deletes another record.
 * The graph remains portable because every edge uses stable memory IDs.
 */
enum class MemoryRelationType {
    SUPPORTS, CONTRADICTS, DERIVED_FROM, MENTIONS, DUPLICATES, RELATED_TO
}

data class MemoryRelation(
    val fromId: String,
    val toId: String,
    val type: MemoryRelationType,
    val confidencePermille: Int = 1000,
    val createdAtEpochMillis: Long
)

sealed class MemoryGraphResult {
    data class Accepted(val relation: MemoryRelation) : MemoryGraphResult()
    data class Rejected(val reason: String) : MemoryGraphResult()
}

/** Pure bounded graph validator; persistence is delegated to the repository owning graph data. */
object UniversalMemoryGraphPolicy {
    private val idPattern = Regex("[a-f0-9]{32}")

    fun validate(
        relation: MemoryRelation,
        existingIds: Set<String>,
        existingRelations: Collection<MemoryRelation>,
        maxRelations: Int = 100_000
    ): MemoryGraphResult {
        if (!idPattern.matches(relation.fromId) || !idPattern.matches(relation.toId))
            return MemoryGraphResult.Rejected("Identifiant de mémoire invalide.")
        if (relation.fromId == relation.toId)
            return MemoryGraphResult.Rejected("Une relation ne peut pas pointer vers elle-même.")
        if (relation.fromId !in existingIds || relation.toId !in existingIds)
            return MemoryGraphResult.Rejected("Une extrémité de relation est absente.")
        if (relation.confidencePermille !in 0..1000 || relation.createdAtEpochMillis < 0)
            return MemoryGraphResult.Rejected("Métadonnées de relation invalides.")
        if (maxRelations !in 1..1_000_000 || existingRelations.size >= maxRelations)
            return MemoryGraphResult.Rejected("Quota de relations atteint.")
        if (existingRelations.any {
                it.fromId == relation.fromId && it.toId == relation.toId && it.type == relation.type
            }) return MemoryGraphResult.Rejected("Cette relation existe déjà.")
        return MemoryGraphResult.Accepted(relation)
    }

    /** Returns only edges whose endpoints survive; it never mutates the source collection. */
    fun retainValidEdges(relations: Collection<MemoryRelation>, survivingIds: Set<String>): List<MemoryRelation> =
        relations.filter {
            it.fromId != it.toId && it.fromId in survivingIds && it.toId in survivingIds &&
                it.confidencePermille in 0..1000 && it.createdAtEpochMillis >= 0
        }.distinctBy { Triple(it.fromId, it.toId, it.type) }
            .sortedWith(compareBy<MemoryRelation> { it.fromId }.thenBy { it.toId }.thenBy { it.type.name })
}

data class MemoryRetentionPolicy(
    val nowEpochMillis: Long,
    val minimumAgeMillis: Long,
    val maximumRecords: Int,
    val keepLatestPerDomain: Int = 0,
    val pinnedIds: Set<String> = emptySet(),
    val protectedDomains: Set<MemoryDomain> = setOf(MemoryDomain.PERSONAL),
    val requireExplicitApproval: Boolean = true
)

data class MemoryRetentionPlan(
    val keepIds: Set<String>,
    val candidateIds: List<String>,
    val blockedReasons: Map<String, String>,
    val requiresExplicitApproval: Boolean,
    val sourceRecordCount: Int
)

/**
 * Retention is planning-only. It never deletes; callers must display the exact IDs,
 * obtain approval, re-read records and re-plan immediately before deletion.
 */
object UniversalMemoryRetentionPlanner {
    fun plan(records: Collection<MemoryRecord>, policy: MemoryRetentionPolicy): MemoryRetentionPlan {
        require(policy.nowEpochMillis >= 0 && policy.minimumAgeMillis >= 0)
        require(policy.maximumRecords >= 0 && policy.maximumRecords <= 1_000_000)
        require(policy.keepLatestPerDomain >= 0 && policy.keepLatestPerDomain <= 100_000)
        require(records.size <= 1_000_000)
        val unique = records.distinctBy { it.id }
        require(unique.size == records.size) { "Duplicate memory IDs." }
        val newestByDomain = unique.groupBy { it.domain }.mapValues { (_, values) ->
            values.sortedWith(compareByDescending<MemoryRecord> { it.updatedAtEpochMillis }.thenBy { it.id })
                .take(policy.keepLatestPerDomain).map { it.id }.toSet()
        }
        val keep = LinkedHashSet<String>()
        val blocked = LinkedHashMap<String, String>()
        unique.forEach { record ->
            when {
                record.id in policy.pinnedIds -> { keep += record.id; blocked[record.id] = "PINNED" }
                record.domain in policy.protectedDomains -> { keep += record.id; blocked[record.id] = "PROTECTED_DOMAIN" }
                record.id in newestByDomain[record.domain].orEmpty() -> { keep += record.id; blocked[record.id] = "LATEST_PER_DOMAIN" }
            }
        }
        val eligible = unique.filter { it.id !in keep && it.updatedAtEpochMillis <= policy.nowEpochMillis &&
            policy.nowEpochMillis - it.updatedAtEpochMillis >= policy.minimumAgeMillis }
            .sortedWith(compareBy<MemoryRecord> { it.importance }
                .thenBy { it.updatedAtEpochMillis }.thenBy { it.id })
        val targetRemovals = (unique.size - policy.maximumRecords).coerceAtLeast(0)
        val selected = eligible.take(targetRemovals).map { it.id }
        eligible.drop(targetRemovals).forEach { blocked[it.id] = "WITHIN_RECORD_LIMIT" }
        unique.filter { it.id !in keep && it !in eligible }.forEach {
            blocked[it.id] = if (it.updatedAtEpochMillis > policy.nowEpochMillis) "FUTURE_TIMESTAMP" else "TOO_RECENT"
        }
        return MemoryRetentionPlan(
            keepIds = (unique.map { it.id }.toSet() - selected.toSet()),
            candidateIds = selected,
            blockedReasons = blocked,
            requiresExplicitApproval = policy.requireExplicitApproval && selected.isNotEmpty(),
            sourceRecordCount = records.size
        )
    }
}

data class MemoryTransferFilter(
    val domains: Set<MemoryDomain> = MemoryDomain.entries.toSet(),
    val includeIds: Set<String> = emptySet(),
    val excludeIds: Set<String> = emptySet(),
    val requiredTags: Set<String> = emptySet(),
    val updatedAfterEpochMillis: Long? = null,
    val updatedBeforeEpochMillis: Long? = null,
    val maximumRecords: Int = 10_000
)

data class MemoryTransferPlan(
    val selected: List<MemoryRecord>,
    val excludedCount: Int,
    val estimatedUtf8Bytes: Long
)

enum class MemoryImportDisposition { ADD, ALREADY_IDENTICAL, CONFLICT, EXCLUDED }

data class MemoryImportDecision(val incoming: MemoryRecord, val disposition: MemoryImportDisposition)

object UniversalMemorySelectiveTransferPlanner {
    fun planExport(records: Collection<MemoryRecord>, filter: MemoryTransferFilter): MemoryTransferPlan {
        require(filter.maximumRecords in 1..100_000)
        require(filter.updatedAfterEpochMillis == null || filter.updatedAfterEpochMillis >= 0)
        require(filter.updatedBeforeEpochMillis == null || filter.updatedBeforeEpochMillis >= 0)
        require(filter.updatedAfterEpochMillis == null || filter.updatedBeforeEpochMillis == null ||
            filter.updatedAfterEpochMillis <= filter.updatedBeforeEpochMillis)
        require(records.size <= 1_000_000)
        val selected = records.asSequence().filter { record ->
            record.domain in filter.domains &&
                (filter.includeIds.isEmpty() || record.id in filter.includeIds) &&
                record.id !in filter.excludeIds &&
                record.tags.containsAll(filter.requiredTags) &&
                (filter.updatedAfterEpochMillis == null || record.updatedAtEpochMillis >= filter.updatedAfterEpochMillis) &&
                (filter.updatedBeforeEpochMillis == null || record.updatedAtEpochMillis <= filter.updatedBeforeEpochMillis)
        }.sortedWith(compareBy<MemoryRecord> { it.domain.name }.thenBy { it.id })
            .take(filter.maximumRecords + 1).toList()
        require(selected.size <= filter.maximumRecords) { "Export record limit exceeded." }
        val allIds = records.map { it.id }.toSet()
        require(filter.includeIds.isEmpty() || allIds.containsAll(filter.includeIds)) { "Requested export ID is missing." }
        val bytes = selected.sumOf { record ->
            listOf(record.id, record.category, record.subject, record.content, record.source)
                .sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() } +
                record.tags.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() } + 128L
        }
        return MemoryTransferPlan(selected, records.size - selected.size, bytes)
    }

    /** Import is non-destructive: conflicts are reported and never overwritten by this planner. */
    fun planImport(incoming: Collection<MemoryRecord>, existing: Collection<MemoryRecord>): List<MemoryImportDecision> {
        require(incoming.size <= 100_000 && existing.size <= 1_000_000)
        val byId = existing.associateBy { it.id }
        require(byId.size == existing.size) { "Duplicate IDs in existing repository." }
        val incomingIds = HashSet<String>()
        return incoming.sortedBy { it.id }.map { record ->
            require(incomingIds.add(record.id)) { "Duplicate IDs in import bundle." }
            val current = byId[record.id]
            when {
                current == null -> MemoryImportDecision(record, MemoryImportDisposition.ADD)
                current == record -> MemoryImportDecision(record, MemoryImportDisposition.ALREADY_IDENTICAL)
                else -> MemoryImportDecision(record, MemoryImportDisposition.CONFLICT)
            }
        }
    }
}
