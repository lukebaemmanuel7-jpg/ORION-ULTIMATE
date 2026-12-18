package com.orion.assistant.core

/**
 * One-shot, time-bounded confirmation bound to immutable memory record IDs.
 * A confirmation never stores a search query that could resolve to different
 * records after the user has reviewed the deletion target.
 */
class PendingMemoryDeletion(
    private val ttlMillis: Long = 120_000L
) {
    private data class Pending(val recordIds: List<String>, val createdAtEpochMillis: Long)
    private var pending: Pending? = null

    init { require(ttlMillis in 30_000L..600_000L) }

    @Synchronized
    fun request(
        recordIds: Collection<String>,
        nowEpochMillis: Long = System.currentTimeMillis()
    ) {
        require(recordIds.isNotEmpty() && recordIds.size <= MAX_TARGETS)
        require(recordIds.all { ID_PATTERN.matches(it) })
        require(recordIds.toSet().size == recordIds.size) { "Duplicate deletion target IDs." }
        pending = Pending(recordIds.toList(), nowEpochMillis.coerceAtLeast(0L))
    }

    @Synchronized
    fun confirm(
        command: String,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): List<String>? {
        if (ConversationUnderstanding.normalize(command) != "confirmer la suppression") return null
        val current = pending ?: return null
        pending = null
        val now = nowEpochMillis.coerceAtLeast(0L)
        if (now < current.createdAtEpochMillis || now - current.createdAtEpochMillis > ttlMillis) return null
        return current.recordIds.toList()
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

    companion object {
        private const val MAX_TARGETS = 100
        private val ID_PATTERN = Regex("[a-f0-9]{32}")
    }
}
