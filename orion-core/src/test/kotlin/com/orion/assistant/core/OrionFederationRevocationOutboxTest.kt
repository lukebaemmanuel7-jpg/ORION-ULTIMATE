package com.orion.assistant.core

import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class OrionFederationRevocationOutboxTest {
    private class MemoryStore : OrionFederationRevocationOutboxStore {
        val rows = linkedMapOf<String, OrionFederationRevocationOutboxEntry>()
        override fun loadAll() = rows.values.map { it.detachedCopy() }
        override fun put(entry: OrionFederationRevocationOutboxEntry): Boolean {
            rows[entry.eventId] = entry.detachedCopy()
            return true
        }
        val archive = linkedMapOf<String, OrionFederationRevocationOutboxEntry>()
        var failNextRemove = false
        override fun archiveAcknowledged(entry: OrionFederationRevocationOutboxEntry): Boolean {
            if (entry.state != OrionFederationRevocationDeliveryState.ACKNOWLEDGED ||
                entry.ackBytes == null) return false
            val old = archive[entry.eventId]
            if (old != null) return sameAcknowledgedSnapshot(old, entry)
            archive[entry.eventId] = entry.detachedCopy()
            return true
        }
        override fun hasArchivedAcknowledgement(entry: OrionFederationRevocationOutboxEntry): Boolean {
            val archived = archive[entry.eventId] ?: return false
            return sameAcknowledgedSnapshot(archived, entry)
        }
        private fun sameAcknowledgedSnapshot(
            left: OrionFederationRevocationOutboxEntry,
            right: OrionFederationRevocationOutboxEntry
        ): Boolean =
            left.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
                right.state == OrionFederationRevocationDeliveryState.ACKNOWLEDGED &&
                left.eventId == right.eventId &&
                left.targetDeviceId == right.targetDeviceId &&
                left.targetSigningKeyId == right.targetSigningKeyId &&
                left.responderDeviceId == right.responderDeviceId &&
                left.registryVersion == right.registryVersion &&
                left.createdAtEpochSeconds == right.createdAtEpochSeconds &&
                left.updatedAtEpochSeconds == right.updatedAtEpochSeconds &&
                left.nextAttemptAtEpochSeconds == right.nextAttemptAtEpochSeconds &&
                left.attempts == right.attempts &&
                left.lastErrorCode == right.lastErrorCode &&
                left.eventSha256 == right.eventSha256 &&
                left.eventBytes.contentEquals(right.eventBytes) &&
                left.ackBytes != null && right.ackBytes != null &&
                left.ackBytes.contentEquals(right.ackBytes)

        override fun remove(eventId: String): Boolean {
            val entry = rows[eventId] ?: return false
            if (!hasArchivedAcknowledgement(entry)) return false
            if (failNextRemove) {
                failNextRemove = false
                return false
            }
            rows.remove(eventId)
            return true
        }
    }

    private fun device(id: String, key: ByteArray): OrionFederatedDevice {
        val hash = MessageDigest.getInstance("SHA-256").digest(key).joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, hash, key)
    }

    private fun fixture(): Triple<ByteArray, OrionFederatedDevice, OrionFederatedDevice> {
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-peer-000001", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(issuer, "target-device-0001", "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000", 4L, 900L, ByteArray(64) { 7 })
        return Triple(OrionFederationRevocationJsonCodec.encode(event), issuer, responder)
    }

    @Test fun enqueueRequiresApprovalAndRetriesExactCanonicalBytes() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.INVALID,
            outbox.enqueue(raw, issuer, responder, false, 1000L))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        assertNull(outbox.snapshot().single().leaseId)
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val firstClaim = outbox.claimDelivery(id, 1000L)!!
        assertArrayEquals(raw, firstClaim.exactEventBytes)
        assertNull(outbox.loadForDelivery(id, 1001L))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.scheduleRetryWithBackoff(id, 1001L, 60L, "NETWORK_ERROR", firstClaim.leaseId))
        assertNull(outbox.loadForDelivery(id, 1050L))
        assertArrayEquals(raw, outbox.loadForDelivery(id, 1061L))
        assertArrayEquals(raw, OrionFederationRevocationOutbox(store).loadForDelivery(id, 1061L))
    }

    @Test fun onlyVerifiedPositiveAckCanCompleteDelivery() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val event = OrionFederationRevocationJsonCodec.decode(raw)
        val negativeClaim = outbox.claimDelivery(event.eventId, 1000L)!!
        val negative = object : OrionFederationRevocationAckVerifier {
            override fun verify(rawAck: ByteArray, rawEvent: ByteArray, event: OrionFederationRevocation,
                expectedResponder: OrionFederatedDevice, nowEpochSeconds: Long) =
                OrionFederationRevocationAck("123e4567-e89b-12d3-a456-426614174001",
                    event.eventId, MessageDigest.getInstance("SHA-256").digest(rawEvent)
                        .joinToString("") { "%02x".format(it) }, event.issuer.deviceId,
                    event.targetDeviceId, event.targetSigningKeyId, expectedResponder.deviceId,
                    expectedResponder.signingKeyId, event.registryVersion, "STALE_REGISTRY_VERSION",
                    nowEpochSeconds, ByteArray(64))
        }
        assertEquals(OrionFederationRevocationOutboxResult.ACK_REJECTED,
            outbox.acceptAck(event.eventId, byteArrayOf(1), responder, issuer.deviceId, negative, 1001L, negativeClaim.leaseId))
        assertEquals(OrionFederationRevocationDeliveryState.CONFLICT, outbox.snapshot().single().state)
        assertNull(outbox.snapshot().single().leaseId)
        assertArrayEquals(byteArrayOf(1), outbox.snapshot().single().ackBytes)
        val positive = object : OrionFederationRevocationAckVerifier {
            override fun verify(rawAck: ByteArray, rawEvent: ByteArray, event: OrionFederationRevocation,
                expectedResponder: OrionFederatedDevice, nowEpochSeconds: Long) =
                negative.verify(rawAck, rawEvent, event, expectedResponder, nowEpochSeconds)!!
                    .copy(result = "APPLIED")
        }
        val positiveStore = MemoryStore()
        val positiveOutbox = OrionFederationRevocationOutbox(positiveStore)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            positiveOutbox.enqueue(raw, issuer, responder, true, 1000L))
        val positiveClaim = positiveOutbox.claimDelivery(event.eventId, 1000L)!!
        assertArrayEquals(raw, positiveClaim.exactEventBytes)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            positiveOutbox.acceptAck(event.eventId, byteArrayOf(2), responder, issuer.deviceId,
                positive, 1002L, positiveClaim.leaseId))
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
            positiveOutbox.snapshot().single().state)
        assertNull(positiveOutbox.snapshot().single().leaseId)
        val acknowledged = positiveOutbox.snapshot().single()
        assertArrayEquals(byteArrayOf(2), acknowledged.ackBytes)
        assertFalse(positiveStore.remove(event.eventId))
        // Simulate process/storage failure after the archive commit but before
        // deletion. A later cleanup must accept the identical archive record.
        positiveStore.failNextRemove = true
        assertEquals(OrionFederationRevocationOutboxResult.STORE_ERROR,
            positiveOutbox.removeAcknowledged(event.eventId))
        assertTrue(positiveStore.hasArchivedAcknowledgement(acknowledged))
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED,
            positiveOutbox.snapshot().single().state)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            positiveOutbox.removeAcknowledged(event.eventId))
        assertTrue(positiveOutbox.snapshot().isEmpty())
        assertTrue(positiveStore.hasArchivedAcknowledgement(acknowledged))
        assertFalse(positiveStore.hasArchivedAcknowledgement(
            acknowledged.copy(lastErrorCode = "ALTERED_METADATA")
        ))
        assertFalse(positiveStore.archiveAcknowledged(
            acknowledged.copy(lastErrorCode = "ALTERED_METADATA")
        ))
    }

    @Test fun cryptographicallyValidAckForAnotherEventIsQuarantined() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val event = OrionFederationRevocationJsonCodec.decode(raw)
        val wrongContextClaim = outbox.claimDelivery(event.eventId, 1000L)!!
        assertArrayEquals(raw, wrongContextClaim.exactEventBytes)
        val wrongContextVerifier = object : OrionFederationRevocationAckVerifier {
            override fun verify(
                rawAck: ByteArray,
                rawEvent: ByteArray,
                event: OrionFederationRevocation,
                expectedResponder: OrionFederatedDevice,
                nowEpochSeconds: Long
            ) = OrionFederationRevocationAck(
                "123e4567-e89b-12d3-a456-426614174001",
                "123e4567-e89b-12d3-a456-426614174099",
                MessageDigest.getInstance("SHA-256").digest(rawEvent)
                    .joinToString("") { "%02x".format(it) },
                event.issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
                expectedResponder.deviceId, expectedResponder.signingKeyId,
                event.registryVersion, "APPLIED", nowEpochSeconds, ByteArray(64)
            )
        }
        val rawAck = byteArrayOf(5, 6, 7)
        assertEquals(OrionFederationRevocationOutboxResult.ACK_REJECTED,
            outbox.acceptAck(event.eventId, rawAck, responder, issuer.deviceId,
                wrongContextVerifier, 1001L, wrongContextClaim.leaseId))
        val entry = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.REJECTED, entry.state)
        assertEquals("ACK_CONTEXT_MISMATCH", entry.lastErrorCode)
        assertArrayEquals(rawAck, entry.ackBytes)
    }

    @Test fun readOnlyDeliveryLookupCannotBypassAnActiveLease() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId

        assertArrayEquals(raw, outbox.claimDelivery(eventId, 1000L)?.exactEventBytes)
        assertNull(outbox.loadForDelivery(eventId, 1001L))
        assertNull(outbox.claimDelivery(eventId, 1089L))
        assertNull(OrionFederationRevocationOutbox(store).loadForDelivery(eventId, 1001L))
        assertArrayEquals(raw, outbox.claimDelivery(eventId, 1090L)?.exactEventBytes)
    }

    @Test fun expiredDeliveryLeaseCountsAbandonedAttemptsAndEventuallyExhausts() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId

        assertArrayEquals(raw, outbox.claimDelivery(eventId, 1000L)?.exactEventBytes)
        assertNull(outbox.claimDelivery(eventId, 1089L))
        assertArrayEquals(raw, outbox.claimDelivery(eventId, 1090L)?.exactEventBytes)
        assertEquals(1, outbox.snapshot().single().attempts)
        assertEquals("DELIVERY_LEASE_EXPIRED", outbox.snapshot().single().lastErrorCode)

        // Simulate repeated process death after each successful lease claim.
        var now = 1090L
        repeat(OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS - 1) {
            now += OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
            val claimed = outbox.claimDelivery(eventId, now)?.exactEventBytes
            if (it == OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS - 2) {
                assertNull(claimed)
            } else {
                assertArrayEquals(raw, claimed)
            }
        }
        val terminal = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.EXHAUSTED, terminal.state)
        assertNull(terminal.leaseId)
        assertEquals(OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS, terminal.attempts)
        assertEquals("DELIVERY_LEASE_EXPIRED", terminal.lastErrorCode)
        assertNull(outbox.claimDelivery(eventId, now + 10_000L))
        assertEquals(OrionFederationRevocationDeliveryState.EXHAUSTED,
            OrionFederationRevocationOutbox(store).snapshot().single().state)
    }

    @Test fun opaqueLeaseIsUniqueAndRequiredForEveryOutcome() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId

        val first = outbox.claimDelivery(eventId, 1000L)!!
        val generatedLeaseUuid = UUID.fromString(first.leaseId)
        assertEquals(4, generatedLeaseUuid.version())
        assertEquals(2, generatedLeaseUuid.variant())
        assertArrayEquals(raw, first.exactEventBytes)
        first.exactEventBytes.fill(0)
        assertArrayEquals(raw, outbox.snapshot().single().eventBytes)
        assertEquals(first.leaseId, outbox.snapshot().single().leaseId)

        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.scheduleRetryWithBackoff(eventId, 1001L, 60L, "NETWORK_ERROR", ""))
        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.scheduleRetryWithBackoff(eventId, 1001L, 60L, "NETWORK_ERROR",
                UUID.randomUUID().toString()))

        val reclaimed = outbox.claimDelivery(
            eventId, 1000L + OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
        )!!
        assertNotEquals(first.leaseId, reclaimed.leaseId)
        assertEquals(reclaimed.leaseId, outbox.snapshot().single().leaseId)
        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.scheduleRetryWithBackoff(eventId, 1091L, 60L, "NETWORK_ERROR", first.leaseId))
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT,
            outbox.snapshot().single().state)
        assertEquals(reclaimed.leaseId, outbox.snapshot().single().leaseId)
    }

    @Test fun persistedLeaseMustBeAnRfc4122UuidV4() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(MemoryStore())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val claim = outbox.claimDelivery(eventId, 1000L)!!
        val entry = outbox.snapshot().single()

        assertTrue(entry.copy(leaseId = claim.leaseId).hasValidPayload())
        assertFalse(entry.copy(leaseId = "123e4567-e89b-12d3-a456-426614174000").hasValidPayload())
        assertFalse(entry.copy(leaseId = "123e4567-e89b-42d3-a456-42661417400g").hasValidPayload())
        assertFalse(entry.copy(leaseId = null).hasValidPayload())
    }

    @Test fun retryBackoffUsesCurrentPersistedAttemptCountAtomically() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId

        val firstClaim = outbox.claimDelivery(eventId, 1000L)!!
        assertArrayEquals(raw, firstClaim.exactEventBytes)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.scheduleRetryWithBackoff(eventId, 1001L, 60L, "NETWORK_ERROR", firstClaim.leaseId))
        var entry = outbox.snapshot().single()
        assertEquals(1, entry.attempts)
        assertEquals(1061L, entry.nextAttemptAtEpochSeconds)

        val secondClaim = outbox.claimDelivery(eventId, 1061L)!!
        assertArrayEquals(raw, secondClaim.exactEventBytes)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.scheduleRetryWithBackoff(eventId, 1062L, 60L, "NETWORK_ERROR", secondClaim.leaseId))
        entry = outbox.snapshot().single()
        assertEquals(2, entry.attempts)
        assertEquals(1182L, entry.nextAttemptAtEpochSeconds)
        assertEquals("NETWORK_ERROR", entry.lastErrorCode)
    }

    @Test fun staleLeaseOwnerCannotScheduleRetryAfterAnotherWorkerReclaimsDelivery() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId

        val staleClaim = outbox.claimDelivery(eventId, 1000L)!!
        val currentClaim = outbox.claimDelivery(eventId, 1090L)!!
        assertArrayEquals(raw, staleClaim.exactEventBytes)
        assertArrayEquals(raw, currentClaim.exactEventBytes)
        assertNotEquals(staleClaim.leaseId, currentClaim.leaseId)
        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.scheduleRetryWithBackoff(eventId, 1091L, 60L, "TRANSPORT_ERROR", staleClaim.leaseId))
        val current = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, current.state)
        assertEquals(1090L, current.updatedAtEpochSeconds)
        assertEquals(1, current.attempts)
    }

    @Test fun staleLeaseOwnerCannotCommitAckAfterAnotherWorkerReclaimsDelivery() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val event = OrionFederationRevocationJsonCodec.decode(raw)
        val staleClaim = outbox.claimDelivery(event.eventId, 1000L)!!
        val currentClaim = outbox.claimDelivery(event.eventId, 1090L)!!
        assertArrayEquals(raw, staleClaim.exactEventBytes)
        assertArrayEquals(raw, currentClaim.exactEventBytes)
        assertNotEquals(staleClaim.leaseId, currentClaim.leaseId)
        val verifier = object : OrionFederationRevocationAckVerifier {
            override fun verify(
                rawAck: ByteArray, rawEvent: ByteArray, event: OrionFederationRevocation,
                expectedResponder: OrionFederatedDevice, nowEpochSeconds: Long
            ) = OrionFederationRevocationAck(
                "123e4567-e89b-12d3-a456-426614174001", event.eventId,
                MessageDigest.getInstance("SHA-256").digest(rawEvent)
                    .joinToString("") { "%02x".format(it) },
                event.issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
                expectedResponder.deviceId, expectedResponder.signingKeyId,
                event.registryVersion, "APPLIED", nowEpochSeconds, ByteArray(64)
            )
        }
        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.acceptAck(event.eventId, byteArrayOf(8), responder, issuer.deviceId,
                verifier, 1091L, staleClaim.leaseId))
        val current = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, current.state)
        assertEquals(1090L, current.updatedAtEpochSeconds)
        assertNull(current.ackBytes)
    }


    @Test fun simultaneousWorkersCannotAcquireTheSameActiveDeliveryLease() {
        val (raw, issuer, responder) = fixture()
        val store = MemoryStore()
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val successfulClaims = AtomicInteger(0)
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val workers = List(2) {
            Thread {
                try {
                    ready.countDown()
                    check(start.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    if (outbox.claimDelivery(eventId, 1000L) != null) {
                        successfulClaims.incrementAndGet()
                    }
                } catch (failure: Throwable) {
                    failures.add(failure)
                }
            }.apply { start() }
        }

        assertTrue("Workers did not become ready", ready.await(5, java.util.concurrent.TimeUnit.SECONDS))
        start.countDown()
        workers.forEach { it.join(5000L) }
        assertTrue("A worker did not finish", workers.none { it.isAlive })
        assertTrue("Worker failed: ${failures.peek()}", failures.isEmpty())
        assertEquals(1, successfulClaims.get())
        val persisted = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, persisted.state)
        assertTrue(persisted.hasValidPayload())
        assertNotNull(persisted.leaseId)
    }


    @Test fun repeatedProcessCrashesEventuallyExhaustDeliveryLeaseBudget() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(MemoryStore())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId

        var claim = outbox.claimDelivery(eventId, 1000L)!!
        assertEquals(0, outbox.snapshot().single().attempts)

        // Each expired lease is an abandoned delivery attempt. Reclaiming it
        // rotates the opaque fence and increments the durable attempt counter.
        for (reclaim in 1 until OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS) {
            val now = 1000L + reclaim * OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
            val next = outbox.claimDelivery(eventId, now)!!
            assertNotEquals(claim.leaseId, next.leaseId)
            assertEquals(reclaim, outbox.snapshot().single().attempts)
            assertEquals("DELIVERY_LEASE_EXPIRED", outbox.snapshot().single().lastErrorCode)
            claim = next
        }

        val exhaustedAt = 1000L +
            OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS *
            OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
        assertNull(outbox.claimDelivery(eventId, exhaustedAt))
        val terminal = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.EXHAUSTED, terminal.state)
        assertEquals(OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS, terminal.attempts)
        assertEquals("DELIVERY_LEASE_EXPIRED", terminal.lastErrorCode)
        assertNull(terminal.leaseId)
        assertTrue(terminal.hasValidPayload())
    }


    @Test fun expiredLeaseCannotCommitLateAckBeforeAnotherWorkerReclaimsIt() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(MemoryStore())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 2000L))
        val event = OrionFederationRevocationJsonCodec.decode(raw)
        val claim = outbox.claimDelivery(event.eventId, 2000L)!!
        val verifierCalls = AtomicInteger(0)
        val verifier = OrionFederationRevocationAckVerifier { _, _, _, _, _ ->
            verifierCalls.incrementAndGet()
            null
        }

        // At the exact expiry boundary, the original worker is fenced even
        // though no replacement worker has yet acquired a new lease.
        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.acceptAck(event.eventId, byteArrayOf(1), responder, issuer.deviceId,
                verifier, 2090L, claim.leaseId))
        assertEquals(0, verifierCalls.get())
        val current = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, current.state)
        assertEquals(claim.leaseId, current.leaseId)
        assertNull(current.ackBytes)
    }

    @Test fun expiredLeaseCannotBeConvertedIntoRetryByLateWorker() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(MemoryStore())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 2000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val claim = outbox.claimDelivery(eventId, 2000L)!!

        assertEquals(OrionFederationRevocationOutboxResult.CONFLICT,
            outbox.scheduleRetryWithBackoff(eventId, 2090L, 60L,
                "LATE_TRANSPORT_FAILURE", claim.leaseId))
        val current = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, current.state)
        assertEquals(claim.leaseId, current.leaseId)
        assertEquals(0, current.attempts)
        assertEquals(2000L, current.updatedAtEpochSeconds)
    }

    @Test fun wallClockRollbackCannotReclaimOrCompleteAnActiveLease() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(MemoryStore())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 2000L))
        val eventId = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val claim = outbox.claimDelivery(eventId, 2000L)!!

        assertNull(outbox.claimDelivery(eventId, 1999L))
        assertNull(outbox.claimDelivery(eventId, 2089L))
        assertEquals(OrionFederationRevocationOutboxResult.INVALID,
            outbox.scheduleRetryWithBackoff(eventId, 1999L, 60L, "CLOCK_ROLLBACK", claim.leaseId))
        val afterRollback = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, afterRollback.state)
        assertEquals(claim.leaseId, afterRollback.leaseId)
        assertEquals(2000L, afterRollback.updatedAtEpochSeconds)

        val reclaimed = outbox.claimDelivery(eventId, 2090L)!!
        assertNotEquals(claim.leaseId, reclaimed.leaseId)
        assertEquals(1, outbox.snapshot().single().attempts)
    }

}
