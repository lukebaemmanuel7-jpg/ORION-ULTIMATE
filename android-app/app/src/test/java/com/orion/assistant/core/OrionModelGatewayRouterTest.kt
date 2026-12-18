package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class OrionModelGatewayRouterTest {

    private class FakeGateway(
        private val action: () -> OrionModelResult?
    ) : OrionModelGateway {
        var calls = 0
        override fun generate(request: OrionModelRequest): OrionModelResult? {
            calls++
            return action()
        }
    }

    private val request = OrionModelRequest(
        userMessage = "question",
        conversation = emptyList(),
        memories = emptyList(),
        knowledge = emptyList()
    )

    @Test
    fun fallsBackWhenPrimaryIsUnavailable() {
        val primary = FakeGateway { null }
        val fallback = FakeGateway { OrionModelResult("Réponse", "fallback-provider") }
        val router = OrionModelGatewayRouter(
            listOf(
                OrionModelCandidate("local", primary),
                OrionModelCandidate("secondary", fallback)
            )
        )

        val result = router.generate(request)

        assertEquals("Réponse", result?.answer)
        assertEquals("fallback-provider", result?.provider)
        assertEquals(1, primary.calls)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun repeatedFailuresOpenCooldownAndHealthyCandidateContinues() {
        var now = 1_000L
        val primary = FakeGateway { null }
        val fallback = FakeGateway { OrionModelResult("OK", "backup") }
        val router = OrionModelGatewayRouter(
            listOf(
                OrionModelCandidate("primary", primary),
                OrionModelCandidate("backup", fallback)
            ),
            failuresBeforeCooldown = 2,
            cooldownMillis = 500,
            clockMillis = { now }
        )

        router.generate(request)
        router.generate(request)
        assertTrue(router.healthSnapshot().getValue("primary").coolingDown)

        router.generate(request)
        assertEquals(2, primary.calls)
        assertEquals(3, fallback.calls)

        now += 501
        router.generate(request)
        assertEquals(3, primary.calls)
        assertFalse(router.healthSnapshot().getValue("primary").coolingDown)
    }

    @Test
    fun exceptionsAndBlankAnswersAreIsolatedAndAllUnavailableReturnsNull() {
        val throwing = FakeGateway { error("provider failure") }
        val blank = FakeGateway { OrionModelResult("   ", "blank") }
        val router = OrionModelGatewayRouter(
            listOf(
                OrionModelCandidate("throwing", throwing),
                OrionModelCandidate("blank", blank)
            ),
            failuresBeforeCooldown = 3
        )

        assertNull(router.generate(request))
        assertEquals(1, throwing.calls)
        assertEquals(1, blank.calls)
    }

    @Test
    fun blankProviderNameIsFilledFromCandidateId() {
        val gateway = FakeGateway { OrionModelResult("Réponse", "") }
        val router = OrionModelGatewayRouter(listOf(OrionModelCandidate("local-qwen", gateway)))

        assertEquals("local-qwen", router.generate(request)?.provider)
    }
    @Test
    fun concurrentRequestsAreSerializedByTheCoreModelRouter() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = java.util.concurrent.atomic.AtomicInteger(0)
        val peak = java.util.concurrent.atomic.AtomicInteger(0)
        val gateway = FakeGateway {
            val current = calls.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, current) }
            try {
                if (current == 1) {
                    entered.countDown()
                    check(release.await(2, TimeUnit.SECONDS))
                }
                OrionModelResult("Réponse", "local")
            } finally {
                calls.decrementAndGet()
            }
        }
        val router = OrionModelGatewayRouter(
            listOf(OrionModelCandidate("local", gateway))
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit<OrionModelResult?> { router.generate(request) }
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            val second = executor.submit<OrionModelResult?> { router.generate(request) }
            Thread.sleep(80)
            assertEquals(1, peak.get())
            release.countDown()
            assertEquals("Réponse", first.get(2, TimeUnit.SECONDS)?.answer)
            assertEquals("Réponse", second.get(2, TimeUnit.SECONDS)?.answer)
            assertEquals(1, peak.get())
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

}
