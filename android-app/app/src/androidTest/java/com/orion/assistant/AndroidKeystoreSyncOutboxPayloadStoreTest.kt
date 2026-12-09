package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreSyncOutboxPayloadStore
import com.orion.assistant.core.OrionSyncOutboxPayload
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreSyncOutboxPayloadStoreTest {
    @Test
    fun exactEnvelopeSurvivesRestartAndCannotBeReplaced() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "outbox-" + UUID.randomUUID().toString()
        val envelope = "signed-and-encrypted-envelope-fixture".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(envelope)
            .joinToString("") { "%02x".format(it) }
        val batchDigest = "b".repeat(64)
        val payload = OrionSyncOutboxPayload(id, batchDigest, digest, "session-000000001", 3L, "KNOWLEDGE", envelope)

        val first = AndroidKeystoreSyncOutboxPayloadStore(context)
        assertTrue(first.put(payload))
        assertTrue(first.put(payload))

        val payloadFile = File(File(context.noBackupFilesDir, "orion-sync-outbox"), "$id.payload")
        assertTrue(payloadFile.isFile)
        val diskBytes = payloadFile.readBytes()
        assertFalse(diskBytes.toString(Charsets.ISO_8859_1).contains(envelope.toString(Charsets.ISO_8859_1)))

        val restored = AndroidKeystoreSyncOutboxPayloadStore(context)
        val recovered = restored.get(id)
        assertNotNull(recovered)
        assertEquals(batchDigest, recovered!!.batchDigest)
        assertEquals(digest, recovered.envelopeSha256)
        assertEquals("session-000000001", recovered.sessionId)
        assertEquals(3L, recovered.sequence)
        assertEquals("KNOWLEDGE", recovered.domain)
        assertArrayEquals(envelope, recovered.envelope)
        assertTrue(id in restored.listIds())

        val replacement = "different-envelope".toByteArray(Charsets.UTF_8)
        val replacementDigest = MessageDigest.getInstance("SHA-256").digest(replacement)
            .joinToString("") { "%02x".format(it) }
        assertFalse(restored.put(OrionSyncOutboxPayload(id, batchDigest, replacementDigest, "session-000000001", 3L, "KNOWLEDGE", replacement)))

        assertTrue(restored.remove(id))
        assertNull(restored.get(id))
    }
}
