package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionModelSelectionPolicyTest {
    private class StubGateway : OrionModelGateway {
        override fun generate(request: OrionModelRequest): OrionModelResult? =
            OrionModelResult("OK", "stub")
    }

    private val profile = OrionRuntimeProfile(
        totalRamBytes = 4L * 1024 * 1024 * 1024,
        availableRamBytes = 1_500L * 1024 * 1024,
        availableStorageBytes = 8L * 1024 * 1024 * 1024,
        cpuCores = 8,
        supportedAbis = setOf("arm64-v8a"),
        networkAvailable = false
    )

    @Test fun rejectsCandidatesThatExceedAvailableResources() {
        val tooLarge = OrionModelCandidate(
            "large", StubGateway(),
            OrionModelRequirements(minimumAvailableRamBytes = 2L * 1024 * 1024 * 1024)
        )
        val fit = OrionModelSelectionPolicy.evaluate(tooLarge, profile)
        assertFalse(fit.eligible)
        assertTrue("insufficient_available_ram" in fit.reasons)
    }

    @Test fun rejectsUnsupportedAbiAndMissingNetwork() {
        val candidate = OrionModelCandidate(
            "remote-arm32", StubGateway(),
            OrionModelRequirements(requiredAbi = "armeabi-v7a", requiresNetwork = true)
        )
        val fit = OrionModelSelectionPolicy.evaluate(candidate, profile)
        assertFalse(fit.eligible)
        assertTrue("unsupported_abi" in fit.reasons)
        assertTrue("network_required" in fit.reasons)
    }

    @Test fun ranksEligibleLocalPreferredCandidatesFirst() {
        val remote = OrionModelCandidate("remote", StubGateway())
        val local = OrionModelCandidate(
            "local", StubGateway(),
            OrionModelRequirements(localOnly = true, preferred = true)
        )
        assertEquals(listOf("local", "remote"),
            OrionModelSelectionPolicy.rank(listOf(remote, local), profile).map { it.id })
    }

    @Test fun unknownProfilePreservesConfiguredOrder() {
        val first = OrionModelCandidate("first", StubGateway())
        val second = OrionModelCandidate("second", StubGateway())
        assertEquals(listOf(first, second),
            OrionModelSelectionPolicy.rank(listOf(first, second), null))
    }
}
