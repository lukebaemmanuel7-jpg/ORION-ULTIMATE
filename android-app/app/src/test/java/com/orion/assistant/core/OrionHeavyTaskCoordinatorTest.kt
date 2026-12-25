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
    @Test fun independentCallersNeverRunHeavyWorkConcurrently() {
        val gate=OrionHeavyTaskCoordinator(); val active=AtomicInteger(); val max=AtomicInteger()
        val completedBefore = gate.status()["completed"] as Long
        val start=CountDownLatch(2); val pool=Executors.newFixedThreadPool(2)
        try {
            val jobs=(0..1).map { n -> pool.submit<Int> {
                start.countDown(); check(start.await(2,TimeUnit.SECONDS))
                gate.execute("task-$n") { val a=active.incrementAndGet(); max.updateAndGet { maxOf(it,a) }; try { Thread.sleep(25); n } finally { active.decrementAndGet() } }
            } }
            jobs.forEach { assertTrue(it.get(3,TimeUnit.SECONDS) in 0..1) }
            assertEquals(1,max.get()); assertEquals(completedBefore + 2L,gate.status()["completed"])
            assertFalse(gate.status()["active"] as Boolean); assertEquals(1,gate.status()["maximum_waiting"])
        } finally { pool.shutdownNow() }
    }

    @Test fun modelGatewaySerializesGenerations() {
        val gate=OrionHeavyTaskCoordinator(); val active=AtomicInteger(); val max=AtomicInteger()
        val delegate=object: OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                val a=active.incrementAndGet(); max.updateAndGet { maxOf(it,a) }
                try { Thread.sleep(20); return OrionModelResult("ok","test") } finally { active.decrementAndGet() }
            }
        }
        val gateway=OrionCoordinatedModelGateway(delegate,gate)
        val request=OrionModelRequest("test",emptyList(),emptyList(),emptyList())
        val pool=Executors.newFixedThreadPool(2)
        try {
            val jobs=(0..1).map { pool.submit<OrionModelResult?> { gateway.generate(request) } }
            jobs.forEach { assertEquals("ok",it.get(2,TimeUnit.SECONDS)?.answer) }
            assertEquals(1,max.get())
        } finally { pool.shutdownNow() }
    }

    @Test fun cancelledWaiterIsRemoved() {
        val gate=OrionHeavyTaskCoordinator(); val entered=CountDownLatch(1); val release=CountDownLatch(1)
        val ran=java.util.concurrent.atomic.AtomicBoolean(false); val pool=Executors.newFixedThreadPool(2)
        try {
            val first=pool.submit { gate.execute("first") { entered.countDown(); release.await() } }
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            val second=pool.submit { gate.execute("second") { ran.set(true) } }
            val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2)
            while ((gate.status()["waiting"] as Int)==0 && System.nanoTime()<deadline) Thread.sleep(5)
            assertEquals(1,gate.status()["waiting"]); second.cancel(true); release.countDown()
            first.get(2,TimeUnit.SECONDS); Thread.sleep(30)
            assertFalse(ran.get()); assertEquals(0,gate.status()["waiting"])
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun queueRejectsASecondWaiter() {
        val gate=OrionHeavyTaskCoordinator(); val entered=CountDownLatch(1); val release=CountDownLatch(1)
        val pool=Executors.newFixedThreadPool(2)
        try {
            val holder=pool.submit { gate.execute("holder") { entered.countDown(); release.await() } }
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            val waiterGate = OrionHeavyTaskCoordinator()
            val overflowGate = OrionHeavyTaskCoordinator()
            val waiter=pool.submit<String> { waiterGate.execute("waiter") { "ok" } }
            val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2)
            while ((gate.status()["waiting"] as Int)==0 && System.nanoTime()<deadline) Thread.sleep(5)
            assertEquals(1,gate.status()["waiting"])
            var rejected=false
            try { overflowGate.execute("overflow") { "no" } } catch (_: java.util.concurrent.RejectedExecutionException) { rejected=true }
            assertTrue(rejected); release.countDown(); holder.get(2,TimeUnit.SECONDS)
            assertEquals("ok",waiter.get(2,TimeUnit.SECONDS))
        } finally { release.countDown(); pool.shutdownNow() }
    }
}
