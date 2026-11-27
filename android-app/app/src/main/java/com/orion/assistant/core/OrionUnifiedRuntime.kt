package com.orion.assistant.core

import android.content.Context
import android.net.Uri

/**
 * Façade locale unique : moteur déterministe chiffré + génération GGUF native.
 * Le réseau/Termux reste optionnel et n'est jamais requis pour démarrer l'APK.
 */
class OrionUnifiedRuntime(context: Context) {
    private val app = context.applicationContext
    private val fallback = NativeOrionEngine(app)
    private val models = GgufModelStore(app)
    private val commandEngine = OrionCommandEngine()
    private val knowledge = OrionKnowledgeEngine(app)
    private val webSearch = WebSearchClient()

    data class Status(
        val nativeLibraryAvailable: Boolean,
        val modelInstalled: Boolean,
        val modelName: String?,
        val safeMemoryHeadroom: Boolean
    )

    fun status(): Status {
        val file = models.activeFile()
        return Status(LlamaCppBridge.available, file != null, file?.name, file?.let { models.hasSafeMemoryHeadroom(it) } ?: false)
    }

    fun importModel(uri: Uri) = models.import(uri)

    fun respond(message: String): String {
        val input = message.trim().take(1200)
        if (input.isBlank()) return "Je n’ai reçu aucun message."

        // Traiter les commandes structurées avant le modèle génératif.
        val command = commandEngine.parse(input)
        when (command.type) {
            OrionCommandEngine.IntentType.REMEMBER -> return fallback.respond(input)
            OrionCommandEngine.IntentType.LEARN_KNOWLEDGE -> {
                val parts = command.argument.split("\\n", limit = 2)
                return if (parts.size == 2 && knowledge.learn(parts[0], parts[1])) {
                    "Connaissance enregistrée localement : " + parts[0] + "."
                } else "Format attendu : « apprends que Titre = contenu »."
            }
            OrionCommandEngine.IntentType.SEARCH_KNOWLEDGE -> {
                val matches = knowledge.search(command.argument, 5)
                return if (matches.isEmpty()) "Je n’ai rien trouvé dans mes connaissances locales."
                else matches.joinToString("\\n") { "• " + it.title + " : " + it.content.take(500) }
            }
            OrionCommandEngine.IntentType.WEB_SEARCH -> {
                val results = runCatching { webSearch.search(command.argument, 6) }.getOrDefault(emptyList())
                return if (results.isEmpty()) "La recherche Internet n’a retourné aucun résultat. Vérifie la connexion ou reformule la demande."
                else results.joinToString("\\n\\n") { "• " + it.title + "\\n" + it.snippet + "\\nSource : " + it.url }
            }
            else -> Unit
        }

        val generated = runCatching {
            if (!LlamaCppBridge.available || !LlamaCppBridge.shared.ensureLoaded(models, 768)) {
                return@runCatching null
            }
            val history = fallback.conversationHistory(4).takeLast(4).map { it.take(120) }.joinToString("\n")
            val prompt = buildString {
                append("<|im_start|>system\n")
                append("Tu es O.R.I.O.N., assistant personnel francophone, calme, précis et utile. ")
                append("Réponds naturellement, distingue les faits des incertitudes et n'invente pas.\n")
                append("<|im_end|>\n")
                if (history.isNotBlank()) append(history).append("\n")
                append("<|im_start|>user\n").append(input).append("\n")
                append("<|im_end|>\n<|im_start|>assistant\n")
            }
            LlamaCppBridge.shared.generate(prompt, 96).trim()
                .takeIf { it.isNotBlank() && !it.startsWith("[ORION]") }
        }.getOrNull()

        val answer = generated ?: fallback.respond(input)
        return answer
    }

    fun saveConversationEntry(entry: String): Long = fallback.saveConversationEntry(entry)

    fun recentConversation(limit: Int = 100): List<String> =
        fallback.conversationHistory(limit.coerceIn(1, 200))

    fun clearConversation(): Int = fallback.clearConversationHistory()

    fun personalMemoryEnabled(): Boolean = fallback.isPersonalMemoryEnabled()

    fun setPersonalMemoryEnabled(enabled: Boolean) = fallback.setPersonalMemoryEnabled(enabled)

    fun personalMemorySummary(): String = fallback.memorySummary()

    fun clearPersonalMemory(): Int = fallback.clearMemoryAfterConfirmation()
}
