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

    @Test fun leaseCloseIsIdempotent() {
        val root = Files.createTempDirectory("orion-root-lock-idempotent-")
        val lock = PortableDataRootLock(root, root.resolve(".orion-staging"))
        val lease = lock.acquire()
        lease.close()
        lease.close()
        lock.acquire().use { }
    }
}
