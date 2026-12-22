package com.orion.assistant.core

import java.security.MessageDigest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FederationProtocolTest {
    private fun device(id: String): OrionFederatedDevice {
        val key = ("public-key-" + id).toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(key).joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, hash, key)
    }
    private class Trust : OrionPeerTrustStore {
        val peers = mutableMapOf<String, String>()
        override fun isTrusted(deviceId: String, keyId: String) =
            peers[deviceId]?.let { keyId.isEmpty() || it == keyId } == true
        override fun pin(device: OrionFederatedDevice): Boolean {
            if (device.deviceId in peers) return false
            peers[device.deviceId] = device.signingKeyId
            return true
        }
        override fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean =
            explicitlyApproved && peers.remove(deviceId) != null
    }

    @Test fun pairingRequiresValidProofAndExplicitApproval() {
        val a = device("device-A-0001")
        val b = device("device-B-0001")
        val now = Instant.parse("2026-11-29T12:00:00Z")
        val invite = OrionPairingInvitation.create(a, now)
        val challenge = OrionPairingChallenge(invite.invitationId, b, ByteArray(32) { 7 }, byteArrayOf(1, 2, 3) + ByteArray(61), ByteArray(64) { 9 })
        val trust = Trust()
        val verifier = OrionSignatureVerifier { _, _, signature -> signature.size == 64 }
        assertEquals(OrionPairingStatus.APPROVAL_REQUIRED,
            OrionPairingProtocol.verify(invite, challenge, now, verifier, trust, false).status)
        assertEquals(OrionPairingStatus.PAIRED,
            OrionPairingProtocol.verify(invite, challenge, now, verifier, trust, true).status)
        assertTrue(trust.isTrusted(b.deviceId, b.signingKeyId))
    }

    @Test fun invalidProofAndExpiredInvitationAreRejected() {
        val a = device("device-A-0001")
        val b = device("device-B-0001")
        val now = Instant.parse("2026-11-29T12:00:00Z")
        val invite = OrionPairingInvitation.create(a, now)
        val challenge = OrionPairingChallenge(invite.invitationId, b, ByteArray(32), ByteArray(64), ByteArray(64))
        val trust = Trust()
        assertEquals(OrionPairingStatus.REJECTED,
            OrionPairingProtocol.verify(invite, challenge, now, OrionSignatureVerifier { _, _, _ -> false }, trust, true).status)
        assertEquals(OrionPairingStatus.EXPIRED,
            OrionPairingProtocol.verify(invite, challenge, now.plusSeconds(301), OrionSignatureVerifier { _, _, _ -> true }, trust, true).status)
    }


    @Test fun pairingRequiresBothInitiatorAndResponderProofs() {
        val a = device("device-A-0001")
        val b = device("device-B-0001")
        val now = Instant.parse("2026-11-29T12:00:00Z")
        val invite = OrionPairingInvitation.create(a, now)
        val challenge = OrionPairingChallenge(
            invite.invitationId, b, ByteArray(32), ByteArray(64), ByteArray(64)
        )
        val trust = Trust()
        val responderOnly = OrionSignatureVerifier { device, _, _ -> device.deviceId == b.deviceId }
        assertEquals(OrionPairingStatus.REJECTED,
            OrionPairingProtocol.verify(invite, challenge, now, responderOnly, trust, true).status)
    }

    @Test fun replayGuardRejectsDuplicatesAndLargeGaps() {
        val guard = OrionReplayGuard()
        assertTrue(guard.accept("0123456789abcdef", 0))
        assertFalse(guard.accept("0123456789abcdef", 0))
        assertFalse(guard.accept("0123456789abcdef", 100))
        assertTrue(guard.accept("0123456789abcdef", 2))
        assertFalse(guard.accept("0123456789abcdef", 1))
    }

    @Test fun replayGuardAcceptsEverySessionIdCharacterAllowedByWireProtocol() {
        val guard = OrionReplayGuard()
        val session = "Session-ABCDEF0123"
        assertTrue(guard.accept(session, 0L))
        assertFalse(guard.accept(session, 0L))
    }

    @Test fun vectorClockDistinguishesCausalityAndConcurrency() {
        val a = OrionVectorClock(mapOf("device-A-0001" to 2))
        val b = OrionVectorClock(mapOf("device-A-0001" to 3))
        val c = OrionVectorClock(mapOf("device-B-0001" to 1))
        assertEquals(CausalOrder.BEFORE, a.compare(b))
        assertEquals(CausalOrder.CONCURRENT, a.compare(c))
        assertEquals(3L, a.merge(b).counters["device-A-0001"])
    }

    @Test fun conflictResolverNeverSilentlyChoosesConcurrentContent() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val a = OrionSyncRecordVersion("memory-1", hashA, OrionVectorClock(mapOf("device-A-0001" to 1)))
        val b = OrionSyncRecordVersion("memory-1", hashB, OrionVectorClock(mapOf("device-B-0001" to 1)))
        assertEquals(OrionConflictDecision.MERGE_REQUIRED, OrionSyncConflictResolver.decide(a, b))
        assertEquals(OrionConflictDecision.ACCEPT_REMOTE,
            OrionSyncConflictResolver.decide(a, b.copy(clock = OrionVectorClock(mapOf("device-A-0001" to 2)))))
    }

    @Test fun syncRequiresPinnedExactKeyAndPerDomainConsent() {
        val peer = device("device-B-0001")
        val trust = Trust()
        assertTrue(trust.pin(peer))
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        val request = OrionSyncRequest(peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE))
        assertTrue(OrionSyncPolicy.validate(request, "device-A-0001", consent, trust, nowEpochSeconds = 150))
        assertFalse(OrionSyncPolicy.validate(request, "device-A-0001", consent, trust, nowEpochSeconds = 201))
        assertFalse(OrionSyncPolicy.validate(request.copy(peerKeyId = "0".repeat(64)),
            "device-A-0001", consent, trust, nowEpochSeconds = 150))
        assertFalse(OrionSyncPolicy.validate(request.copy(domains = setOf(OrionSyncDomain.CONVERSATIONS)),
            "device-A-0001", consent, trust, nowEpochSeconds = 150))
    }


    @Test fun syncV1AllowlistMatchesTermuxAndExcludesPrivateDomains() {
        assertEquals("KNOWLEDGE", OrionSyncDomain.KNOWLEDGE.wireDomain)
        assertEquals("DOCUMENT", OrionSyncDomain.DOCUMENTS.wireDomain)
        assertEquals("TASK", OrionSyncDomain.TASKS.wireDomain)
        assertTrue(OrionSyncDomain.KNOWLEDGE.isWireSyncable)
        assertTrue(OrionSyncDomain.DOCUMENTS.isWireSyncable)
        assertTrue(OrionSyncDomain.TASKS.isWireSyncable)
        assertFalse(OrionSyncDomain.MEMORY.isWireSyncable)
        assertFalse(OrionSyncDomain.CONVERSATIONS.isWireSyncable)
        assertFalse(OrionSyncDomain.SETTINGS.isWireSyncable)
    }

    @Test fun deleteSynchronizationRequiresSeparateConsent() {
        val peer = device("device-B-0001")
        val trust = Trust()
        assertTrue(trust.pin(peer))
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        val request = OrionSyncRequest(
            peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE), includeDeletes = true
        )
        assertFalse(OrionSyncPolicy.validate(request, "device-A-0001", consent, trust, nowEpochSeconds = 150))
        val approved = consent.copy(allowDeletes = true)
        assertTrue(OrionSyncPolicy.validate(request, "device-A-0001", approved, trust, nowEpochSeconds = 150))
    }

    @Test fun durableReplayGuardDelegatesAtomicStateAcrossGuardInstances() {
        val persisted = mutableMapOf<String, Long>()
        val store = OrionReplaySequenceStore { session, sequence, gap ->
            val previous = persisted[session]
            if (previous == null) {
                if (sequence >= gap) false else {
                    persisted[session] = sequence
                    true
                }
            } else if (sequence > previous && sequence - previous <= gap) {
                persisted[session] = sequence
                true
            } else false
        }
        val firstProcess = OrionDurableReplayGuard(store)
        assertTrue(firstProcess.accept("0123456789abcdef", 0L))
        assertTrue(firstProcess.accept("0123456789abcdef", 2L))
        val restartedProcess = OrionDurableReplayGuard(store)
        assertFalse(restartedProcess.accept("0123456789abcdef", 2L))
        assertTrue(restartedProcess.accept("0123456789abcdef", 3L))
    }

    @Test fun pairwiseSyncKeyScheduleIsReciprocalDirectionalAndVersioned() {
        val secret = "authenticated-ecdh-shared-secret-material-32".toByteArray()
        val a = "device-A-0001"
        val b = "device-B-0001"
        val aKey = "a".repeat(64)
        val bKey = "b".repeat(64)
        val fromA = OrionSyncKeySchedule.derivePairwiseKey(
            secret, a, b, aKey, bKey, a, b, 1
        )
        val fromB = OrionSyncKeySchedule.derivePairwiseKey(
            secret, b, a, bKey, aKey, a, b, 1
        )
        val reverse = OrionSyncKeySchedule.derivePairwiseKey(
            secret, a, b, aKey, bKey, b, a, 1
        )
        val rotated = OrionSyncKeySchedule.derivePairwiseKey(
            secret, a, b, aKey, bKey, a, b, 2
        )
        assertTrue(fromA.contentEquals(fromB))
        assertEquals(
            "e5a6e89003f98741a9e36857224ac7019abca2322dbd97d9f4b9e77aebdb2d46",
            fromA.joinToString("") { "%02x".format(it) }
        )
        assertFalse(fromA.contentEquals(reverse))
        assertFalse(fromA.contentEquals(rotated))
    }

    @Test fun sharedKotlinPythonAeadEnvelopeVectorMatchesExactly() {
        val sender = "device-A-0001"
        val recipient = "device-B-0001"
        val secret = "authenticated-ecdh-shared-secret-material-32".toByteArray()
        val key = OrionSyncKeySchedule.derivePairwiseKey(
            secret, sender, recipient, "a".repeat(64), "b".repeat(64),
            sender, recipient, 1
        )
        val deterministicRandom = object : java.security.SecureRandom() {
            override fun nextBytes(bytes: ByteArray) {
                bytes.indices.forEach { bytes[it] = it.toByte() }
            }
        }
        val cipher = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { _, _, _, _ -> key },
            random = deterministicRandom
        )
        val envelope = cipher.encrypt(
            "signed-wire-message".toByteArray(),
            sender, recipient, "0123456789abcdef", 4L
        )
        assertEquals(
            "4f52494f4e2d53594e432d414541440100000001000d6465766963652d412d30303031000d6465766963652d422d303030310010303132333435363738396162636465660000000000000004000102030405060708090a0b17909337d6942c53642d486e1657f5c7530610dc509268ccf49e3fe5924d7e7cb98134",
            envelope.joinToString("") { "%02x".format(it) }
        )
    }

    @Test fun syncWireCipherAuthenticatesPeerSessionSequenceAndPayload() {
        val key = ByteArray(32) { 7 }
        val cipher = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { _, version, _, _ -> require(version == 1); key.copyOf() }
        )
        val encrypted = cipher.encrypt(
            "signed-wire-message".toByteArray(),
            "device-A-0001", "device-B-0001", "0123456789abcdef", 4L
        )
        val clear = cipher.decrypt(
            encrypted, "device-A-0001", "device-B-0001", "0123456789abcdef", 4L
        )
        assertEquals("signed-wire-message", clear.toString(Charsets.UTF_8))
        val changed = encrypted.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFalse(runCatching {
            cipher.decrypt(changed, "device-A-0001", "device-B-0001", "0123456789abcdef", 4L)
        }.isSuccess)
        assertFalse(runCatching {
            cipher.decrypt(encrypted, "device-A-0001", "device-B-0001", "0123456789abcdef", 5L)
        }.isSuccess)
        assertFalse(runCatching {
            cipher.decrypt(encrypted, "device-A-0001", "device-C-0001", "0123456789abcdef", 4L)
        }.isSuccess)
    }

    @Test fun syncWireCipherRequiresPeerScopedVersionedAes256Key() {
        val cipher = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { _, _, _, _ -> ByteArray(16) }
        )
        assertFalse(runCatching {
            cipher.encrypt(
                byteArrayOf(1), "device-A-0001", "device-B-0001",
                "0123456789abcdef", 0L
            )
        }.isSuccess)
    }

    @Test fun transportMustBeAuthenticatedEncryptedAndCorrectPeer() {
        val channel = object : OrionSecurePeerChannel {
            override val peerDeviceId = "device-B-0001"
            override val isAuthenticated = true
            override val isEncrypted = true
            override fun send(frame: ByteArray) {}
            override fun receive(maxBytes: Int): ByteArray? = null
            override fun close() {}
        }
        assertTrue(OrionFederationChannelPolicy.mayExchange(channel, "device-B-0001"))
        assertFalse(OrionFederationChannelPolicy.mayExchange(channel, "device-C-0001"))
    }

    @Test fun federationRevocationRequiresAuthorizedIssuerAndValidSignature() {
        val issuer = device("admin-device-0001")
        val target = device("target-device-001")
        val event = OrionFederationRevocation(
            issuer, target.deviceId, target.signingKeyId,
            "00000000-0000-4000-8000-000000000001", 4L, 1_798_800_000L,
            ByteArray(64) { 7 }
        )
        var applied = 0
        val store = OrionFederationRevocationStore {
            applied += 1
            OrionRevocationApplyResult.APPLIED
        }
        val validVerifier = OrionSignatureVerifier { _, payload, signature ->
            payload.isNotEmpty() && signature.size == 64
        }
        assertEquals(OrionRevocationApplyResult.REJECTED,
            OrionFederationRevocationProtocol.verifyAndApply(
                event, validVerifier, { false }, store
            ))
        assertEquals(0, applied)
        assertEquals(OrionRevocationApplyResult.REJECTED,
            OrionFederationRevocationProtocol.verifyAndApply(
                event, OrionSignatureVerifier { _, _, _ -> false }, { true }, store
            ))
        assertEquals(0, applied)
        assertEquals(OrionRevocationApplyResult.APPLIED,
            OrionFederationRevocationProtocol.verifyAndApply(
                event, validVerifier, { it.deviceId == issuer.deviceId }, store
            ))
        assertEquals(1, applied)
    }

    @Test fun federationRevocationRejectsMalformedAndSelfRevocationEvents() {
        val issuer = device("admin-device-0001")
        val target = device("target-device-001")
        val base = OrionFederationRevocation(
            issuer, target.deviceId, target.signingKeyId,
            "00000000-0000-4000-8000-000000000001", 1L, 1_798_800_000L,
            ByteArray(64) { 1 }
        )
        assertTrue(base.isStructurallyValid())
        assertFalse(base.copy(targetSigningKeyId = "bad").isStructurallyValid())
        assertFalse(base.copy(registryVersion = 0L).isStructurallyValid())
        assertFalse(base.copy(eventId = "not-a-uuid").isStructurallyValid())
        assertFalse(base.copy(eventId = "00000000-0000-4000-8000-00000000000A").isStructurallyValid())
        assertFalse(base.copy(signature = ByteArray(63)).isStructurallyValid())
        assertFalse(base.copy(targetDeviceId = issuer.deviceId,
            targetSigningKeyId = issuer.signingKeyId).isStructurallyValid())
        assertTrue(base.signingPayload().toString(Charsets.UTF_8)
            .startsWith("ORION-FEDERATION-REVOCATION-V1\n"))
    }

}
