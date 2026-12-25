package com.orion.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionServiceCallGateTest {
    @Test
    fun queuedCallCanBeCancelledBeforeItStarts() {
        val gate = OrionServiceCallGate()

        assertTrue(gate.cancelIfQueued())
        assertFalse(gate.tryStart())
        assertFalse(gate.cancelIfQueued())
    }

    @Test
    fun runningCallCannotBeCancelledByQueuedTimeout() {
        val gate = OrionServiceCallGate()

        assertTrue(gate.tryStart())
        assertFalse(gate.cancelIfQueued())
        gate.finish()
        assertFalse(gate.tryStart())
        assertFalse(gate.cancelIfQueued())
    }

    @Test
    fun callCanStartOnlyOnce() {
        val gate = OrionServiceCallGate()

        assertTrue(gate.tryStart())
        assertFalse(gate.tryStart())
    }

    @Test
    fun finishMovesRunningCallOutOfRunnableStates() {
        val gate = OrionServiceCallGate()

        assertTrue(gate.tryStart())
        gate.finish()

        assertFalse(gate.tryStart())
        assertFalse(gate.cancelIfQueued())
    }
}
