package com.orion.assistant.core

/**
 * One-shot, time-bounded confirmation for a targeted memory deletion.
 * A confirmation is valid only for the exact phrase and the currently pending target.
 */
class PendingMemoryDeletion(
    private val ttlMillis: Long = 120_000L
) {
    private data class Pending(val query: String, val createdAtEpochMillis: Long)
    private var pending: Pending? = null

    init { require(ttlMillis in 30_000L..600_000L) }

    @Synchronized
    fun request(query: String, nowEpochMillis: Long = System.currentTimeMillis()) {
        val clean = query.trim().take(300)
        require(clean.isNotBlank())
        pending = Pending(clean, nowEpochMillis.coerceAtLeast(0L))
    }

    @Synchronized
    fun confirm(command: String, nowEpochMillis: Long = System.currentTimeMillis()): String? {
        if (ConversationUnderstanding.normalize(command) != "confirmer la suppression") return null
        val current = pending ?: return null
        pending = null
        val now = nowEpochMillis.coerceAtLeast(0L)
        if (now < current.createdAtEpochMillis || now - current.createdAtEpochMillis > ttlMillis) return null
        return current.query
    }

    @Synchronized
    fun cancel(): Boolean {
        val existed = pending != null
        pending = null
        return existed
    }

    @Synchronized
    fun isPending(nowEpochMillis: Long = System.currentTimeMillis()): Boolean {
        val current = pending ?: return false
        val now = nowEpochMillis.coerceAtLeast(0L)
        if (now < current.createdAtEpochMillis || now - current.createdAtEpochMillis > ttlMillis) {
            pending = null
            return false
        }
        return true
    }
}
