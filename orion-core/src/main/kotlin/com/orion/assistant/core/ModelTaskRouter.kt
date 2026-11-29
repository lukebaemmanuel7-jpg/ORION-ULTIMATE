package com.orion.assistant.core

/**
 * Compatibility facade retained for existing callers. The richer offline
 * conversation analyzer is the single source of routing decisions.
 */
object ModelTaskRouter {
    fun route(text: String): ModelTask =
        ConversationUnderstanding.analyze(text).modelTask
}
