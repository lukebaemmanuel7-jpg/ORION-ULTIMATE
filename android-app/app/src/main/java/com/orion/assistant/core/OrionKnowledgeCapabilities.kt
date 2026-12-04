package com.orion.assistant.core

/**
 * Exposes the connected persistent knowledge repository through ORION CORE.
 * Search is read-only. Saving is a persistent write and requires explicit
 * confirmation at execution time as well as the host's WRITE_MEMORY grant.
 */
object OrionKnowledgeCapabilities {
    const val SEARCH_ID = "knowledge.search"
    const val SAVE_ID = "knowledge.save"

    fun register(
        registry: OrionCapabilityRegistry,
        repository: OrionKnowledgeRepository,
        maxResults: Int = 10,
        maxFieldCharacters: Int = 8_192
    ): Pair<Boolean, Boolean> {
        require(maxResults > 0)
        require(maxFieldCharacters > 0)

        val searchRegistered = registry.register(
            descriptor = OrionCapabilityDescriptor(
                id = SEARCH_ID,
                title = "Rechercher dans les connaissances persistantes d'ORION",
                requiredPermissions = setOf(OrionCapabilityPermission.READ_MEMORY)
            )
        ) { arguments ->
            val query = arguments["query"]?.trim().orEmpty()
            require(query.isNotEmpty()) { "Une requête de recherche est requise." }
            require(query.length <= maxFieldCharacters) { "Requête trop longue." }
            val requestedLimit = arguments["limit"]?.toIntOrNull() ?: 5
            require(requestedLimit in 1..maxResults) { "Limite de résultats invalide." }

            val hits = repository.search(query, requestedLimit).take(requestedLimit)
                .filter { it.title.isNotBlank() && it.content.isNotBlank() }
            buildMap {
                put("count", hits.size.toString())
                hits.forEachIndexed { index, item ->
                    put("item_${index}_title", item.title.take(maxFieldCharacters))
                    put("item_${index}_content", item.content.take(maxFieldCharacters))
                    item.source?.let { put("item_${index}_source", it.take(maxFieldCharacters)) }
                }
            }
        }

        val saveRegistered = registry.register(
            descriptor = OrionCapabilityDescriptor(
                id = SAVE_ID,
                title = "Enregistrer un élément dans les connaissances persistantes d'ORION",
                requiredPermissions = setOf(OrionCapabilityPermission.WRITE_MEMORY),
                destructive = true
            )
        ) { arguments ->
            val title = arguments["title"]?.trim().orEmpty()
            val content = arguments["content"]?.trim().orEmpty()
            val source = arguments["source"]?.trim()?.takeIf { it.isNotEmpty() }
            require(title.isNotEmpty() && content.isNotEmpty()) {
                "Le titre et le contenu sont obligatoires."
            }
            require(title.length <= maxFieldCharacters && content.length <= maxFieldCharacters) {
                "L'élément dépasse la taille autorisée."
            }
            require(source == null || source.length <= maxFieldCharacters) {
                "La source dépasse la taille autorisée."
            }
            val saved = repository.save(OrionKnowledgeItem(title, content, source))
            if (!saved) throw IllegalStateException("Le dépôt a refusé l'enregistrement.")
            mapOf("saved" to "true", "title" to title)
        }

        return searchRegistered to saveRegistered
    }
}
