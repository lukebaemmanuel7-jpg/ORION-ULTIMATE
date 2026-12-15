package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionModelMemoryAdmissionPolicyTest {
    @Test fun rejectsInvalidModelSizes() {
        assertNull(OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(0))
        assertNull(OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(1))
        assertNull(OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(Long.MAX_VALUE))
    }

    @Test fun appliesMinimumFreeMemoryFloorToSmallModels() {
        val required = OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(
            OrionModelMemoryAdmissionPolicy.MIN_MODEL_BYTES
        )
        assertEquals(OrionModelMemoryAdmissionPolicy.MIN_AVAILABLE_BYTES, required)
    }

    @Test fun reservesModelWorkingSetAndAndroidHeadroom() {
        val modelBytes = 1024L * 1024 * 1024
        val expected = modelBytes + modelBytes / 2 +
            OrionModelMemoryAdmissionPolicy.SYSTEM_RESERVE_BYTES
        assertEquals(expected, OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(modelBytes))
    }

    @Test fun largerModelsRequireMoreAvailableMemory() {
        val small = OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(469L * 1024 * 1024)!!
        val large = OrionModelMemoryAdmissionPolicy.minimumAvailableBytes(1100L * 1024 * 1024)!!
        assertTrue(large > small)
    }
}
