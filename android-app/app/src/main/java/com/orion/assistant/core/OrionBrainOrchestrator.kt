package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Point d'entrée commun des moteurs ORION.
 * Le mode de base fonctionne sans Termux ni réseau.
 */
class OrionBrainOrchestrator(context: Context) {
    private val appContext = context.applicationContext
    val memory = OrionMemoryEngine(appContext)
    val knowledge = OrionKnowledgeEngine(appContext)
    val models = OrionModelManager(appContext)
    val security = OrionSecurityGate(appContext)
    val commands = OrionCommandEngine()

    data class Reply(
        val text: String,
        val action: OrionCommandEngine.ParsedCommand? = null,
        val requiresConfirmation: Boolean = false
    )

    fun process(userText: String): Reply {
        val input = userText.trim()
        if (input.isEmpty()) return Reply("Je n'ai reçu aucun message.")

        memory.addMessage("user", input)
        val parsed = commands.parse(input)
        val protectedIntent = parsed.type in setOf(
            OrionCommandEngine.IntentType.OPEN_MEMORY,
            OrionCommandEngine.IntentType.REMEMBER,
            OrionCommandEngine.IntentType.LEARN_KNOWLEDGE,
            OrionCommandEngine.IntentType.SEARCH_KNOWLEDGE
        )
        if (protectedIntent && security.isConfigured() && !security.isAuthenticated) {
            val lockedReply = Reply("Accès protégé. Ouvre Paramètres > Protection des données et déverrouille ORION avant de consulter ou modifier les données privées.")
            memory.addMessage("assistant", lockedReply.text)
            return lockedReply
        }
        val reply = when (parsed.type) {
            OrionCommandEngine.IntentType.OPEN_SETTINGS ->
                Reply("Je prépare l'ouverture des paramètres.", parsed)
            OrionCommandEngine.IntentType.OPEN_MODULES ->
                Reply("Je prépare l'affichage des modules.", parsed)
            OrionCommandEngine.IntentType.OPEN_CHAT ->
                Reply("La messagerie est déjà disponible.", parsed)
            OrionCommandEngine.IntentType.OPEN_VOICE ->
                Reply("Ouverture de l'assistant vocal.", parsed)
            OrionCommandEngine.IntentType.OPEN_DOCUMENTS ->
                Reply("Ouverture de la bibliothèque documentaire.", parsed)
            OrionCommandEngine.IntentType.OPEN_INTELLIGENCE ->
                Reply("Affichage de l'état de l'intelligence locale.", parsed)
            OrionCommandEngine.IntentType.OPEN_MEMORY ->
                Reply("La mémoire personnelle contient ${memory.facts().size} information(s). La base de connaissances contient ${knowledge.count()} entrée(s).", parsed)
            OrionCommandEngine.IntentType.STOP_SPEECH ->
                Reply("D'accord. J'interromps la synthèse vocale.", parsed)
            OrionCommandEngine.IntentType.WEB_SEARCH ->
                Reply("Je peux lancer une recherche dans le navigateur pour : ${parsed.argument}", parsed, true)
            OrionCommandEngine.IntentType.REMEMBER -> {
                val value = parsed.argument
                if (value.isBlank()) Reply("Précise l'information à mémoriser.")
                else {
                    memory.remember(value.take(100), value)
                    Reply("Information enregistrée dans la mémoire personnelle locale.")
                }
            }
            OrionCommandEngine.IntentType.LEARN_KNOWLEDGE -> {
                val parts = parsed.argument.split("\n", limit = 2)
                if (parts.size != 2 || !knowledge.learn(parts[0], parts[1])) {
                    Reply("Format attendu : apprends que Titre = contenu.")
                } else {
                    Reply("Connaissance enregistrée localement : ${parts[0]}.")
                }
            }
            OrionCommandEngine.IntentType.SEARCH_KNOWLEDGE -> {
                val matches = knowledge.search(parsed.argument)
                if (matches.isEmpty()) Reply("Je n'ai rien trouvé dans ma base de connaissances locale.")
                else Reply(matches.joinToString("\n") { "• ${it.title} : ${it.content.take(500)}" })
            }
            OrionCommandEngine.IntentType.UNKNOWN -> answerLocally(input)
        }
        memory.addMessage("assistant", reply.text)
        return reply
    }

    private fun answerLocally(input: String): Reply {
        val canReadPrivateData = !security.isConfigured() || security.isAuthenticated
        val remembered = if (canReadPrivateData) memory.searchFacts(input) else emptyList()
        if (remembered.isNotEmpty()) {
            return Reply("Voici ce que ma mémoire personnelle contient :\n" +
                remembered.joinToString("\n") { "• ${it.key} : ${it.value}" })
        }

        val learned = if (canReadPrivateData) knowledge.search(input, limit = 3) else emptyList()
        if (learned.isNotEmpty()) {
            return Reply("Voici les éléments pertinents de ma base locale :\n" +
                learned.joinToString("\n") { "• ${it.title} : ${it.content.take(500)}" })
        }

        val text = java.text.Normalizer.normalize(input.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("^(?:(?:hey|ok|salut|bonjour|bonsoir)\\s+)?orion[,:\\s-]*"), "")
            .trim()
        val answer = when {
            text.matches(Regex("^(salut|bonjour|bonsoir|coucou|hello|hey)(\\b.*)?$")) ->
                "Bonjour. ORION est disponible. Que souhaites-tu faire ?"
            "reveille-toi" in text || "reveille toi" in text || "tu es la" in text ->
                "Présent. Systèmes locaux disponibles, en attente de vos instructions."
            "qui es-tu" in text || "présente-toi" in text ->
                "Je suis O.R.I.O.N., Omniscient Responsive Information & Operations Network. Mon architecture locale est en cours d'intégration."
            "heure" in text || "quelle heure" in text ->
                "Il est actuellement " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(java.util.Date()) + "."
            "date" in text || "quel jour" in text || "on est quel jour" in text ->
                "Nous sommes le " + java.text.SimpleDateFormat("EEEE d MMMM yyyy", java.util.Locale.FRANCE).format(java.util.Date()) + "."
            "merci" in text ->
                "Avec plaisir. Je reste disponible."
            "que sais-tu" in text || "quelle information" in text ->
                "Je peux consulter ma mémoire personnelle et ma base de connaissances locale. Le modèle génératif et la recherche web restent à connecter."
            else ->
                "J'ai compris ta demande, mais mon moteur de génération IA n'est pas encore branché. Je peux déjà gérer la mémoire, les connaissances locales et les intentions simples."
        }
        return Reply(answer)
    }

    /** Ouvre le navigateur uniquement après confirmation explicite de l'interface. */
    fun launchWebSearch(query: String): Boolean {
        if (query.isBlank()) return false
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { appContext.startActivity(intent); true }.getOrDefault(false)
    }

    fun dataDirectory() = memory.storageDirectory()
}
