package com.orion.assistant.core

import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PortableDataRootLockTest {
    @Test fun separateLockInstancesSerializeTheSameRootUntilLeaseCloses() {
        val root = Files.createTempDirectory("orion-root-lock-")
        val staging = root.resolve(".orion-staging")
        val first = PortableDataRootLock(root, staging)
        val second = PortableDataRootLock(root, staging)
        val firstLease = first.acquire()
        val executor = Executors.newSingleThreadExecutor()
        val waiting = CountDownLatch(1)
        val acquired = CountDownLatch(1)
        try {
            val future = executor.submit {
                waiting.countDown()
                second.acquire().use {
                    acquired.countDown()
                }
            }
            assertTrue(waiting.await(2, TimeUnit.SECONDS))
            assertFalse(acquired.await(150, TimeUnit.MILLISECONDS))
            firstLease.close()
            assertTrue(acquired.await(2, TimeUnit.SECONDS))
            future.get(2, TimeUnit.SECONDS)
        } finally {
            firstLease.close()
            executor.shutdownNow()
        }
    }

    @Test fun sameThreadReacquireFailsFastInsteadOfDeadlocking() {
        val root = Files.createTempDirectory("orion-root-lock-reentrant-")
        val lock = PortableDataRootLock(root, root.resolve(".orion-staging"))
        val lease = lock.acquire()
        try {
            assertFailsWith<IllegalStateException> { lock.acquire() }
        } finally {
            lease.close()
        }
        // The failed nested acquisition must not leak the process gate.
        lock.acquire().use { }
    }

    @Test fun leaseCanBeClosedFromAnotherThreadWithoutLeakingOwnership() {
        val root = Files.createTempDirectory("orion-root-lock-cross-thread-")
        val lock = PortableDataRootLock(root, root.resolve(".orion-staging"))
        val lease = lock.acquire()
        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit { lease.close() }.get(2, TimeUnit.SECONDS)
            // The acquiring thread can safely reacquire after a cross-thread close.
            lock.acquire().use { }
        } finally {
            lease.close()
            executor.shutdownNow()
        }
    }

    @Test fun differentRootsDoNotSerializeEachOther() {
        val firstRoot = Files.createTempDirectory("orion-root-lock-independent-a-")
        val secondRoot = Files.createTempDirectory("orion-root-lock-independent-b-")
        val first = PortableDataRootLock(firstRoot, firstRoot.resolve(".orion-staging"))
        val second = PortableDataRootLock(secondRoot, secondRoot.resolve(".orion-staging"))
        first.acquire().use {
            // A lease on another root must not wait for the first root's gate.
            second.acquire().use { }
        }
    }

    @Test fun leaseCloseIsIdempotent() {
        val root = Files.createTempDirectory("orion-root-lock-idempotent-")
        val lock = PortableDataRootLock(root, root.resolve(".orion-staging"))
        val lease = lock.acquire()
        lease.close()
        lease.close()
        lock.acquire().use { }
    }

    @Test fun interruptedWaiterDoesNotLeakTheRootGate() {
        val root = Files.createTempDirectory("orion-root-lock-interrupted-")
        val lock = PortableDataRootLock(root, root.resolve(".orion-staging"))
        val held = lock.acquire()
        val executor = Executors.newSingleThreadExecutor()
        val waiting = CountDownLatch(1)
        try {
            val workerThread = java.util.concurrent.atomic.AtomicReference<Thread>()
            val future = executor.submit {
                workerThread.set(Thread.currentThread())
                waiting.countDown()
                lock.acquire().use { }
            }
            assertTrue(waiting.await(2, TimeUnit.SECONDS))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (workerThread.get().state != Thread.State.WAITING &&
                System.nanoTime() < deadline) {
                Thread.yield()
            }
            assertTrue(workerThread.get().state == Thread.State.WAITING)
            assertTrue(future.cancel(true))
            held.close()
            // The interrupted acquisition must not retain the semaphore permit.
            lock.acquire().use { }
        } finally {
            held.close()
            executor.shutdownNow()
        }
    }
}
