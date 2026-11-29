package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableDataStorageCapacityPlannerTest {
    private fun request(
        free: Long = 2_000,
        required: Long = 500,
        overhead: Long = 100,
        reserve: Long = 500,
        current: Long = 1_000,
        additions: Map<PortableDataArea, Long> = mapOf(PortableDataArea.MEMORY to 100),
        largestEntries: Map<PortableDataArea, Long> = emptyMap(),
        observed: Long = 1_000,
        now: Long = 1_000
    ) = PortableDataCapacityRequest(
        operation = PortableDataOperation.IMPORT,
        freeBytes = free,
        requiredPayloadBytes = required,
        temporaryOverheadBytes = overhead,
        safetyReserveBytes = reserve,
        currentDataBytes = current,
        additionalBytesByArea = additions,
        largestEntryBytesByArea = largestEntries,
        observedAtMillis = observed,
        nowMillis = now
    )

    @Test fun acceptsCapacityThatPreservesReserve() {
        val report = PortableDataStorageCapacityPlanner.evaluate(request())
        assertEquals(PortableDataCapacityStatus.READY, report.status)
        assertTrue(report.canProceed)
        assertEquals(600L, report.estimatedRequiredBytes)
        assertEquals(1_100L, report.projectedDataBytes)
    }

    @Test fun rejectsInsufficientFreeSpaceAfterReserve() {
        val report = PortableDataStorageCapacityPlanner.evaluate(request(free = 900))
        assertEquals(PortableDataCapacityStatus.INSUFFICIENT_FREE_SPACE, report.status)
        assertFalse(report.canProceed)
    }

    @Test fun rejectsAreaQuotaBeforeDiskWrite() {
        val report = PortableDataStorageCapacityPlanner.evaluate(
            request(additions = mapOf(PortableDataArea.MEMORY to 10),
                largestEntries = mapOf(PortableDataArea.MEMORY to PortableDataArea.MEMORY.maxEntryBytes + 1))
        )
        assertEquals(PortableDataCapacityStatus.AREA_QUOTA_EXCEEDED, report.status)
        assertEquals(PortableDataArea.MEMORY, report.limitingArea)
    }

    @Test fun rejectsStaleCapacitySnapshot() {
        val report = PortableDataStorageCapacityPlanner.evaluate(request(observed = 1_000, now = 70_001))
        assertEquals(PortableDataCapacityStatus.STALE_SNAPSHOT, report.status)
    }

    @Test fun rejectsOverflowInsteadOfWrapping() {
        val report = PortableDataStorageCapacityPlanner.evaluate(
            request(current = Long.MAX_VALUE - 2, additions = mapOf(PortableDataArea.TASKS to 10))
        )
        assertEquals(PortableDataCapacityStatus.INVALID_REQUEST, report.status)
    }

    @Test fun rejectsNegativeInput() {
        val report = PortableDataStorageCapacityPlanner.evaluate(request(required = -1))
        assertEquals(PortableDataCapacityStatus.INVALID_REQUEST, report.status)
    }

    @Test fun reportsGlobalDataBudgetExceeded() {
        val report = PortableDataStorageCapacityPlanner.evaluate(
            request(current = PortableDataPathPolicy.MAX_BUNDLE_BYTES - 10,
                additions = mapOf(PortableDataArea.TASKS to 20))
        )
        assertEquals(PortableDataCapacityStatus.DATA_BUDGET_EXCEEDED, report.status)
    }
}
