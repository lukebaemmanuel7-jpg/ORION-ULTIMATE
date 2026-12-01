import com.orion.assistant.core.*

fun main() {
    var captured: OrionModelRequest? = null
    val gateway = object : OrionModelGateway {
        override fun generate(request: OrionModelRequest): OrionModelResult {
            captured = request
            return OrionModelResult(" Réponse de test ", "fake-provider", "fake-model")
        }
    }
    val knowledge = object : OrionKnowledgeRepository {
        override fun search(query: String, limit: Int) =
            listOf(OrionKnowledgeItem("document local", "contenu vérifié", "local"))
    }
    val core = OrionCore(
        modelGateway = gateway,
        knowledgeRepository = knowledge,
        maxHistoryMessages = 3,
        maxCharactersPerMessage = 4,
        maxContextCharacters = 6
    )
    val history = listOf(
        OrionConversationTurn(OrionTurnRole.USER, "ancien"),
        OrionConversationTurn(OrionTurnRole.ASSISTANT, "plus vieux"),
        OrionConversationTurn(OrionTurnRole.USER, "123456"),
        OrionConversationTurn(OrionTurnRole.ASSISTANT, "abcd")
    )

    val reply = core.respond("  question   test ", history)
    check(reply.state == OrionReplyState.MODEL_ANSWER)
    check(reply.text == "Réponse de test")
    check(reply.provider == "fake-provider")
    check(captured?.userMessage == "question test")
    check(captured!!.conversation.size <= 3)
    check(captured!!.conversation.sumOf { it.content.length } <= 6)
    check(captured!!.knowledge.size == 1)

    var onlineSearchCalled = false
    val webCore = OrionCore(
        modelGateway = gateway,
        searchProvider = object : OrionSearchProvider {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                onlineSearchCalled = true
                return listOf(OrionKnowledgeItem("Source web", "Résultat distant", "https://example.test/source"))
            }
        }
    )
    webCore.respond("question sans connaissance locale", emptyList())
    check(onlineSearchCalled)
    check(captured!!.knowledge.any { it.source == "https://example.test/source" })
    onlineSearchCalled = false
    webCore.respond("bonjour", emptyList())
    check(!onlineSearchCalled)

    var firstProviderCalls = 0
    val unifiedSearch = OrionUnifiedSearchEngine(
        providers = listOf(
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                    firstProviderCalls++
                    return listOf(
                        OrionKnowledgeItem("Télécommunication", "Transmission d'informations à distance", "https://example.test/telecom"),
                        OrionKnowledgeItem("Réseaux", "Communication entre appareils", "https://example.test/networks")
                    )
                }
            },
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
                    listOf(OrionKnowledgeItem("Doublon", "Même source", "https://example.test/telecom#section"))
            },
            object : OrionSearchProvider {
                override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
                    error("source indisponible")
            }
        ),
        timeoutMillis = 1_000,
        cacheTtlMillis = 30_000
    )
    try {
        val firstResults = unifiedSearch.search("télécommunication distance", 5)
        check(firstResults.size == 2)
        check(firstResults.first().title == "Télécommunication")
        check(unifiedSearch.search("télécommunication distance", 5).size == 2)
        check(firstProviderCalls == 1)
    } finally {
        unifiedSearch.close()
    }

    val unavailable = OrionCore(UnavailableOrionModelGateway)
        .respond("bonjour", emptyList())
    check(unavailable.state == OrionReplyState.MODEL_UNAVAILABLE)
    check(unavailable.text.contains("aucun modèle"))

    val empty = OrionCore(UnavailableOrionModelGateway).respond("   ", emptyList())
    check(empty.state == OrionReplyState.EMPTY_INPUT)

    val failingGateway = object : OrionModelGateway {
        override fun generate(request: OrionModelRequest): OrionModelResult? =
            error("provider failure")
    }
    check(OrionCore(failingGateway).respond("test", emptyList()).state == OrionReplyState.PROVIDER_ERROR)


    val dataRoot = java.nio.file.Files.createTempDirectory("orion-data-test").toFile()
    try {
        val store = OrionFileDataStore(dataRoot)
        val learningRoot = java.nio.file.Files.createTempDirectory("orion-learning-test").toFile()
        try {
            val learningStore = OrionFileDataStore(learningRoot)
            val learningCore = OrionCore(
                modelGateway = gateway,
                knowledgeRepository = learningStore.knowledgeRepository,
                searchProvider = object : OrionSearchProvider {
                    override fun search(query: String, limit: Int) =
                        listOf(OrionKnowledgeItem("Donnée web", "contenu acquis utile", "https://example.test/learned"))
                }
            )
            learningCore.respond("contenu acquis utile", emptyList())
            check(learningStore.knowledgeRepository.search("contenu acquis", 5).single().source == "https://example.test/learned")
        } finally {
            learningRoot.deleteRecursively()
        }
        check(store.remember("Préférence", "Répondre en français", "test"))
        check(!store.remember("Préférence", "Répondre en français", "test"))
        check(store.learn("Télécommunication", "Transmission d'informations à distance", "test-source"))
        check(store.memoryRepository.search("français", 5).size == 1)
        check(store.knowledgeRepository.search("transmission information", 5).size == 1)
        check(store.memoryRepository.search("télécommunication", 5).isEmpty())
        val reopened = OrionFileDataStore(dataRoot)
        check(reopened.counts() == (1 to 1))
        check(reopened.listMemory().single().content == "Répondre en français")
        check(reopened.listKnowledge().single().source == "test-source")
        check(reopened.knowledgeRepository.search("distance", 5).single().source == "test-source")

        val savedTurns = listOf(
            "MOI: Bonjour ORION",
            "ORION: Réponse avec accents — et plusieurs lignes\\nDeuxième ligne",
            "MOI: 你好"
        )
        check(reopened.saveConversationHistory(savedTurns))
        val afterRestart = OrionFileDataStore(dataRoot)
        check(afterRestart.loadConversationHistory() == savedTurns)
        check(afterRestart.saveConversationHistory(savedTurns, limit = 2))
        check(afterRestart.loadConversationHistory() == savedTurns.takeLast(2))
        check(afterRestart.clearConversationHistory())
        check(afterRestart.loadConversationHistory().isEmpty())

        check(reopened.clearKnowledge())
        check(reopened.counts() == (1 to 0))
    } finally {
        dataRoot.deleteRecursively()
    }

    println("PASS: CORE, DATA persistante, consultation/effacement mémoire et connaissances, apprentissage automatique de résultats sourcés, recherche web de repli, moteur multi-source, classement, déduplication, cache, modèle et gestion des erreurs")
}
