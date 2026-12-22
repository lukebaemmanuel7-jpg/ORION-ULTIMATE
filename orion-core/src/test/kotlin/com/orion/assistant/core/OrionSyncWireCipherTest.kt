package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OrionSyncWireCipherTest {
    private val sender = "android-local-0001"
    private val recipient = "termux-peer-0001"
    private val session = "session-000000001"
    private val sequence = 5L
    private val sharedKey = ByteArray(32) { (it + 1).toByte() }

    @Test
    fun encryptDecryptBindsRoutingMetadataAndClearsResolverKey() {
        var issuedKey: ByteArray? = null
        val encryptor = OrionSyncWireCipher(
            activeKeyVersion = { peer -> assertTrue(peer == recipient); 1 },
            keyResolver = { peer, version, from, to ->
                assertTrue(peer == recipient && version == 1 && from == sender && to == recipient)
                sharedKey.copyOf().also { issuedKey = it }
            }
        )
        val plaintext = "canonical signed ORION WIRE fixture".toByteArray()
        val envelope = encryptor.encrypt(plaintext, sender, recipient, session, sequence)
        assertTrue(issuedKey!!.all { it == 0.toByte() })

        val decryptor = OrionSyncWireCipher(
            activeKeyVersion = { 1 },
            keyResolver = { _, _, _, _ -> sharedKey.copyOf() }
        )
        assertContentEquals(
            plaintext,
            decryptor.decrypt(envelope, sender, recipient, session, sequence)
        )
        assertFailsWith<IllegalArgumentException> {
            decryptor.decrypt(envelope, sender, recipient, "session-000000002", sequence)
        }
        val tampered = envelope.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFailsWith<SecurityException> {
            decryptor.decrypt(tampered, sender, recipient, session, sequence)
        }
    }
}
