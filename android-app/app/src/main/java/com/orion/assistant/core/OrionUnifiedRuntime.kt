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

    data class Status(
        val nativeLibraryAvailable: Boolean,
        val modelInstalled: Boolean,
        val modelName: String?
    )

    fun status(): Status {
        val file = models.activeFile()
        return Status(LlamaCppBridge.available, file != null, file?.name)
    }

    fun importModel(uri: Uri) = models.import(uri)

    fun respond(message: String): String {
        val input = message.trim().take(4000)
        if (input.isBlank()) return "Je n'ai reçu aucun message."

        val generated = runCatching {
            if (!LlamaCppBridge.available || !LlamaCppBridge.shared.ensureLoaded(models, 768)) {
                return@runCatching null
            }
            val history = fallback.conversationHistory(8).takeLast(8).joinToString("\n")
            val prompt = buildString {
                append("<|im_start|>system\n")
                append("Tu es O.R.I.O.N., assistant personnel francophone, calme, précis et utile. ")
                append("Réponds naturellement, distingue les faits des incertitudes et n'invente pas.\n")
                append("<|im_end|>\n")
                if (history.isNotBlank()) append(history).append("\n")
                append("<|im_start|>user\n").append(input).append("\n")
                append("<|im_end|>\n<|im_start|>assistant\n")
            }
            LlamaCppBridge.shared.generate(prompt, 120).trim()
                .takeIf { it.isNotBlank() && !it.startsWith("[ORION]") }
        }.getOrNull()

        val answer = generated ?: fallback.respond(input)
        fallback.saveConversationEntry("MOI: " + input)
        fallback.saveConversationEntry("ORION: " + answer)
        return answer
    }

    fun recentConversation(limit: Int = 100): List<String> =
        fallback.conversationHistory(limit.coerceIn(1, 200))

    fun clearConversation(): Int = fallback.clearConversationHistory()
}
