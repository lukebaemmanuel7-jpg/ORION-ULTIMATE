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

    @Test fun routerFallsBackFromLocalToRemoteOnlyWhenNetworkIsAvailable() {
        var networkAvailable = false
        var remoteCalls = 0
        val local = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? = null
        }
        val remote = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                remoteCalls++
                return OrionModelResult("Réponse distante", "remote")
            }
        }
        val router = OrionModelGatewayRouter(
            candidates = listOf(
                OrionModelCandidate("local", local, OrionModelRequirements(localOnly = true, preferred = true)),
                OrionModelCandidate("remote", remote, OrionModelRequirements(requiresNetwork = true))
            ),
            runtimeProfileProvider = { profile.copy(networkAvailable = networkAvailable) }
        )
        val request = OrionModelRequest("test", emptyList(), emptyList(), emptyList())
        assertEquals(null, router.generate(request))
        assertEquals(0, remoteCalls)
        networkAvailable = true
        assertEquals("Réponse distante", router.generate(request)?.answer)
        assertEquals(1, remoteCalls)
    }

    @Test fun unknownProfilePreservesConfiguredOrder() {
        val first = OrionModelCandidate("first", StubGateway())
        val second = OrionModelCandidate("second", StubGateway())
        assertEquals(listOf(first, second),
            OrionModelSelectionPolicy.rank(listOf(first, second), null))
    }
    @Test fun routerUsesInjectedRuntimeProfileToFilterCandidates() {
        val rejectedCalls = intArrayOf(0)
        val selectedCalls = intArrayOf(0)
        val rejected = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                rejectedCalls[0]++
                return OrionModelResult("should not run", "too-large")
            }
        }
        val selected = object : OrionModelGateway {
            override fun generate(request: OrionModelRequest): OrionModelResult? {
                selectedCalls[0]++
                return OrionModelResult("local answer", "local")
            }
        }
        val router = OrionModelGatewayRouter(
            candidates = listOf(
                OrionModelCandidate(
                    "too-large", rejected,
                    OrionModelRequirements(minimumAvailableRamBytes = 3L * 1024 * 1024 * 1024)
                ),
                OrionModelCandidate("fits", selected)
            ),
            runtimeProfileProvider = { profile }
        )
        val request = OrionModelRequest("test", emptyList(), emptyList(), emptyList())
        assertEquals("local answer", router.generate(request)?.answer)
        assertEquals(0, rejectedCalls[0])
        assertEquals(1, selectedCalls[0])
    }

}
