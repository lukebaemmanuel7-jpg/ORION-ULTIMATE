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
        val start = CountDownLatch(2)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = (0 until 2).map { index ->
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
            futures.forEach { assertTrue(it.get(3, TimeUnit.SECONDS) in 0..1) }
            assertEquals(1, maximumActive.get())
            val status = coordinator.status()
            assertEquals("single-heavy-task", status["execution"])
            assertEquals(2L, status["completed"])
            assertEquals(0L, status["failed"])
            assertFalse(status["active"] as Boolean)
            assertEquals(0, status["waiting"])
            assertEquals(1, status["maximum_waiting"])
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun coordinatedModelGatewaySerializesConcurrentGenerations() {
        val coordinator = OrionHeavyTaskCoordinator()
        val active = AtomicInteger(0)
        val maximumActive = AtomicInteger(0)
        val delegate = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                val now = active.incrementAndGet()
                maximumActive.updateAndGet { current -> maxOf(current, now) }
                try {
                    Thread.sleep(20)
                    return OrionModelResult("ok", "test")
                } finally {
                    active.decrementAndGet()
                }
            }
        }
        val gateway = OrionCoordinatedModelGateway(delegate, coordinator)
        val request = OrionModelRequest(
            userMessage = "test", conversation = emptyList(),
            memories = emptyList(), knowledge = emptyList()
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val calls = (0 until 2).map {
                executor.submit<OrionModelResult?> { gateway.generate(request) }
            }
            calls.forEach { assertEquals("ok", it.get(2, TimeUnit.SECONDS)?.answer) }
            assertEquals(1, maximumActive.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun cancelledWaiterNeverRunsAfterTheCurrentTaskReleasesTheGate() {
        val coordinator = OrionHeavyTaskCoordinator()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ranSecond = java.util.concurrent.atomic.AtomicBoolean(false)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit {
                coordinator.execute("first") {
                    entered.countDown()
                    release.await()
                }
            }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val second = executor.submit {
                coordinator.execute("second") { ranSecond.set(true) }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while ((coordinator.status()["waiting"] as Int) == 0 && System.nanoTime() < deadline) {
                Thread.sleep(5)
            }
            assertEquals(1, coordinator.status()["waiting"])
            second.cancel(true)
            release.countDown()
            first.get(2, TimeUnit.SECONDS)
            Thread.sleep(30)
            assertFalse(ranSecond.get())
            assertEquals(0, coordinator.status()["waiting"])
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun waitingQueueIsBoundedToOneAndRejectsExcessWorkImmediately() {
        val coordinator = OrionHeavyTaskCoordinator()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val holder = executor.submit {
                coordinator.execute("holder") {
                    entered.countDown()
                    release.await()
                }
            }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val waiter = executor.submit {
                coordinator.execute("waiter") { "accepted" }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while ((coordinator.status()["waiting"] as Int) == 0 && System.nanoTime() < deadline) {
                Thread.sleep(5)
            }
            assertEquals(1, coordinator.status()["waiting"])
            var rejected = false
            try {
                coordinator.execute("overflow") { "must not run" }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                rejected = true
            }
            assertTrue(rejected)
            release.countDown()
            holder.get(2, TimeUnit.SECONDS)
            assertEquals("accepted", waiter.get(2, TimeUnit.SECONDS))
            assertEquals(0, coordinator.status()["waiting"])
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }
}
