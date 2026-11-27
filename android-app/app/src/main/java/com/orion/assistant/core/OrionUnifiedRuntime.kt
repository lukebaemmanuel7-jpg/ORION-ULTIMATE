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
        if (input.isBlank()) return "Je n'ai reçu aucun message."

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
