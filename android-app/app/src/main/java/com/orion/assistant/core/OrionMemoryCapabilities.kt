package com.orion.assistant.core

/** Host port for durable, structured memory writes. */
interface OrionStructuredMemoryWriter {
    fun remember(
        subject: String,
        predicate: String,
        value: String,
        content: String,
        source: String,
        confidence: Double = 0.8,
        tags: Set<String> = emptySet()
    ): OrionMemoryWriteResult
}

/** Permission-gated CORE tools over the shared structured memory repository. */
object OrionMemoryCapabilities {
    const val SEARCH_ID = "memory.search"
    const val REMEMBER_ID = "memory.remember"

    fun register(
        registry: OrionCapabilityRegistry,
        repository: OrionMemoryRepository,
        writer: OrionStructuredMemoryWriter,
        maxResults: Int = 10,
        maxFieldCharacters: Int = 8_192,
        universalCoordinator: UniversalMemoryCoordinator? = null,
        personalMemoryEnabled: () -> Boolean = { false }
    ): Pair<Boolean, Boolean> {
        require(maxResults > 0)
        require(maxFieldCharacters > 0)

        val searchRegistered = registry.register(
            descriptor = OrionCapabilityDescriptor(
                id = SEARCH_ID,
                title = "Rechercher dans la mémoire structurée ORION",
                requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY)
            )
        ) { arguments ->
            val query = arguments["query"]?.trim().orEmpty()
            require(query.isNotEmpty() && query.length <= maxFieldCharacters) {
                "Requête mémoire absente ou trop longue."
            }
            val limit = arguments["limit"]?.toIntOrNull() ?: 5
            require(limit in 1..maxResults) { "Limite de résultats mémoire invalide." }
            // The privacy switch governs reads as well as writes. A disabled
            // personal-memory setting must never leak PERSONAL records through search.
            val personalEnabled = personalMemoryEnabled()
            val allowedDomains = if (personalEnabled) {
                MemoryDomain.entries.toSet()
            } else {
                MemoryDomain.entries.filterNot { it == MemoryDomain.PERSONAL }.toSet()
            }
            val universalHits = universalCoordinator?.search(
                MemorySearchRequest(query = query, domains = allowedDomains, limit = limit)
            )
            val sourceHits = when {
                universalCoordinator != null -> universalHits.orEmpty().map { record ->
                    OrionKnowledgeItem(
                        title = "${record.subject} — ${record.category}",
                        content = record.content,
                        source = record.source
                    )
                }
                personalEnabled -> repository.search(query, limit)
                // The legacy repository has no domain metadata, so it cannot safely
                // exclude PERSONAL records. Fail closed until a scoped adapter exists.
                else -> emptyList()
            }
            val hits = sourceHits.filter {
                it.title.isNotBlank() && it.content.isNotBlank()
            }.take(limit)
            buildMap {
                put("count", hits.size.toString())
                hits.forEachIndexed { index, item ->
                    put("item_${index}_title", item.title.take(maxFieldCharacters))
                    put("item_${index}_content", item.content.take(maxFieldCharacters))
                    item.source?.let { put("item_${index}_source", it.take(maxFieldCharacters)) }
                }
            }
        }

        val rememberRegistered = registry.register(
            descriptor = OrionCapabilityDescriptor(
                id = REMEMBER_ID,
                title = "Mémoriser explicitement une information dans ORION",
                requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY),
                destructive = true
            )
        ) { arguments ->
            fun required(name: String): String =
                arguments[name]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Champ obligatoire absent : $name")
            val subject = required("subject")
            val predicate = required("predicate")
            val value = required("value")
            val content = required("content")
            val source = required("source")
            val confidence = arguments["confidence"]?.toDoubleOrNull() ?: 0.8
            require(confidence in 0.0..1.0) { "Niveau de confiance invalide." }
            val tags = arguments["tags"].orEmpty().split(',')
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            require(listOf(subject, predicate, value, content, source, *tags.toTypedArray())
                .all { it.length <= maxFieldCharacters }) {
                "Un champ mémoire dépasse la taille autorisée."
            }
            require(personalMemoryEnabled()) {
                "La mémoire personnelle est désactivée dans les réglages de confidentialité."
            }
            val result = writer.remember(
                subject, predicate, value, content, source, confidence, tags
            )
            mapOf(
                "relation" to result.relation.name.lowercase(),
                "fact_id" to result.storedFact.id,
                "conflict_count" to result.conflictingFactIds.size.toString(),
                "conflicting_fact_ids" to result.conflictingFactIds.joinToString(",")
            )
        }

        return searchRegistered to rememberRegistered
    }
}
