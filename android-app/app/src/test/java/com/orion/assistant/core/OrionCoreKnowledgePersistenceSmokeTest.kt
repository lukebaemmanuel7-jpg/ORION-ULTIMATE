package com.orion.assistant.core

import org.junit.Test

/**
 * Automated local JVM tests for CORE knowledge persistence.
 * Executed by Gradle's testDebugUnitTest task when the Android build environment is available.
 */
private class TestMemoryRepository : OrionMemoryRepository {
    override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
}
private class TestKnowledgeRepository(
    private val local: List<OrionKnowledgeItem> = emptyList()
) : OrionKnowledgeRepository {
    val saved = mutableListOf<OrionKnowledgeItem>()
    override fun search(query: String, limit: Int) = local
    override fun save(item: OrionKnowledgeItem): Boolean {
        saved += item
        return true
    }
}
private class TestSearchProvider(
    private val hits: List<OrionKnowledgeItem>
) : OrionSearchProvider {
    var lastRequestedLimit: Int? = null
    override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
        lastRequestedLimit = limit
        return hits.take(limit)
    }
}
private class TestModelGateway : OrionModelGateway {
    var lastRequest: OrionModelRequest? = null
    override fun generate(request: OrionModelRequest): OrionModelResult {
        lastRequest = request
        return OrionModelResult("OK", "smoke-test")
    }
}
private fun verify(condition: Boolean, label: String) {
    check(condition) { "FAIL: $label" }
    println("PASS — $label")
}
class OrionCoreKnowledgePersistenceSmokeTest {
    @Test
    fun knowledgePersistenceAndRetrievalFallback() {
    val duplicateA = OrionKnowledgeItem("Page", "Texte A", "https://EXAMPLE.com:443/a#part1")
    val duplicateB = OrionKnowledgeItem("Page duplicate", "Texte B", "https://example.com/a#part2")
    val unique = OrionKnowledgeItem("Autre page", "Texte C", "https://example.org/B?Key=Value")
    val invalid = OrionKnowledgeItem(" ", "Sans titre", "https://bad.example/")
    val repository = TestKnowledgeRepository()
    val gateway = TestModelGateway()
    val reply = OrionCore(
        gateway, TestMemoryRepository(), repository,
        retrievalLimit = 5,
        searchProvider = TestSearchProvider(listOf(duplicateA, duplicateB, unique, invalid)),
        onlineSearchAllowed = { true }
    ).respond("explique la télécommunication", emptyList())

    verify(reply.references.size == 2, "sources dupliquées et entrées invalides exclues")
    verify(repository.saved.size == 2, "seules les références retenues sont sauvegardées")
    verify(gateway.lastRequest?.knowledge?.size == 2, "le modèle reçoit les références dédupliquées")

    val localRepository = TestKnowledgeRepository(listOf(duplicateA))
    OrionCore(
        TestModelGateway(), TestMemoryRepository(), localRepository,
        retrievalLimit = 5,
        searchProvider = TestSearchProvider(listOf(duplicateB, unique)),
        onlineSearchAllowed = { true }
    ).respond("question détaillée", emptyList())
    verify(
        localRepository.saved.size == 1 && localRepository.saved.single() == unique,
        "une source déjà présente localement n'est pas sauvegardée deux fois"
    )

    val limitedRepository = TestKnowledgeRepository()
    OrionCore(
        TestModelGateway(), TestMemoryRepository(), limitedRepository,
        retrievalLimit = 1,
        searchProvider = TestSearchProvider(listOf(duplicateA, unique)),
        onlineSearchAllowed = { true }
    ).respond("question détaillée", emptyList())
    verify(
        limitedRepository.saved.size == 1 && limitedRepository.saved.single() == duplicateA,
        "la limite de récupération s'applique avant sauvegarde"
    )

    val noUrlRepository = TestKnowledgeRepository()
    OrionCore(
        TestModelGateway(), TestMemoryRepository(), noUrlRepository,
        retrievalLimit = 5,
        searchProvider = TestSearchProvider(
            listOf(
                OrionKnowledgeItem("A", "Texte", null),
                OrionKnowledgeItem("a", "Texte", null)
            )
        ),
        onlineSearchAllowed = { true }
    ).respond("question détaillée", emptyList())
    verify(noUrlRepository.saved.size == 1, "éléments sans URL dédupliqués par titre et contenu")

    val malformedSourceRepository = TestKnowledgeRepository()
    val malformedSourceReply = OrionCore(
        TestModelGateway(), TestMemoryRepository(), malformedSourceRepository,
        retrievalLimit = 5,
        searchProvider = TestSearchProvider(
            listOf(
                OrionKnowledgeItem("Source invalide", "Contenu non fiable", "http://insecure.example/page"),
                OrionKnowledgeItem("Source invalide 2", "Autre contenu", "https://localhost/private"),
                unique
            )
        ),
        onlineSearchAllowed = { true }
    ).respond("question détaillée", emptyList())
    verify(
        malformedSourceReply.references == listOf(unique) &&
            malformedSourceRepository.saved == listOf(unique),
        "les URL non HTTPS et les hôtes locaux sont rejetés sans bloquer les sources valides"
    )

    val caseRepository = TestKnowledgeRepository()
    OrionCore(
        TestModelGateway(), TestMemoryRepository(), caseRepository,
        retrievalLimit = 5,
        searchProvider = TestSearchProvider(
            listOf(
                OrionKnowledgeItem("A", "Texte", "https://example.org/Path?Case=UP"),
                OrionKnowledgeItem("B", "Texte différent", "https://example.org/path?Case=UP")
            )
        ),
        onlineSearchAllowed = { true }
    ).respond("question détaillée", emptyList())
    verify(caseRepository.saved.size == 2, "la casse du chemin URL reste significative")

    val invalidLocalHits = listOf(
        OrionKnowledgeItem(" ", "Entrée locale invalide", "https://local.example/1"),
        OrionKnowledgeItem(" ", "Autre entrée locale invalide", "https://local.example/2")
    )
    val invalidLocalRepository = TestKnowledgeRepository(invalidLocalHits)
    val onlineFallback = TestSearchProvider(listOf(unique))
    val invalidLocalReply = OrionCore(
        TestModelGateway(), TestMemoryRepository(), invalidLocalRepository,
        retrievalLimit = 2,
        searchProvider = onlineFallback,
        onlineSearchAllowed = { true }
    ).respond("question détaillée", emptyList())
    verify(
        onlineFallback.lastRequestedLimit == 2 && invalidLocalReply.references == listOf(unique),
        "résultats locaux invalides ou dupliqués ne bloquent pas la recherche Web"
    )
    verify(
        invalidLocalRepository.saved == listOf(unique),
        "seul le résultat Web valide est ajouté après des résultats locaux invalides"
    )
}
}
