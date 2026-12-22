package com.orion.assistant.core

import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class OrionFederationRevocationDeliveryCoordinatorTest {
    private class Store : OrionFederationRevocationOutboxStore {
        private val rows = linkedMapOf<String, OrionFederationRevocationOutboxEntry>()
        override fun loadAll() = rows.values.map { it.detachedCopy() }
        override fun put(entry: OrionFederationRevocationOutboxEntry): Boolean {
            rows[entry.eventId] = entry.detachedCopy()
            return true
        }
        private val archive = linkedMapOf<String, OrionFederationRevocationOutboxEntry>()
        override fun archiveAcknowledged(entry: OrionFederationRevocationOutboxEntry): Boolean {
            if (entry.state != OrionFederationRevocationDeliveryState.ACKNOWLEDGED ||
                entry.ackBytes == null) return false
            val previous = archive[entry.eventId]
            if (previous != null) return sameAcknowledgedSnapshot(previous, entry)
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
            rows.remove(eventId)
            return true
        }
    }

    private fun device(id: String, key: ByteArray): OrionFederatedDevice {
        val hash = MessageDigest.getInstance("SHA-256").digest(key)
            .joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, hash, key)
    }

    private fun fixture(): Triple<ByteArray, OrionFederatedDevice, OrionFederatedDevice> {
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-peer-000001", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(
            issuer, "target-device-0001", "a".repeat(64),
            "123e4567-e89b-12d3-a456-426614174000", 4L, 900L, ByteArray(64) { 7 }
        )
        return Triple(OrionFederationRevocationJsonCodec.encode(event), issuer, responder)
    }

    private fun verifier(result: String = "APPLIED") =
        object : OrionFederationRevocationAckVerifier {
            override fun verify(
                rawAck: ByteArray,
                rawEvent: ByteArray,
                event: OrionFederationRevocation,
                expectedResponder: OrionFederatedDevice,
                nowEpochSeconds: Long
            ): OrionFederationRevocationAck {
                val digest = MessageDigest.getInstance("SHA-256").digest(rawEvent)
                    .joinToString("") { "%02x".format(it) }
                return OrionFederationRevocationAck(
                    "123e4567-e89b-12d3-a456-426614174001", event.eventId, digest,
                    event.issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
                    expectedResponder.deviceId, expectedResponder.signingKeyId,
                    event.registryVersion, result, nowEpochSeconds, ByteArray(64)
                )
            }
        }

    @Test fun sendsExactPersistedBytesAndRequiresVerifiedAck() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        var sent: ByteArray? = null
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { endpoint, bytes ->
                assertEquals("https://peer.example/api/federation/revocations", endpoint)
                sent = bytes.copyOf()
                OrionFederationRevocationTransportResponse(
                    200, "application/orion-revocation-ack+json", byteArrayOf(9)
                )
            },
            verifier(), issuer.deviceId
        )
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        assertEquals(OrionFederationRevocationDeliveryResult.ACKNOWLEDGED,
            coordinator.deliver(id, responder, "https://peer.example/api/federation/revocations", 1000L))
        assertArrayEquals(raw, sent)
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED, outbox.snapshot().single().state)
    }

    @Test fun quarantinesUnauthenticatedAckInsteadOfRetryingIt() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val invalidVerifier = OrionFederationRevocationAckVerifier { _, _, _, _, _ -> null }
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { _, _ ->
                OrionFederationRevocationTransportResponse(
                    200, "application/orion-revocation-ack+json", byteArrayOf(0x7f)
                )
            },
            invalidVerifier, issuer.deviceId
        )
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        assertEquals(OrionFederationRevocationDeliveryResult.ACK_REJECTED,
            coordinator.deliver(
                id, responder,
                "https://peer.example/api/federation/revocations", 1000L
            ))
        val entry = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.REJECTED, entry.state)
        assertEquals("ACK_VERIFICATION_FAILED", entry.lastErrorCode)
        assertArrayEquals(byteArrayOf(0x7f), entry.ackBytes)
    }

    @Test fun lateTransportAckCannotCompleteAfterLeaseWasReclaimed() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        var replacementLease: String? = null
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { _, _ ->
                replacementLease = outbox.claimDelivery(
                    id, 1000L + OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
                )?.leaseId
                OrionFederationRevocationTransportResponse(
                    200, "application/orion-revocation-ack+json", byteArrayOf(9)
                )
            },
            verifier(), issuer.deviceId
        )

        assertEquals(OrionFederationRevocationDeliveryResult.OUTBOX_ERROR,
            coordinator.deliver(
                id, responder, "https://peer.example/api/federation/revocations", 1000L
            ))
        val current = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, current.state)
        assertNotNull(replacementLease)
        assertEquals(replacementLease, current.leaseId)
        assertNull(current.ackBytes)
    }

    @Test fun rejectsHttpsEndpointOutsideTheRevocationRoute() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { _, _ ->
                fail("Transport must not be called for a non-canonical route")
                OrionFederationRevocationTransportResponse(200, "", byteArrayOf())
            },
            verifier(), issuer.deviceId
        )
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        assertEquals(OrionFederationRevocationDeliveryResult.INVALID_ENDPOINT,
            coordinator.deliver(id, responder, "https://peer.example/revoke", 1000L))
        assertEquals(OrionFederationRevocationDeliveryResult.INVALID_ENDPOINT,
            coordinator.deliver(
                id, responder,
                "https://peer.example/api/federation/revocations?redirect=1", 1000L
            ))
        assertEquals(OrionFederationRevocationDeliveryState.PENDING, outbox.snapshot().single().state)
    }

    @Test fun retryDelayGrowsExponentiallyAndRemainsBounded() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { _, _ ->
                OrionFederationRevocationTransportResponse(503, "application/octet-stream", byteArrayOf())
            },
            verifier(), issuer.deviceId
        )
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val endpoint = "https://peer.example/api/federation/revocations"
        assertEquals(OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED,
            coordinator.deliver(id, responder, endpoint, 1000L))
        assertEquals(1060L, outbox.snapshot().single().nextAttemptAtEpochSeconds)
        assertEquals(OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED,
            coordinator.deliver(id, responder, endpoint, 1060L))
        assertEquals(1180L, outbox.snapshot().single().nextAttemptAtEpochSeconds)
    }

    @Test fun deliveryClaimPreventsConcurrentDuplicateAndRecoversExpiredLease() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId

        assertArrayEquals(raw, outbox.claimDelivery(id, 1000L)?.exactEventBytes)
        assertNull(outbox.claimDelivery(id, 1001L)?.exactEventBytes)
        assertArrayEquals(
            raw,
            outbox.claimDelivery(
                id,
                1000L + OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
            )?.exactEventBytes
        )
        assertNull(outbox.claimDelivery(
            id,
            1001L + OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
        ))
    }

    @Test fun rejectsPlainHttpAndSchedulesRetryForNonSuccessResponse() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        var called = false
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { _, _ ->
                called = true
                OrionFederationRevocationTransportResponse(503, "application/octet-stream", byteArrayOf())
            },
            verifier(), issuer.deviceId
        )
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        assertEquals(OrionFederationRevocationDeliveryResult.INVALID_ENDPOINT,
            coordinator.deliver(id, responder, "http://peer.example/revoke", 1000L))
        assertFalse(called)
        assertEquals(OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED,
            coordinator.deliver(id, responder, "https://peer.example/api/federation/revocations", 1000L))
        assertEquals(OrionFederationRevocationDeliveryState.PENDING, outbox.snapshot().single().state)
        assertEquals(1, outbox.snapshot().single().attempts)
    }
    @Test fun transportExceptionAndOversizedAckAreRetriedWithAuditCodes() {
        val (raw, issuer, responder) = fixture()
        val outbox = OrionFederationRevocationOutbox(Store())
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        var mode = 0
        val coordinator = OrionFederationRevocationDeliveryCoordinator(
            outbox,
            OrionFederationRevocationTransport { _, _ ->
                when (mode) {
                    0 -> throw IllegalStateException("simulated connection interruption")
                    else -> OrionFederationRevocationTransportResponse(
                        200, "application/orion-revocation-ack+json",
                        ByteArray(OrionFederationRevocationAckJsonCodec.MAX_BYTES + 1)
                    )
                }
            },
            verifier(), issuer.deviceId
        )
        val id = OrionFederationRevocationJsonCodec.decode(raw).eventId
        val endpoint = "https://peer.example/api/federation/revocations"

        assertEquals(OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED,
            coordinator.deliver(id, responder, endpoint, 1000L))
        val afterTransportFailure = outbox.snapshot().single()
        assertEquals("TRANSPORT_ERROR", afterTransportFailure.lastErrorCode)
        assertEquals(1, afterTransportFailure.attempts)
        assertEquals(1060L, afterTransportFailure.nextAttemptAtEpochSeconds)

        mode = 1
        assertEquals(OrionFederationRevocationDeliveryResult.RETRY_SCHEDULED,
            coordinator.deliver(id, responder, endpoint, 1060L))
        val afterOversizedAck = outbox.snapshot().single()
        assertEquals("RESPONSE_TOO_LARGE", afterOversizedAck.lastErrorCode)
        assertEquals(2, afterOversizedAck.attempts)
        assertEquals(1180L, afterOversizedAck.nextAttemptAtEpochSeconds)
    }

}
