package com.orion.assistant.core

import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.locks.ReentrantLock

/**
 * Process-wide gate for heavy ORION work.
 *
 * A fair reentrant lock serializes independent missions, model generations and
 * long-running service calls while allowing one operation to call another CORE
 * service synchronously without deadlocking itself.
 */
class OrionHeavyTaskCoordinator {
    private companion object { const val MAX_WAITING_TASKS = 8 }
    private val lock = ReentrantLock(true)
    private val stateLock = Any()
    private var activeTask: String? = null
    private var waiting = 0
    private var completed = 0L
    private var failed = 0L

    fun <T> execute(name: String, operation: () -> T): T {
        val taskName = name.trim().take(80).ifBlank { "unnamed" }
        val reentrant = lock.isHeldByCurrentThread
        if (!reentrant) {
            synchronized(stateLock) {
                if (waiting >= MAX_WAITING_TASKS) {
                    throw RejectedExecutionException("ORION CORE heavy-task queue is full.")
                }
                waiting += 1
            }
        }
        try {
            lock.lockInterruptibly()
        } catch (interrupted: InterruptedException) {
            if (!reentrant) {
                synchronized(stateLock) { waiting = (waiting - 1).coerceAtLeast(0) }
            }
            Thread.currentThread().interrupt()
            throw interrupted
        }
        val previous = synchronized(stateLock) {
            if (!reentrant) waiting = (waiting - 1).coerceAtLeast(0)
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
        mapOf(
            "execution" to "single-heavy-task",
            "active" to (activeTask != null),
            "active_task" to activeTask,
            "waiting" to waiting,
            "completed" to completed,
            "failed" to failed,
            "fair_queue" to true,
            "maximum_waiting" to MAX_WAITING_TASKS
        )
    }
}

/** All model generations share the same CORE execution gate as agent missions. */
class OrionCoordinatedModelGateway(
    private val delegate: OrionModelGateway,
    private val coordinator: OrionHeavyTaskCoordinator
) : OrionModelGateway {
    override fun generate(request: OrionModelRequest): OrionModelResult? =
        coordinator.execute("model.generate") { delegate.generate(request) }
}
