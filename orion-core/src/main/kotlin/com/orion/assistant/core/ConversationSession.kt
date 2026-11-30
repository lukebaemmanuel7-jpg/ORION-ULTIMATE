package com.orion.assistant.core

/**
 * Bounded, in-memory dialogue state. It is session-scoped and deliberately does
 * not persist personal facts; durable memory remains the responsibility of the
 * explicit universal-memory repository.
 */
class ConversationSession(
    private val maxTurns: Int = 12,
    private val maxCharsPerTurn: Int = 2_000,
    private val clarificationTtlMillis: Long = 10 * 60 * 1_000L
) {
    data class Turn(val role: Role, val text: String, val timestampEpochMs: Long)
    enum class Role { USER, ASSISTANT }

    private val turns = ArrayDeque<Turn>()
    private var pendingClarification: PendingClarification? = null

    data class PendingClarification(
        val originalRequest: String,
        val question: String,
        val createdAtEpochMs: Long,
        val attempts: Int = 0
    )

    init {
        require(maxTurns in 2..40 && maxCharsPerTurn in 100..8_000)
        require(clarificationTtlMillis in 30_000L..3_600_000L)
    }

    @Synchronized fun add(role: Role, text: String, nowEpochMs: Long = System.currentTimeMillis()) {
        val clean = text.trim().take(maxCharsPerTurn)
        if (clean.isBlank()) return
        turns.addLast(Turn(role, clean, nowEpochMs.coerceAtLeast(0)))
        while (turns.size > maxTurns) turns.removeFirst()
    }

    @Synchronized fun recent(limit: Int = 8): List<Turn> =
        turns.toList().takeLast(limit.coerceIn(0, maxTurns))

    @Synchronized fun previousUserText(): String? =
        turns.lastOrNull { it.role == Role.USER }?.text

    @Synchronized fun previousAssistantText(): String? =
        turns.lastOrNull { it.role == Role.ASSISTANT }?.text

    @Synchronized fun beginClarification(request: String, question: String, nowEpochMs: Long = System.currentTimeMillis()) {
        pendingClarification = PendingClarification(request.take(maxCharsPerTurn), question.take(500), nowEpochMs.coerceAtLeast(0))
    }

    @Synchronized fun pending(nowEpochMs: Long = System.currentTimeMillis()): PendingClarification? {
        val current = pendingClarification ?: return null
        val now = nowEpochMs.coerceAtLeast(0L)
        if (now < current.createdAtEpochMs || now - current.createdAtEpochMs > clarificationTtlMillis) {
            pendingClarification = null
            return null
        }
        return current
    }

    @Synchronized fun appendClarification(answer: String, nowEpochMs: Long = System.currentTimeMillis()): String? {
        val pending = pending(nowEpochMs) ?: return null
        val clean = answer.trim().take(1_000)
        if (clean.isBlank()) return pending.question
        val combined = (pending.originalRequest + "\nPrécision utilisateur : " + clean).take(maxCharsPerTurn * 2)
        pendingClarification = null
        add(Role.USER, clean, nowEpochMs)
        return combined
    }

    @Synchronized fun cancelClarification(): Boolean {
        val existed = pendingClarification != null
        pendingClarification = null
        return existed
    }

    @Synchronized fun context(maxChars: Int = 2_000): String {
        require(maxChars in 100..8_000)
        val result = recent(8).joinToString("\n") {
            (if (it.role == Role.USER) "Utilisateur" else "ORION") + ": " + it.text
        }
        return result.takeLast(maxChars)
    }

    @Synchronized fun clear() {
        turns.clear()
        pendingClarification = null
    }
}
