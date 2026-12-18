package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OrionHeavyTaskCoordinatorTest {
    @Test
    fun independentCallersNeverRunHeavyWorkConcurrently() {
        val coordinator = OrionHeavyTaskCoordinator()
        val active = AtomicInteger(0)
        val maximumActive = AtomicInteger(0)
        val start = CountDownLatch(4)
        val executor = Executors.newFixedThreadPool(4)
        try {
            val futures = (0 until 4).map { index ->
                executor.submit<Int> {
                    start.countDown()
                    check(start.await(2, TimeUnit.SECONDS))
                    coordinator.execute("task-$index") {
                        val now = active.incrementAndGet()
                        maximumActive.updateAndGet { current -> maxOf(current, now) }
                        try {
                            Thread.sleep(25)
                            index
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }
            }
            futures.forEach { assertTrue(it.get(3, TimeUnit.SECONDS) in 0..3) }
            assertEquals(1, maximumActive.get())
            val status = coordinator.status()
            assertEquals("single-heavy-task", status["execution"])
            assertEquals(4L, status["completed"])
            assertEquals(0L, status["failed"])
            assertFalse(status["active"] as Boolean)
            assertEquals(0, status["waiting"])
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun nestedCoreOperationsAreReentrantAndRemainInsideOneActiveTask() {
        val coordinator = OrionHeavyTaskCoordinator()
        val result = coordinator.execute("outer") {
            assertTrue(coordinator.status()["active"] as Boolean)
            coordinator.execute("inner") {
                assertTrue(coordinator.status()["active"] as Boolean)
                "ok"
            }
        }
        assertEquals("ok", result)
        assertEquals(2L, coordinator.status()["completed"])
        assertFalse(coordinator.status()["active"] as Boolean)
    }

    @Test
    fun failureReleasesTheGlobalGateForTheNextOperation() {
        val coordinator = OrionHeavyTaskCoordinator()
        try {
            coordinator.execute("failing") { throw IllegalStateException("expected") }
        } catch (_: IllegalStateException) {
            // Expected: the gate must still be released in finally.
        }
        assertEquals("next", coordinator.execute("next") { "next" })
        assertEquals(1L, coordinator.status()["failed"])
        assertEquals(1L, coordinator.status()["completed"])
    }
}
