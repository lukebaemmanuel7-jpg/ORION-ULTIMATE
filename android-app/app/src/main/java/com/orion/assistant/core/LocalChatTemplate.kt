package com.orion.assistant.core

import com.orion.assistant.OrionAiClient

/**
 * ORION adaptation of Jarvis Android's ChatTemplate approach.
 *
 * The current ORION JNI bridge uses llama.cpp b5600 but does not expose
 * llama_chat_apply_template yet, so this deliberately uses a conservative
 * ChatML fallback compatible with the Qwen instruct models already used by ORION.
 */
object LocalChatTemplate {
    private const val MAX_PROMPT_CHARS = 1_650
    private const val MAX_CURRENT_TURN_CHARS = 420
    private const val MAX_PREVIOUS_TURN_CHARS = 120
    private const val MAX_MEMORY_CHARS = 180

    fun build(
        history: List<OrionAiClient.Turn>,
        memories: List<String> = emptyList(),
        retrievedContext: String? = null
    ): String {
        val currentIndex = history.indexOfLast { it.role == "user" }
        val current = history.getOrNull(currentIndex)
            ?.content.orEmpty()
            .takeLast(MAX_CURRENT_TURN_CHARS)

        val previous = if (currentIndex > 0) {
            history.subList(0, currentIndex)
                .asReversed()
                .firstOrNull { it.role == "assistant" || it.role == "user" }
        } else null

        val memory = memories.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString(" ; ")
            .take(MAX_MEMORY_CHARS)

        val system = buildString {
            append("Tu es ORION, assistant IA francophone fonctionnant localement sur Android. ")
            append("Réponds en français, clairement et directement. ")
            append("Sois honnête si tu ne sais pas. N'affirme jamais avoir exécuté une action sans preuve.")
            if (memory.isNotBlank()) append("\nMémoire personnelle pertinente : ").append(memory)
            if (!retrievedContext.isNullOrBlank()) append("\n\nDocuments locaux pertinents :\n").append(retrievedContext.take(900))
        }

        val turns = buildString {
            append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
            if (previous != null) {
                val role = if (previous.role == "user") "user" else "assistant"
                append("<|im_start|>").append(role).append("\n")
                    .append(previous.content.takeLast(MAX_PREVIOUS_TURN_CHARS))
                    .append("<|im_end|>\n")
            }
            append("<|im_start|>user\n")
                .append(current)
                .append("<|im_end|>\n<|im_start|>assistant\n")
        }

        // Preserve the system instructions and the latest question if a future
        // change increases prompt size; trim only the optional previous context.
        if (turns.length <= MAX_PROMPT_CHARS) return turns
        return buildString {
            append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
            append("<|im_start|>user\n")
                .append(current.takeLast(260))
                .append("<|im_end|>\n<|im_start|>assistant\n")
        }
    }
}
