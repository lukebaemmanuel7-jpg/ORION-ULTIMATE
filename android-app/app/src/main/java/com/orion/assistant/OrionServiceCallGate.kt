package com.orion.assistant

import java.util.concurrent.atomic.AtomicInteger

/**
 * Prevents a timed-out service call that is still queued from starting later.
 * A call already in RUNNING state cannot be interrupted by its waiting caller.
 */
internal class OrionServiceCallGate {
    private val state = AtomicInteger(QUEUED)

    fun tryStart(): Boolean = state.compareAndSet(QUEUED, RUNNING)

    fun cancelIfQueued(): Boolean = state.compareAndSet(QUEUED, CANCELLED)

    fun finish() {
        state.compareAndSet(RUNNING, FINISHED)
    }

    private companion object {
        const val QUEUED = 0
        const val RUNNING = 1
        const val CANCELLED = 2
        const val FINISHED = 3
    }
}
