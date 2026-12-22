package com.orion.assistant

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationRevocationOutboxStore
import com.orion.assistant.core.OrionFederatedDevice
import com.orion.assistant.core.OrionFederationRevocation
import com.orion.assistant.core.OrionFederationRevocationDeliveryState
import com.orion.assistant.core.OrionFederationRevocationJsonCodec
import com.orion.assistant.core.OrionFederationRevocationOutbox
import com.orion.assistant.core.OrionFederationRevocationOutboxEntry
import com.orion.assistant.core.OrionFederationRevocationOutboxResult
import com.orion.assistant.core.OrionFederationRevocationAck
import com.orion.assistant.core.OrionFederationRevocationAckVerifier
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreFederationRevocationOutboxStoreTest {
    private lateinit var testStorageDirectory: File
    private val testKeyAlias = "orion.test.federation-revocation-outbox.aes256.v1"

    @Before
    fun resetDedicatedOutboxStorage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        testStorageDirectory = File(context.cacheDir, "orion-revocation-outbox-instrumentation")
        if (testStorageDirectory.exists()) {
            assertTrue("Could not clear isolated test storage", testStorageDirectory.deleteRecursively())
        }
        assertTrue(testStorageDirectory.mkdirs() || testStorageDirectory.isDirectory)
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(testKeyAlias)) keyStore.deleteEntry(testKeyAlias)

    }

    private fun installLegacyFixtureKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(testKeyAlias)) keyStore.deleteEntry(testKeyAlias)
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc").delete()
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc.bak").delete()
        // Compatibility-only test key for constructing authenticated V1 fixtures.
        // Production aliases continue to require randomized encryption.
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    testKeyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(false)
                    .build()
            )
        }.generateKey()

        // Leave a valid empty V1 envelope so store initialization sees an existing
        // snapshot while the compatibility-only key is installed.
        val clear = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { output ->
                output.writeInt(1)
                output.writeInt(0)
            }
        }.toByteArray()
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey(testKeyAlias, null) as javax.crypto.SecretKey
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc")
            .writeBytes(aad + nonce + cipher.doFinal(clear))
    }

    private fun newStore(context: android.content.Context) =
        AndroidKeystoreFederationRevocationOutboxStore(
            context, storageDirectory = testStorageDirectory, keyAlias = testKeyAlias
        )

    private fun encodeAck(ack: OrionFederationRevocationAck): ByteArray {
        val fields = sortedMapOf(
            "ack_id" to "\"${ack.ackId}\"",
            "event_fingerprint" to "\"${ack.eventFingerprint}\"",
            "event_id" to "\"${ack.eventId}\"",
            "issued_at" to ack.issuedAtEpochSeconds.toString(),
            "issuer_device_id" to "\"${ack.issuerDeviceId}\"",
            "protocol" to "\"ORION-FEDERATION-REVOCATION-ACK\"",
            "registry_version" to ack.registryVersion.toString(),
            "responder_device_id" to "\"${ack.responderDeviceId}\"",
            "responder_signing_key_id" to "\"${ack.responderSigningKeyId}\"",
            "result" to "\"${ack.result}\"",
            "signature_base64" to "\"${Base64.getEncoder().encodeToString(ack.signature)}\"",
            "target_device_id" to "\"${ack.targetDeviceId}\"",
            "target_signing_key_id" to "\"${ack.targetSigningKeyId}\"",
            "version" to "1"
        )
        return fields.entries.joinToString(",", "{", "}") {
            "\"${it.key}\":${it.value}"
        }.toByteArray()
    }

    private fun device(id: String, publicKey: ByteArray): OrionFederatedDevice {
        val keyId = MessageDigest.getInstance("SHA-256").digest(publicKey)
            .joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, keyId, publicKey)
    }

    @Test
    fun independentOutboxInstancesCannotClaimTheSamePersistedLease() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-peer-000001", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(
            issuer, "target-device-0099", "f".repeat(64),
            UUID.randomUUID().toString(), 9L, 1900L, ByteArray(64) { 12 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val initial = OrionFederationRevocationOutbox(newStore(context))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            initial.enqueue(raw, issuer, responder, true, 2000L))

        // These independent instances load the same PENDING snapshot. Their
        // in-memory monitors are distinct; the encrypted store's process lock
        // and transition validator must arbitrate the actual durable claim.
        val workerA = OrionFederationRevocationOutbox(newStore(context))
        val workerB = OrionFederationRevocationOutbox(newStore(context))
        val first = workerA.claimDelivery(event.eventId, 2000L)!!
        assertNull(workerB.claimDelivery(event.eventId, 2000L))

        val persisted = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, persisted.state)
        assertEquals(first.leaseId, persisted.leaseId)

        // A newly opened worker observes the durable lease and may recover it
        // only at expiry, rotating the opaque fence.
        val recoveredWorker = OrionFederationRevocationOutbox(newStore(context))
        assertNull(recoveredWorker.claimDelivery(event.eventId, 2089L))
        val recovered = recoveredWorker.claimDelivery(event.eventId, 2090L)!!
        assertNotEquals(first.leaseId, recovered.leaseId)
        val afterRecovery = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(1, afterRecovery.attempts)
        assertEquals(recovered.leaseId, afterRecovery.leaseId)
    }

    @Test
    fun encryptedSnapshotSurvivesRestartAndPreservesExactEventBytes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-peer-000001", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(
            issuer, "target-device-0001", "a".repeat(64),
            UUID.randomUUID().toString(), 4L, 900L, ByteArray(64) { 7 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val firstStore = newStore(context)
        val firstOutbox = OrionFederationRevocationOutbox(firstStore)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            firstOutbox.enqueue(raw, issuer, responder, true, 1000L))
        val firstClaim = firstOutbox.claimDelivery(event.eventId, 1000L)!!
        assertArrayEquals(raw, firstClaim.exactEventBytes)

        val file = File(testStorageDirectory, "orion-federation-revocation-outbox.enc")
        assertTrue(file.isFile)
        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1)
            .contains(raw.toString(Charsets.ISO_8859_1)))

        val restoredStore = newStore(context)
        val restored = OrionFederationRevocationOutbox(restoredStore)
        val entry = restored.snapshot().single()
        assertEquals(event.eventId, entry.eventId)
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, entry.state)
        assertEquals(firstClaim.leaseId, entry.leaseId)
        assertArrayEquals(raw, entry.eventBytes)
        assertNull(restored.loadForDelivery(event.eventId, 1001L))
        assertNull(restored.claimDelivery(event.eventId, 1001L))

        // A same-state write must not rewrite lease metadata or its audit trail.
        assertFalse(restoredStore.put(entry.copy(
            updatedAtEpochSeconds = 1001L,
            lastErrorCode = "FORGED_STATE_CHANGE"
        )))

        val changed = raw.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFalse(restoredStore.put(entry.copy(eventBytes = changed)))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            restored.scheduleRetryWithBackoff(event.eventId, 1001L, 30L, "NETWORK_ERROR", firstClaim.leaseId))
        val afterRetry = OrionFederationRevocationOutbox(
            newStore(context)
        ).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.PENDING, afterRetry.state)
        assertArrayEquals(raw, afterRetry.eventBytes)

        val secondClaim = restored.claimDelivery(event.eventId, 1031L)!!
        val negativeAck = OrionFederationRevocationAck(
            UUID.randomUUID().toString(), event.eventId,
            MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { "%02x".format(it) },
            issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
            responder.deviceId, responder.signingKeyId, event.registryVersion,
            "STALE_REGISTRY_VERSION", 1032L, ByteArray(64) { 8 }
        )
        val negativeAckBytes = encodeAck(negativeAck)
        val negativeVerifier = object : OrionFederationRevocationAckVerifier {
            override fun verify(rawAck: ByteArray, rawEvent: ByteArray,
                event: OrionFederationRevocation, expectedResponder: OrionFederatedDevice,
                nowEpochSeconds: Long) = negativeAck
        }
        assertEquals(OrionFederationRevocationOutboxResult.ACK_REJECTED,
            restored.acceptAck(event.eventId, negativeAckBytes, responder, issuer.deviceId,
                negativeVerifier, 1032L, secondClaim.leaseId))
        val terminal = OrionFederationRevocationOutbox(
            newStore(context)
        ).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.CONFLICT, terminal.state)
        assertArrayEquals(negativeAckBytes, terminal.ackBytes)

        // A malformed/unverifiable response must also be durably quarantined.
        // It is forensic evidence, not a valid ACK, so storage must preserve
        // bounded bytes without trying to decode them as the ACK protocol.
        val secondEvent = OrionFederationRevocation(
            issuer, "target-device-0002", "b".repeat(64),
            UUID.randomUUID().toString(), 5L, 901L, ByteArray(64) { 9 }
        )
        val secondRaw = OrionFederationRevocationJsonCodec.encode(secondEvent)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            restored.enqueue(secondRaw, issuer, responder, true, 1040L))
        val secondEventClaim = restored.claimDelivery(secondEvent.eventId, 1040L)!!
        assertArrayEquals(secondRaw, secondEventClaim.exactEventBytes)
        val malformedAck = byteArrayOf(0x7f, 0x00, 0x01)
        val invalidVerifier = OrionFederationRevocationAckVerifier { _, _, _, _, _ -> null }
        assertEquals(OrionFederationRevocationOutboxResult.ACK_REJECTED,
            restored.acceptAck(secondEvent.eventId, malformedAck, responder,
                issuer.deviceId, invalidVerifier, 1041L, secondEventClaim.leaseId))
        val quarantined = OrionFederationRevocationOutbox(
            newStore(context)
        ).snapshot().first { it.eventId == secondEvent.eventId }
        assertEquals(OrionFederationRevocationDeliveryState.REJECTED, quarantined.state)
        assertEquals("ACK_VERIFICATION_FAILED", quarantined.lastErrorCode)
        assertArrayEquals(malformedAck, quarantined.ackBytes)

        // Also preserve a parseable ACK whose signed context points at a
        // different event; it is still untrusted for this outbox row.
        val thirdEvent = OrionFederationRevocation(
            issuer, "target-device-0003", "c".repeat(64),
            UUID.randomUUID().toString(), 6L, 902L, ByteArray(64) { 10 }
        )
        val thirdRaw = OrionFederationRevocationJsonCodec.encode(thirdEvent)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            restored.enqueue(thirdRaw, issuer, responder, true, 1050L))
        val thirdEventClaim = restored.claimDelivery(thirdEvent.eventId, 1050L)!!
        assertArrayEquals(thirdRaw, thirdEventClaim.exactEventBytes)
        val wrongContextAck = OrionFederationRevocationAck(
            UUID.randomUUID().toString(), UUID.randomUUID().toString(),
            MessageDigest.getInstance("SHA-256").digest(thirdRaw)
                .joinToString("") { "%02x".format(it) },
            issuer.deviceId, thirdEvent.targetDeviceId, thirdEvent.targetSigningKeyId,
            responder.deviceId, responder.signingKeyId, thirdEvent.registryVersion,
            "APPLIED", 1051L, ByteArray(64) { 11 }
        )
        val wrongContextBytes = encodeAck(wrongContextAck)
        val wrongContextVerifier = object : OrionFederationRevocationAckVerifier {
            override fun verify(rawAck: ByteArray, rawEvent: ByteArray,
                event: OrionFederationRevocation, expectedResponder: OrionFederatedDevice,
                nowEpochSeconds: Long) = wrongContextAck
        }
        assertEquals(OrionFederationRevocationOutboxResult.ACK_REJECTED,
            restored.acceptAck(thirdEvent.eventId, wrongContextBytes, responder,
                issuer.deviceId, wrongContextVerifier, 1051L, thirdEventClaim.leaseId))
        val contextQuarantine = OrionFederationRevocationOutbox(
            newStore(context)
        ).snapshot().first { it.eventId == thirdEvent.eventId }
        assertEquals("ACK_CONTEXT_MISMATCH", contextQuarantine.lastErrorCode)
        assertArrayEquals(wrongContextBytes, contextQuarantine.ackBytes)
        // The storage adapter itself must not allow deletion of conflict,
        // rejected, pending or in-flight evidence. Cleanup is ACK-only.
        assertFalse(restoredStore.remove(event.eventId))
        assertFalse(restoredStore.remove(secondEvent.eventId))
        assertFalse(restoredStore.remove(thirdEvent.eventId))

        val fourthEvent = OrionFederationRevocation(
            issuer, "target-device-0004", "e".repeat(64),
            UUID.randomUUID().toString(), 8L, 903L, ByteArray(64) { 13 }
        )
        val fourthRaw = OrionFederationRevocationJsonCodec.encode(fourthEvent)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            restored.enqueue(fourthRaw, issuer, responder, true, 1060L))
        assertFalse(restoredStore.remove(fourthEvent.eventId))
        val fourthEventClaim = restored.claimDelivery(fourthEvent.eventId, 1060L)!!
        assertArrayEquals(fourthRaw, fourthEventClaim.exactEventBytes)
        assertFalse(restoredStore.remove(fourthEvent.eventId))
    }
    @Test
    fun leaseRecoveryPersistsMonotonicAttemptMetadata() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-0001", byteArrayOf(1, 2, 3))
        val responder = device("termux-peer-000001", byteArrayOf(4, 5, 6))
        val event = OrionFederationRevocation(
            issuer, "target-device-lease", "d".repeat(64),
            UUID.randomUUID().toString(), 7L, 950L, ByteArray(64) { 12 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val outbox = OrionFederationRevocationOutbox(
            newStore(context)
        )
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1000L))
        val firstLease = outbox.claimDelivery(event.eventId, 1000L)!!
        val reclaimedLease = outbox.claimDelivery(
            event.eventId, 1000L + OrionFederationRevocationOutbox.DELIVERY_LEASE_SECONDS
        )!!
        assertNotEquals(firstLease.leaseId, reclaimedLease.leaseId)
        assertArrayEquals(raw, reclaimedLease.exactEventBytes)

        val restored = OrionFederationRevocationOutbox(
            newStore(context)
        ).snapshot().first { it.eventId == event.eventId }
        assertEquals(1, restored.attempts)
        assertEquals("DELIVERY_LEASE_EXPIRED", restored.lastErrorCode)
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, restored.state)
        assertEquals(1090L, restored.updatedAtEpochSeconds)
        assertEquals(reclaimedLease.leaseId, restored.leaseId)
        assertArrayEquals(raw, restored.eventBytes)
    }

    @Test
    fun legacyV1InFlightSnapshotIsRequeuedAndAtomicallyMigratedToV2() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-migrate", byteArrayOf(41, 42, 43))
        val responder = device("termux-peer-migrate", byteArrayOf(44, 45, 46))
        val event = OrionFederationRevocation(
            issuer, "target-device-migrate", "b".repeat(64),
            UUID.randomUUID().toString(), 19L, 990L, ByteArray(64) { 51 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val store = newStore(context)
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1200L))
        val originalClaim = outbox.claimDelivery(event.eventId, 1200L)!!
        val inFlight = outbox.snapshot().single()

        // Recreate the exact legacy VERSION=1 plaintext layout, deliberately
        // omitting the new lease field, then encrypt it with the test Keystore key.
        val clear = ByteArrayOutputStream()
        DataOutputStream(clear).use { output ->
            output.writeInt(1)
            output.writeInt(1)
            fun text(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            text(inFlight.eventId)
            text(inFlight.targetDeviceId)
            text(inFlight.targetSigningKeyId)
            text(inFlight.responderDeviceId)
            output.writeLong(inFlight.registryVersion)
            output.writeLong(inFlight.createdAtEpochSeconds)
            output.writeLong(inFlight.updatedAtEpochSeconds)
            output.writeLong(inFlight.nextAttemptAtEpochSeconds)
            output.writeInt(inFlight.attempts)
            text(inFlight.state.name)
            output.writeInt(inFlight.eventBytes.size)
            output.write(inFlight.eventBytes)
            text(inFlight.eventSha256)
            output.writeBoolean(inFlight.lastErrorCode != null)
            inFlight.lastErrorCode?.let(::text)
            output.writeBoolean(inFlight.ackBytes != null)
            inFlight.ackBytes?.let {
                output.writeInt(it.size)
                output.write(it)
            }
        }

        installLegacyFixtureKey()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)
        cipher.updateAAD(aad)
        val encrypted = aad + nonce + cipher.doFinal(clear.toByteArray())
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc").writeBytes(encrypted)

        val migratedStore = newStore(context)
        val migratedOutbox = OrionFederationRevocationOutbox(migratedStore)
        val migrated = migratedOutbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.PENDING, migrated.state)
        assertNull(migrated.leaseId)
        assertEquals("LEGACY_LEASE_REISSUE_REQUIRED", migrated.lastErrorCode)
        assertEquals(migrated.updatedAtEpochSeconds, migrated.nextAttemptAtEpochSeconds)
        val replacementClaim = migratedOutbox.claimDelivery(event.eventId, 1200L)!!
        assertNotEquals(originalClaim.leaseId, replacementClaim.leaseId)
        assertArrayEquals(raw, replacementClaim.exactEventBytes)
        assertEquals(replacementClaim.leaseId,
            OrionFederationRevocationOutbox(migratedStore).snapshot().single().leaseId)
    }

    @Test
    fun legacyV1PendingSnapshotWithStaleRetryTimeIsNormalizedAndPersistedAsV2() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-v1-pending", byteArrayOf(61, 62, 63))
        val responder = device("termux-peer-v1-pending", byteArrayOf(64, 65, 66))
        val event = OrionFederationRevocation(
            issuer, "target-device-v1-pending", "c".repeat(64),
            UUID.randomUUID().toString(), 23L, 1000L, ByteArray(64) { 71 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val store = newStore(context)
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1200L))
        val queued = outbox.snapshot().single().copy(
            // A legacy V1 queued row could carry a retry timestamp older than
            // its last update. V2 requires the retry time not precede updatedAt.
            updatedAtEpochSeconds = 1250L,
            nextAttemptAtEpochSeconds = 1200L
        )

        val clear = ByteArrayOutputStream()
        DataOutputStream(clear).use { output ->
            output.writeInt(1)
            output.writeInt(1)
            fun text(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            text(queued.eventId)
            text(queued.targetDeviceId)
            text(queued.targetSigningKeyId)
            text(queued.responderDeviceId)
            output.writeLong(queued.registryVersion)
            output.writeLong(queued.createdAtEpochSeconds)
            output.writeLong(queued.updatedAtEpochSeconds)
            output.writeLong(queued.nextAttemptAtEpochSeconds)
            output.writeInt(queued.attempts)
            text(queued.state.name)
            output.writeInt(queued.eventBytes.size)
            output.write(queued.eventBytes)
            text(queued.eventSha256)
            output.writeBoolean(queued.lastErrorCode != null)
            queued.lastErrorCode?.let(::text)
            output.writeBoolean(queued.ackBytes != null)
            queued.ackBytes?.let {
                output.writeInt(it.size)
                output.write(it)
            }
        }

        installLegacyFixtureKey()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)
        cipher.updateAAD(aad)
        val encrypted = aad + nonce + cipher.doFinal(clear.toByteArray())
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc").writeBytes(encrypted)

        val migratedStore = newStore(context)
        val migrated = OrionFederationRevocationOutbox(migratedStore).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.PENDING, migrated.state)
        assertNull(migrated.leaseId)
        assertEquals(1250L, migrated.updatedAtEpochSeconds)
        assertEquals(1250L, migrated.nextAttemptAtEpochSeconds)
        assertEquals(queued.attempts, migrated.attempts)
        assertEquals(queued.lastErrorCode, migrated.lastErrorCode)
        assertArrayEquals(raw, migrated.eventBytes)

        // A second independent read proves the normalized snapshot was durably
        // rewritten in the current format rather than normalized only in memory.
        val restored = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(1250L, restored.nextAttemptAtEpochSeconds)
        assertArrayEquals(raw, restored.eventBytes)
    }

    @Test
    fun legacyV1AcknowledgedSnapshotRetainsExactAckEvidenceDuringV2Migration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-v1-acked", byteArrayOf(81, 82, 83))
        val responder = device("termux-peer-v1-acked", byteArrayOf(84, 85, 86))
        val event = OrionFederationRevocation(
            issuer, "target-device-v1-acked", "d".repeat(64),
            UUID.randomUUID().toString(), 29L, 1300L, ByteArray(64) { 91 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val store = newStore(context)
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1400L))
        val claim = outbox.claimDelivery(event.eventId, 1400L)!!
        val ack = OrionFederationRevocationAck(
            UUID.randomUUID().toString(), event.eventId,
            MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { "%02x".format(it) },
            issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
            responder.deviceId, responder.signingKeyId, event.registryVersion,
            "APPLIED", 1401L, ByteArray(64) { 92 }
        )
        val ackBytes = encodeAck(ack)
        val verifier = OrionFederationRevocationAckVerifier { _, _, _, _, _ -> ack }
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.acceptAck(event.eventId, ackBytes, responder, issuer.deviceId,
                verifier, 1401L, claim.leaseId))
        val acknowledged = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED, acknowledged.state)

        // VERSION=1 had no lease field; terminal ACK evidence must survive
        // migration byte-for-byte rather than being reissued or discarded.
        val clear = ByteArrayOutputStream()
        DataOutputStream(clear).use { output ->
            output.writeInt(1)
            output.writeInt(1)
            fun text(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            text(acknowledged.eventId)
            text(acknowledged.targetDeviceId)
            text(acknowledged.targetSigningKeyId)
            text(acknowledged.responderDeviceId)
            output.writeLong(acknowledged.registryVersion)
            output.writeLong(acknowledged.createdAtEpochSeconds)
            output.writeLong(acknowledged.updatedAtEpochSeconds)
            output.writeLong(acknowledged.nextAttemptAtEpochSeconds)
            output.writeInt(acknowledged.attempts)
            text(acknowledged.state.name)
            output.writeInt(acknowledged.eventBytes.size)
            output.write(acknowledged.eventBytes)
            text(acknowledged.eventSha256)
            output.writeBoolean(acknowledged.lastErrorCode != null)
            acknowledged.lastErrorCode?.let(::text)
            output.writeBoolean(true)
            output.writeInt(ackBytes.size)
            output.write(ackBytes)
        }

        installLegacyFixtureKey()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)
        cipher.updateAAD(aad)
        val encrypted = aad + nonce + cipher.doFinal(clear.toByteArray())
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc").writeBytes(encrypted)

        val migrated = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED, migrated.state)
        assertNull(migrated.leaseId)
        assertArrayEquals(raw, migrated.eventBytes)
        assertArrayEquals(ackBytes, migrated.ackBytes)
        val restored = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED, restored.state)
        assertArrayEquals(ackBytes, restored.ackBytes)
    }

    @Test
    fun legacyV1ExhaustedSnapshotRetainsTerminalRetryMetadataDuringV2Migration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-v1-exhausted", byteArrayOf(101, 102, 103))
        val responder = device("termux-peer-v1-exhausted", byteArrayOf(104, 105, 106))
        val event = OrionFederationRevocation(
            issuer, "target-device-v1-exhausted", "e".repeat(64),
            UUID.randomUUID().toString(), 31L, 1500L, ByteArray(64) { 111 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val store = newStore(context)
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1600L))
        val pending = outbox.snapshot().single()
        val exhausted = pending.copy(
            updatedAtEpochSeconds = 1700L,
            nextAttemptAtEpochSeconds = 1700L,
            attempts = OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS,
            state = OrionFederationRevocationDeliveryState.EXHAUSTED,
            lastErrorCode = "RETRY_LIMIT_REACHED",
            ackBytes = null,
            leaseId = null
        )
        assertTrue(exhausted.hasValidPayload())

        val clear = ByteArrayOutputStream()
        DataOutputStream(clear).use { output ->
            output.writeInt(1)
            output.writeInt(1)
            fun text(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            text(exhausted.eventId)
            text(exhausted.targetDeviceId)
            text(exhausted.targetSigningKeyId)
            text(exhausted.responderDeviceId)
            output.writeLong(exhausted.registryVersion)
            output.writeLong(exhausted.createdAtEpochSeconds)
            output.writeLong(exhausted.updatedAtEpochSeconds)
            output.writeLong(exhausted.nextAttemptAtEpochSeconds)
            output.writeInt(exhausted.attempts)
            text(exhausted.state.name)
            output.writeInt(exhausted.eventBytes.size)
            output.write(exhausted.eventBytes)
            text(exhausted.eventSha256)
            output.writeBoolean(exhausted.lastErrorCode != null)
            exhausted.lastErrorCode?.let(::text)
            output.writeBoolean(false)
        }

        installLegacyFixtureKey()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)
        cipher.updateAAD(aad)
        val encrypted = aad + nonce + cipher.doFinal(clear.toByteArray())
        File(testStorageDirectory, "orion-federation-revocation-outbox.enc").writeBytes(encrypted)

        val migrated = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.EXHAUSTED, migrated.state)
        assertEquals(OrionFederationRevocationOutboxEntry.MAX_ATTEMPTS, migrated.attempts)
        assertEquals("RETRY_LIMIT_REACHED", migrated.lastErrorCode)
        assertEquals(1700L, migrated.updatedAtEpochSeconds)
        assertEquals(1700L, migrated.nextAttemptAtEpochSeconds)
        assertNull(migrated.ackBytes)
        assertNull(migrated.leaseId)
        assertArrayEquals(raw, migrated.eventBytes)

        val restored = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.EXHAUSTED, restored.state)
        assertEquals(migrated.attempts, restored.attempts)
        assertArrayEquals(raw, restored.eventBytes)
    }

    @Test
    fun legacyV1RejectedAndConflictSnapshotsRetainExactAckEvidenceDuringV2Migration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-v1-terminal", byteArrayOf(121, 122, 123))
        val responder = device("termux-peer-v1-terminal", byteArrayOf(124, 125, 126))
        val store = newStore(context)
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)

        listOf(
            OrionFederationRevocationDeliveryState.REJECTED to "REJECTED",
            OrionFederationRevocationDeliveryState.CONFLICT to "STALE_REGISTRY_VERSION"
        ).forEachIndexed { index, (terminalState, ackResult) ->
            // Each legacy-state migration starts from an independent V1 snapshot.
            installLegacyFixtureKey()
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
            val event = OrionFederationRevocation(
                issuer, "target-device-v1-terminal-$index", "f".repeat(64),
                UUID.randomUUID().toString(), 41L + index, 1800L, ByteArray(64) { (131 + index).toByte() }
            )
            val raw = OrionFederationRevocationJsonCodec.encode(event)
            val outbox = OrionFederationRevocationOutbox(store)
            assertEquals(OrionFederationRevocationOutboxResult.OK,
                outbox.enqueue(raw, issuer, responder, true, 1900L))
            val pending = outbox.snapshot().single()
            val ack = OrionFederationRevocationAck(
                UUID.randomUUID().toString(), event.eventId,
                MessageDigest.getInstance("SHA-256").digest(raw)
                    .joinToString("") { "%02x".format(it) },
                issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
                responder.deviceId, responder.signingKeyId, event.registryVersion,
                ackResult, 1901L, ByteArray(64) { (141 + index).toByte() }
            )
            val ackBytes = encodeAck(ack)
            val terminal = pending.copy(
                updatedAtEpochSeconds = 1901L,
                nextAttemptAtEpochSeconds = 1901L,
                state = terminalState,
                lastErrorCode = if (terminalState == OrionFederationRevocationDeliveryState.CONFLICT)
                    "STALE_REGISTRY_VERSION" else "REMOTE_REJECTED",
                ackBytes = ackBytes,
                leaseId = null
            )
            assertTrue(terminal.hasValidPayload())

            val clear = ByteArrayOutputStream()
            DataOutputStream(clear).use { output ->
                output.writeInt(1)
                output.writeInt(1)
                fun text(value: String) {
                    val bytes = value.toByteArray(Charsets.UTF_8)
                    output.writeInt(bytes.size)
                    output.write(bytes)
                }
                text(terminal.eventId)
                text(terminal.targetDeviceId)
                text(terminal.targetSigningKeyId)
                text(terminal.responderDeviceId)
                output.writeLong(terminal.registryVersion)
                output.writeLong(terminal.createdAtEpochSeconds)
                output.writeLong(terminal.updatedAtEpochSeconds)
                output.writeLong(terminal.nextAttemptAtEpochSeconds)
                output.writeInt(terminal.attempts)
                text(terminal.state.name)
                output.writeInt(terminal.eventBytes.size)
                output.write(terminal.eventBytes)
                text(terminal.eventSha256)
                output.writeBoolean(terminal.lastErrorCode != null)
                terminal.lastErrorCode?.let(::text)
                output.writeBoolean(true)
                output.writeInt(ackBytes.size)
                output.write(ackBytes)
            }
            val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            val encrypted = aad + nonce + cipher.doFinal(clear.toByteArray())
            File(testStorageDirectory, "orion-federation-revocation-outbox.enc").writeBytes(encrypted)

            val migrated = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
            assertEquals(terminalState, migrated.state)
            assertEquals(terminal.lastErrorCode, migrated.lastErrorCode)
            assertNull(migrated.leaseId)
            assertArrayEquals(raw, migrated.eventBytes)
            assertArrayEquals(ackBytes, migrated.ackBytes)
            val restored = OrionFederationRevocationOutbox(newStore(context)).snapshot().single()
            assertEquals(terminalState, restored.state)
            assertArrayEquals(ackBytes, restored.ackBytes)
        }
    }

    @Test
    fun truncatedLegacyV1SnapshotFailsClosedWithoutRewritingIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = newStore(context) // provisions only the isolated instrumentation key
        installLegacyFixtureKey()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
        val clear = java.nio.ByteBuffer.allocate(8).putInt(1).putInt(1).array()
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1".toByteArray(Charsets.US_ASCII)
        cipher.updateAAD(aad)
        val encrypted = aad + nonce + cipher.doFinal(clear)
        val snapshot = File(testStorageDirectory, "orion-federation-revocation-outbox.enc")
        snapshot.writeBytes(encrypted)
        assertTrue(snapshot.length() > 0)

        // The header declares one entry, but the entry body is absent.
        assertTrue(runCatching { store.loadAll() }.isFailure)
        assertArrayEquals(encrypted, snapshot.readBytes())
    }

    @Test
    fun acknowledgedEvidenceIsEncryptedAndArchivedBeforeOutboxRemoval() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-archive", byteArrayOf(21, 22, 23))
        val responder = device("termux-peer-archive", byteArrayOf(24, 25, 26))
        val event = OrionFederationRevocation(
            issuer, "target-device-archive", "f".repeat(64),
            UUID.randomUUID().toString(), 11L, 990L, ByteArray(64) { 31 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val store = newStore(context)
        val outbox = OrionFederationRevocationOutbox(store)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 1100L))
        val deliveryClaim = outbox.claimDelivery(event.eventId, 1100L)!!
        assertArrayEquals(raw, deliveryClaim.exactEventBytes)

        val ack = OrionFederationRevocationAck(
            UUID.randomUUID().toString(), event.eventId,
            MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { "%02x".format(it) },
            issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
            responder.deviceId, responder.signingKeyId, event.registryVersion,
            "APPLIED", 1101L, ByteArray(64) { 32 }
        )
        val ackBytes = encodeAck(ack)
        val verifier = OrionFederationRevocationAckVerifier { _, _, _, _, _ -> ack }
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.acceptAck(event.eventId, ackBytes, responder, issuer.deviceId,
                verifier, 1101L, deliveryClaim.leaseId))
        val acknowledged = outbox.snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.ACKNOWLEDGED, acknowledged.state)
        assertNull(acknowledged.leaseId)

        // The storage adapter must refuse direct deletion until the exact
        // signed ACK evidence has been committed to the separate archive.
        assertFalse(store.remove(event.eventId))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.removeAcknowledged(event.eventId))
        assertTrue(outbox.snapshot().isEmpty())

        val archive = File(testStorageDirectory,
            "orion-federation-revocation-ack-archive.enc")
        assertTrue(archive.isFile)
        assertFalse(archive.readBytes().toString(Charsets.ISO_8859_1)
            .contains(ackBytes.toString(Charsets.ISO_8859_1)))
        val restoredStore = newStore(context)
        assertTrue(restoredStore.hasArchivedAcknowledgement(acknowledged))
        assertFalse(restoredStore.archiveAcknowledged(acknowledged.copy(
            ackBytes = ackBytes.copyOf().also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            }
        )))
        assertTrue(restoredStore.loadAll().none { it.eventId == event.eventId })
    }


    @Test
    fun independentStoresArchiveTheSameAcknowledgementIdempotentlyAndRejectRebinding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val issuer = device("android-issuer-archive-race", byteArrayOf(51, 52, 53))
        val responder = device("termux-peer-archive-race", byteArrayOf(54, 55, 56))
        val event = OrionFederationRevocation(
            issuer, "target-device-archive-race", "e".repeat(64),
            UUID.randomUUID().toString(), 13L, 3100L, ByteArray(64) { 57 }
        )
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        val firstStore = newStore(context)
        val secondStore = newStore(context)
        val outbox = OrionFederationRevocationOutbox(firstStore)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 3200L))
        val claim = outbox.claimDelivery(event.eventId, 3200L)!!
        val ack = OrionFederationRevocationAck(
            UUID.randomUUID().toString(), event.eventId,
            MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { "%02x".format(it) },
            issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
            responder.deviceId, responder.signingKeyId, event.registryVersion,
            "APPLIED", 3201L, ByteArray(64) { 58 }
        )
        val ackBytes = encodeAck(ack)
        val verifier = OrionFederationRevocationAckVerifier { _, _, _, _, _ -> ack }
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.acceptAck(event.eventId, ackBytes, responder, issuer.deviceId,
                verifier, 3201L, claim.leaseId))
        val acknowledged = outbox.snapshot().single()

        // Two separately constructed adapters must converge on the same durable
        // archive entry; the second write is an idempotent confirmation.
        assertTrue(firstStore.archiveAcknowledged(acknowledged))
        assertTrue(secondStore.archiveAcknowledged(acknowledged))
        assertTrue(secondStore.hasArchivedAcknowledgement(acknowledged))

        val rebound = acknowledged.copy(
            ackBytes = ackBytes.copyOf().also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            }
        )
        assertFalse(secondStore.archiveAcknowledged(rebound))
        assertFalse(secondStore.hasArchivedAcknowledgement(rebound))
        assertTrue(firstStore.hasArchivedAcknowledgement(acknowledged))
        assertEquals(event.eventId, secondStore.loadAll().single().eventId)
    }

    @Test
    fun authenticatedLegacySnapshotWithTrailingBytesFailsClosedWithoutRewritingIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = newStore(context)
        val issuer = device("android-issuer-trailing", byteArrayOf(41, 42, 43))
        val responder = device("termux-peer-trailing", byteArrayOf(44, 45, 46))
        val event = OrionFederationRevocation(
            issuer, "target-device-trailing", "a".repeat(64),
            UUID.randomUUID().toString(), 3L, 2100L, ByteArray(64) { 47 }
        )
        val outbox = OrionFederationRevocationOutbox(store)
        val raw = OrionFederationRevocationJsonCodec.encode(event)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            outbox.enqueue(raw, issuer, responder, true, 2101L))

        installLegacyFixtureKey()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(testKeyAlias, null) as javax.crypto.SecretKey
        val clear = java.nio.ByteBuffer.allocate(9)
            .putInt(1).putInt(0).put(0x55.toByte()).array()
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val aad = "ORION-FEDERATION-REVOCATION-OUTBOX-AEAD-V1"
            .toByteArray(Charsets.US_ASCII)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        val encrypted = aad + nonce + cipher.doFinal(clear)
        val snapshot = File(testStorageDirectory, "orion-federation-revocation-outbox.enc")
        snapshot.writeBytes(encrypted)
        assertTrue(snapshot.length() > 0)

        // The GCM tag is valid, but the authenticated payload has bytes after
        // the declared empty V1 snapshot. The strict decoder must reject it.
        assertTrue(runCatching { store.loadAll() }.isFailure)
        assertArrayEquals(encrypted, snapshot.readBytes())
    }

}
