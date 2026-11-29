package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PortableDataRecoverySessionManagerTest {
    private fun emptyBatch() = PortableDataRecoveryPreparedBatch(emptyList(), 0L)

    @Test fun claimTransfersOwnershipExactlyOnce() {
        var now = 100L
        val manager = PortableDataRecoverySessionManager(ttlMillis = 500L, nowMillis = { now })
        val registered = manager.register(emptyBatch())

        assertEquals(PortableDataRecoverySessionState.READY, manager.inspect(registered.sessionId)?.state)
        assertNotNull(manager.claim(registered.sessionId))
        assertEquals(PortableDataRecoverySessionState.CLAIMED, manager.inspect(registered.sessionId)?.state)
        assertNull(manager.claim(registered.sessionId))
        assertFalse(manager.closeSession(registered.sessionId))
        manager.close()
    }

    @Test fun expiredSessionCannotBeClaimed() {
        var now = 10L
        val manager = PortableDataRecoverySessionManager(ttlMillis = 20L, nowMillis = { now })
        val registered = manager.register(emptyBatch())
        now = 30L

        assertEquals(PortableDataRecoverySessionState.EXPIRED, manager.inspect(registered.sessionId)?.state)
        assertNull(manager.claim(registered.sessionId))
    }

    @Test fun explicitCloseIsIdempotentlyRejectedAfterFirstClose() {
        val manager = PortableDataRecoverySessionManager(nowMillis = { 1L })
        val registered = manager.register(emptyBatch())

        assertTrue(manager.closeSession(registered.sessionId))
        assertFalse(manager.closeSession(registered.sessionId))
        assertEquals(PortableDataRecoverySessionState.CLOSED, manager.inspect(registered.sessionId)?.state)
        manager.close()
    }

    @Test fun capacityRejectsAdditionalReadySessionWithoutTakingItsOwnership() {
        val manager = PortableDataRecoverySessionManager(maxReadySessions = 1, nowMillis = { 1L })
        val first = manager.register(emptyBatch())
        val second = emptyBatch()

        kotlin.test.assertFailsWith<IllegalArgumentException> { manager.register(second) }
        assertEquals(PortableDataRecoverySessionState.READY, manager.inspect(first.sessionId)?.state)
        manager.close()
    }

    @Test fun managerShutdownClosesAllReadySessionsAndRejectsNewOnes() {
        val manager = PortableDataRecoverySessionManager(nowMillis = { 1L })
        val registered = manager.register(emptyBatch())
        manager.close()

        assertEquals(PortableDataRecoverySessionState.CLOSED, manager.inspect(registered.sessionId)?.state)
        kotlin.test.assertFailsWith<IllegalStateException> { manager.register(emptyBatch()) }
    }
}
