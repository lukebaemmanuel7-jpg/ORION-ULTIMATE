package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Point d'entrée commun des moteurs ORION.
 * Mode autonome : mémoire + règles de base, sans Termux obligatoire.
 * Les moteurs GGUF et web peuvent être branchés progressivement derrière cette API.
 */
class OrionBrainOrchestrator(context: Context) {
    private val appContext = context.applicationContext
    val memory = OrionMemoryEngine(appContext)
    val models = OrionModelManager(appContext)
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
        val reply = when (parsed.type) {
            OrionCommandEngine.IntentType.OPEN_SETTINGS -> Reply("Je prépare l'ouverture des paramètres.", parsed)
            OrionCommandEngine.IntentType.OPEN_MODULES -> Reply("Je prépare l'affichage des modules.", parsed)
            OrionCommandEngine.IntentType.OPEN_CHAT -> Reply("La messagerie est déjà disponible.", parsed)
            OrionCommandEngine.IntentType.OPEN_MEMORY -> Reply("La mémoire locale contient ${memory.facts().size} information(s).", parsed)
            OrionCommandEngine.IntentType.STOP_SPEECH -> Reply("D'accord. La parole peut être interrompue.")
            OrionCommandEngine.IntentType.WEB_SEARCH -> Reply("Je peux lancer une recherche dans le navigateur pour : ${parsed.argument}", parsed, true)
            OrionCommandEngine.IntentType.REMEMBER -> {
                val value = parsed.argument
                if (value.isBlank()) Reply("Précise l'information à mémoriser.")
                else {
                    val key = value.take(64)
                    memory.remember(key, value)
                    Reply("Information enregistrée dans la mémoire locale.")
                }
            }
            OrionCommandEngine.IntentType.UNKNOWN -> answerLocally(input)
        }
        memory.addMessage("assistant", reply.text)
        return reply
    }

    private fun answerLocally(input: String): Reply {
        val text = input.lowercase(Locale.ROOT)
        val remembered = memory.searchFacts(input)
        if (remembered.isNotEmpty()) {
            return Reply("Voici ce que ma mémoire contient :\n" + remembered.joinToString("\n") { "• ${it.key} : ${it.value}" })
        }
        val answer = when {
            text.matches(Regex("^(salut|bonjour|bonsoir|coucou)(\\b.*)?$")) ->
                "Bonjour. ORION est disponible. Que souhaites-tu faire ?"
            "qui es-tu" in text || "présente-toi" in text ->
                "Je suis O.R.I.O.N., Omniscient Responsive Information & Operations Network. Mon architecture locale est en cours d'intégration."
            "heure" in text ->
                "Je peux accéder à l'heure du système lorsque le module de contexte Android sera connecté."
            "que sais-tu" in text || "quelle information" in text ->
                "Je peux consulter ma mémoire locale. Pour les connaissances générales, le moteur de recherche et le modèle local restent à connecter."
            else ->
                "J'ai compris ta demande, mais mon moteur de génération IA n'est pas encore branché. Je peux déjà gérer la mémoire locale et les intentions simples."
        }
        return Reply(answer)
    }

    /** Ouvre explicitement le navigateur après confirmation de l'interface. */
    fun launchWebSearch(query: String): Boolean {
        if (query.isBlank()) return false
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { appContext.startActivity(intent); true }.getOrDefault(false)
    }

    fun dataDirectory() = memory.storageDirectory()
}
