package com.orion.assistant.core

import com.orion.assistant.OrionAiClient

/**
 * Prompt ChatML compact pour Qwen Instruct sur les téléphones à mémoire limitée.
 * Tout le contexte est placé dans le message système AVANT le marqueur assistant.
 * La question courante reste toujours le dernier message utilisateur.
 */
object LocalChatTemplate {
    private const val MAX_PROMPT_CHARS = 1_300
    private const val MAX_CURRENT_TURN_CHARS = 320
    private const val MAX_PREVIOUS_TURN_CHARS = 80
    private const val MAX_MEMORY_CHARS = 80
    private const val MAX_DOCUMENT_CHARS = 420
    private const val MAX_SELF_CONTEXT_CHARS = 240

    fun build(
        history: List<OrionAiClient.Turn>,
        memories: List<String> = emptyList(),
        retrievedContext: String? = null,
        selfContext: String = ""
    ): String {
        val currentIndex = history.indexOfLast { it.role == "user" }
        val current = history.getOrNull(currentIndex)?.content.orEmpty()
            .let { value ->
                if (value.length <= MAX_CURRENT_TURN_CHARS) value
                else value.take(220) + " … " + value.takeLast(97)
            }
        require(current.isNotBlank()) { "Aucune question utilisateur à transmettre au modèle local." }

        val previous = if (currentIndex > 0) {
            history.subList(0, currentIndex).asReversed()
                .firstOrNull { it.role == "assistant" || it.role == "user" }
        } else null
        val memory = memories.asSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .take(2).joinToString(" ; ").take(MAX_MEMORY_CHARS)
        val docs = retrievedContext.orEmpty().trim().take(MAX_DOCUMENT_CHARS)
        val self = selfContext.trim().take(MAX_SELF_CONTEXT_CHARS)

        fun make(includePrevious: Boolean, includeDocs: Boolean): String = buildString {
            append("<|im_start|>system\n")
            append("Tu es ORION, assistant francophone local sur Android. ")
            append("Réponds en français, utilement et directement à la question. ")
            append("N'invente ni faits ni actions. Si tu ignores, dis-le. ")
            append("Si des extraits documentaires sont fournis, cite leur source et leur page quand elles existent, et ne prétends pas qu'ils disent autre chose. ")
            if (memory.isNotBlank()) append("\nMémoire pertinente : ").append(memory)
            if (self.isNotBlank()) append("\nContexte ORION : ").append(self)
            if (includeDocs && docs.isNotBlank()) append("\nDocuments locaux : ").append(docs)
            append("<|im_end|>\n")
            if (includePrevious && previous != null) {
                val role = if (previous.role == "user") "user" else "assistant"
                append("<|im_start|>").append(role).append("\n")
                    .append(previous.content.takeLast(MAX_PREVIOUS_TURN_CHARS))
                    .append("<|im_end|>\n")
            }
            append("<|im_start|>user\n").append(current)
                .append("<|im_end|>\n<|im_start|>assistant\n")
        }

        val full = make(includePrevious = true, includeDocs = true)
        if (full.length <= MAX_PROMPT_CHARS) return full
        val compact = make(includePrevious = false, includeDocs = true)
        if (compact.length <= MAX_PROMPT_CHARS) return compact
        val minimal = make(includePrevious = false, includeDocs = false)
        return minimal.take(MAX_PROMPT_CHARS - 1) + "\n"
    }
}
