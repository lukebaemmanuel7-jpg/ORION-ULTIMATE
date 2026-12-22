package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionActionConfirmationAuthorityTest {
    @Test fun tokenIsBoundToExactCapabilityAndArguments() {
        var now = 10_000L
        val authority = OrionActionConfirmationAuthority(nowEpochMillis = { now })
        val token = authority.issueAfterUserApproval("device.reset", mapOf("device" to "phone"))
        assertFalse(authority.consume(token, "device.reset", mapOf("device" to "other")))
        assertFalse(authority.consume(token, "device.reset", mapOf("device" to "phone")))
    }

    @Test fun tokenIsSingleUse() {
        val authority = OrionActionConfirmationAuthority()
        val args = mapOf("target" to "cache")
        val token = authority.issueAfterUserApproval("storage.clear", args)
        assertTrue(authority.consume(token, "storage.clear", args))
        assertFalse(authority.consume(token, "storage.clear", args))
    }

    @Test fun tokenExpires() {
        var now = 20_000L
        val authority = OrionActionConfirmationAuthority(ttlMillis = 1_000L, nowEpochMillis = { now })
        val token = authority.issueAfterUserApproval("device.reset", emptyMap())
        now += 1_001L
        assertFalse(authority.consume(token, "device.reset", emptyMap()))
    }

    @Test fun pendingTokensAreBoundedAndExpiredTokensArePruned() {
        var now = 30_000L
        val authority = OrionActionConfirmationAuthority(ttlMillis = 1_000L, nowEpochMillis = { now }, maxPending = 1)
        authority.issueAfterUserApproval("device.reset", emptyMap())
        assertEquals(1, authority.pendingCount())
        now += 1_001L
        assertEquals(0, authority.pendingCount())
    }
}
