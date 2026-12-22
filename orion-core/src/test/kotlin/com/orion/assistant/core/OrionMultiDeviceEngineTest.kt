package com.orion.assistant.core

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrionMultiDeviceEngineTest {
    private class Trust : OrionPeerTrustStore {
        val keys = mutableMapOf<String, String>()
        override fun isTrusted(deviceId: String, keyId: String) = keys[deviceId] == keyId
        override fun pin(device: OrionFederatedDevice): Boolean {
            if (device.deviceId in keys) return false
            keys[device.deviceId] = device.signingKeyId
            return true
        }
        override fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean =
            explicitlyApproved && keys.remove(deviceId) != null
    }

    private fun device(id: String, suffix: String = "A"): OrionFederatedDevice {
        val key = "public-key-$id-$suffix".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(key)
            .joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, hash, key)
    }

    private fun setup(): Triple<OrionMultiDeviceEngine, Trust, OrionFederatedDevice> {
        val trust = Trust()
        val peer = device("device-B-0001")
        val engine = OrionMultiDeviceEngine("device-A-0001", trust)
        return Triple(engine, trust, peer)
    }

    @Test fun discoveryNeverCreatesTrustAndExactPinnedKeyIsRequired() {
        val (engine, trust, peer) = setup()
        val seen = engine.observe(OrionPeerObservation(peer, 100, 12))
        assertEquals(OrionPeerLifecycle.DISCOVERED, seen?.lifecycle)
        assertFalse(trust.isTrusted(peer.deviceId, peer.signingKeyId))
        assertTrue(trust.pin(peer))
        assertEquals(OrionPeerLifecycle.PAIRED, engine.peer(peer.deviceId, 101)?.lifecycle)
    }

    @Test fun staleDiscoveryCannotOverwriteFreshPeerState() {
        val (engine, trust, peer) = setup()
        trust.pin(peer)
        engine.observe(OrionPeerObservation(peer, 200))
        val stale = engine.observe(OrionPeerObservation(peer, 150))
        assertEquals(200L, stale?.lastSeenEpochSeconds)
        assertEquals(OrionPeerLifecycle.PAIRED, stale?.lifecycle)
    }

    @Test fun changedPublicKeyDoesNotInheritPriorTrust() {
        val (engine, trust, peer) = setup()
        assertTrue(trust.pin(peer))
        engine.observe(OrionPeerObservation(peer, 100))
        val replacement = device(peer.deviceId, "B")
        assertEquals(OrionPeerLifecycle.DISCOVERED,
            engine.observe(OrionPeerObservation(replacement, 101))?.lifecycle)
    }

    @Test fun stalePeersBecomeOfflineAndCannotBeRevokedWithoutApproval() {
        val (engine, trust, peer) = setup()
        assertTrue(trust.pin(peer))
        engine.observe(OrionPeerObservation(peer, 100))
        assertEquals(OrionPeerLifecycle.OFFLINE, engine.peer(peer.deviceId, 281)?.lifecycle)
        assertFalse(engine.revoke(peer.deviceId, false))
        assertTrue(engine.revoke(peer.deviceId, true))
        assertEquals(OrionPeerLifecycle.REVOKED, engine.snapshots(282).single().lifecycle)
        assertEquals(OrionPeerLifecycle.REVOKED,
            engine.observe(OrionPeerObservation(peer, 283))?.lifecycle)
        assertFalse(engine.confirmPaired(peer, true, 284))
        assertTrue(trust.pin(peer))
        assertTrue(engine.confirmPaired(peer, true, 284))
        assertEquals(OrionPeerLifecycle.PAIRED, engine.peer(peer.deviceId, 285)?.lifecycle)
    }

    @Test fun syncPlanRequiresPairedPeerAndDomainConsent() {
        val (engine, trust, peer) = setup()
        val item = item("memory-1", OrionSyncDomain.KNOWLEDGE, 100)
        val request = OrionSyncRequest(peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE))
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        assertEquals(OrionMultiDeviceStatus.DENIED,
            engine.planSync(request, consent, listOf(item), emptyMap(), 150).status)
        trust.pin(peer)
        engine.observe(OrionPeerObservation(peer, 150))
        assertEquals(OrionMultiDeviceStatus.READY,
            engine.planSync(request, consent, listOf(item), emptyMap(), 150).status)
        assertEquals(OrionMultiDeviceStatus.DENIED, engine.planSync(
            request.copy(domains = setOf(OrionSyncDomain.DOCUMENTS)), consent,
            listOf(item), emptyMap(), 150).status)
    }

    @Test fun concurrentConflictStopsPlanForExplicitArbitration() {
        val (engine, trust, peer) = setup()
        trust.pin(peer)
        engine.observe(OrionPeerObservation(peer, 150))
        val remote = item("record-1", OrionSyncDomain.KNOWLEDGE, 128)
        val local = OrionSyncRecordVersion("record-1", "b".repeat(64),
            OrionVectorClock(mapOf("device-A-0001" to 1)))
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        val request = OrionSyncRequest(peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE))
        val result = engine.planSync(request, consent, listOf(remote),
            mapOf("record-1" to local), 150)
        assertEquals(OrionMultiDeviceStatus.APPROVAL_REQUIRED, result.status)
        assertTrue(result.batches.isEmpty())
    }

    @Test fun batchesAreBoundedAndDeterministic() {
        val (engine, trust, peer) = setup()
        trust.pin(peer)
        engine.observe(OrionPeerObservation(peer, 150))
        val items = (1..70).map { item("record-$it", OrionSyncDomain.KNOWLEDGE, 1024) }
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        val request = OrionSyncRequest(peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE))
        val result = engine.planSync(request, consent, items, emptyMap(), 150)
        assertEquals(OrionMultiDeviceStatus.READY, result.status)
        assertEquals(listOf(64, 6), result.batches.map { it.items.size })
        assertEquals(result.batches, engine.planSync(request, consent, items, emptyMap(), 150).batches)
    }

    @Test fun tombstonesRequireSeparateDeleteConsent() {
        val (engine, trust, peer) = setup()
        trust.pin(peer)
        engine.observe(OrionPeerObservation(peer, 150))
        val hash = "a".repeat(64)
        val tombstone = OrionSyncItemMetadata(
            OrionSyncDomain.KNOWLEDGE, "record-delete", hash, 64,
            OrionSyncRecordVersion("record-delete", hash,
                OrionVectorClock(mapOf("device-B-0001" to 2)), tombstone = true)
        )
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        val request = OrionSyncRequest(peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE))
        assertEquals(OrionMultiDeviceStatus.DENIED,
            engine.planSync(request, consent, listOf(tombstone), emptyMap(), 150).status)
        val approved = consent.copy(allowDeletes = true)
        val deleteRequest = request.copy(includeDeletes = true)
        assertEquals(OrionMultiDeviceStatus.READY,
            engine.planSync(deleteRequest, approved, listOf(tombstone), emptyMap(), 150).status)
    }

    @Test fun malformedOrOversizedMetadataFailsClosed() {
        val (engine, trust, peer) = setup()
        trust.pin(peer)
        engine.observe(OrionPeerObservation(peer, 150))
        val consent = OrionSyncConsent(setOf(OrionSyncDomain.KNOWLEDGE), 100, 200)
        val request = OrionSyncRequest(peer.deviceId, peer.signingKeyId, setOf(OrionSyncDomain.KNOWLEDGE))
        val bad = item("record-1", OrionSyncDomain.KNOWLEDGE, OrionMultiDeviceEngine.MAX_ITEM_BYTES + 1)
        assertEquals(OrionMultiDeviceStatus.DENIED,
            engine.planSync(request, consent, listOf(bad), emptyMap(), 150).status)
        assertEquals(OrionMultiDeviceStatus.DENIED,
            engine.planSync(request, consent, listOf(item("record-2", OrionSyncDomain.DOCUMENTS, 10)),
                emptyMap(), 150).status)
    }

    private fun item(id: String, domain: OrionSyncDomain, bytes: Long): OrionSyncItemMetadata {
        val hash = "a".repeat(64)
        val version = OrionSyncRecordVersion(id, hash,
            OrionVectorClock(mapOf("device-B-0001" to 1)))
        return OrionSyncItemMetadata(domain, id, hash, bytes, version)
    }
}
