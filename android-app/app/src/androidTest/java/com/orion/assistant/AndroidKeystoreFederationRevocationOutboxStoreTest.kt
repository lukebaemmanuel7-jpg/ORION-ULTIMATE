package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreFederationRevocationOutboxStore
import com.orion.assistant.core.OrionFederatedDevice
import com.orion.assistant.core.OrionFederationRevocation
import com.orion.assistant.core.OrionFederationRevocationDeliveryState
import com.orion.assistant.core.OrionFederationRevocationJsonCodec
import com.orion.assistant.core.OrionFederationRevocationOutbox
import com.orion.assistant.core.OrionFederationRevocationOutboxResult
import com.orion.assistant.core.OrionFederationRevocationAck
import com.orion.assistant.core.OrionFederationRevocationAckVerifier
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreFederationRevocationOutboxStoreTest {
    private fun device(id: String, publicKey: ByteArray): OrionFederatedDevice {
        val keyId = MessageDigest.getInstance("SHA-256").digest(publicKey)
            .joinToString("") { "%02x".format(it) }
        return OrionFederatedDevice(id, id, keyId, publicKey)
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
        val firstStore = AndroidKeystoreFederationRevocationOutboxStore(context)
        val firstOutbox = OrionFederationRevocationOutbox(firstStore)
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            firstOutbox.enqueue(raw, issuer, responder, true, 1000L))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            firstOutbox.markInFlight(event.eventId, 1000L))

        val file = File(context.noBackupFilesDir, "orion-federation-revocation-outbox.enc")
        assertTrue(file.isFile)
        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1)
            .contains(raw.toString(Charsets.ISO_8859_1)))

        val restoredStore = AndroidKeystoreFederationRevocationOutboxStore(context)
        val restored = OrionFederationRevocationOutbox(restoredStore)
        val entry = restored.snapshot().single()
        assertEquals(event.eventId, entry.eventId)
        assertEquals(OrionFederationRevocationDeliveryState.IN_FLIGHT, entry.state)
        assertArrayEquals(raw, entry.eventBytes)
        assertArrayEquals(raw, restored.loadForDelivery(event.eventId, 1001L))

        val changed = raw.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFalse(restoredStore.put(entry.copy(eventBytes = changed)))
        assertEquals(OrionFederationRevocationOutboxResult.OK,
            restored.scheduleRetry(event.eventId, 1001L, 30L, "NETWORK_ERROR"))
        val afterRetry = OrionFederationRevocationOutbox(
            AndroidKeystoreFederationRevocationOutboxStore(context)
        ).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.PENDING, afterRetry.state)
        assertArrayEquals(raw, afterRetry.eventBytes)

        assertEquals(OrionFederationRevocationOutboxResult.OK,
            restored.markInFlight(event.eventId, 1031L))
        val negativeVerifier = object : OrionFederationRevocationAckVerifier {
            override fun verify(rawAck: ByteArray, rawEvent: ByteArray,
                event: OrionFederationRevocation, expectedResponder: OrionFederatedDevice,
                nowEpochSeconds: Long) = OrionFederationRevocationAck(
                    UUID.randomUUID().toString(), event.eventId,
                    MessageDigest.getInstance("SHA-256").digest(rawEvent)
                        .joinToString("") { "%02x".format(it) },
                    event.issuer.deviceId, event.targetDeviceId, event.targetSigningKeyId,
                    expectedResponder.deviceId, expectedResponder.signingKeyId,
                    event.registryVersion, "STALE_REGISTRY_VERSION", nowEpochSeconds, ByteArray(64)
                )
        }
        val negativeAckBytes = "{\\"result\\":\\"STALE_REGISTRY_VERSION\\"}".toByteArray()
        assertEquals(OrionFederationRevocationOutboxResult.ACK_REJECTED,
            restored.acceptAck(event.eventId, negativeAckBytes, responder, issuer.deviceId,
                negativeVerifier, 1032L))
        val terminal = OrionFederationRevocationOutbox(
            AndroidKeystoreFederationRevocationOutboxStore(context)
        ).snapshot().single()
        assertEquals(OrionFederationRevocationDeliveryState.CONFLICT, terminal.state)
        assertArrayEquals(negativeAckBytes, terminal.ackBytes)
        assertTrue(restoredStore.remove(event.eventId))
    }
}
