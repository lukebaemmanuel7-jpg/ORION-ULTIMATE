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

    println("PASS: normalisation, contexte borné, récupération de connaissances, modèle, indisponibilité, entrée vide et panne fournisseur")
}
