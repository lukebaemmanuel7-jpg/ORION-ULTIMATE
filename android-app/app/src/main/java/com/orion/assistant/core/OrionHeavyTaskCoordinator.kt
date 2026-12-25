package com.orion.assistant.core

import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/** Process-wide gate: one active heavy operation and at most one waiting operation. */
class OrionHeavyTaskCoordinator {
    private companion object {
        const val MAX_WAITING_TASKS = 1
        val lock = ReentrantLock(true)
        val stateLock = Any()
        var activeTask: String? = null
        var waiting = 0
        var completed = 0L
        var failed = 0L
    }

    fun <T> execute(name: String, operation: () -> T): T {
        val taskName = name.trim().take(80).ifBlank { "unnamed" }
        val reentrant = lock.isHeldByCurrentThread
        var queued = false
        try {
            if (reentrant) {
                lock.lockInterruptibly()
            } else if (!lock.tryLock(0, TimeUnit.NANOSECONDS)) {
                synchronized(stateLock) {
                    if (waiting >= MAX_WAITING_TASKS) {
                        throw RejectedExecutionException("ORION CORE heavy-task queue is full.")
                    }
                    waiting += 1
                    queued = true
                }
                lock.lockInterruptibly()
            }
        } catch (interrupted: InterruptedException) {
            if (queued) synchronized(stateLock) { waiting = (waiting - 1).coerceAtLeast(0) }
            Thread.currentThread().interrupt()
            throw interrupted
        }
        val previous = synchronized(stateLock) {
            if (queued) waiting = (waiting - 1).coerceAtLeast(0)
            val current = activeTask
            activeTask = taskName
            current
        }
        try {
            val result = operation()
            synchronized(stateLock) { completed += 1 }
            return result
        } catch (failure: Throwable) {
            synchronized(stateLock) { failed += 1 }
            throw failure
        } finally {
            synchronized(stateLock) { activeTask = previous }
            lock.unlock()
        }
    }

    fun status(): Map<String, Any?> = synchronized(stateLock) {
        mapOf("execution" to "single-heavy-task", "active" to (activeTask != null),
            "active_task" to activeTask, "waiting" to waiting, "completed" to completed,
            "failed" to failed, "fair_queue" to true, "maximum_waiting" to MAX_WAITING_TASKS)
    }
}

/** All model generations owned by this CORE share the same execution gate. */
class OrionCoordinatedModelGateway(
    private val delegate: OrionModelGateway,
    private val coordinator: OrionHeavyTaskCoordinator
) : OrionModelGateway {
    override fun generate(request: OrionModelRequest): OrionModelResult? =
        coordinator.execute("model.generate") { delegate.generate(request) }
}
