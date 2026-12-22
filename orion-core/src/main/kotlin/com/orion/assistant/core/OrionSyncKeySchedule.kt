package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HKDF-SHA256 schedule matching termux-runtime/orion_sync_key_schedule.py. */
object OrionSyncKeySchedule {
    fun derivePairwiseKey(
        sharedSecret: ByteArray,
        localDeviceId: String,
        peerDeviceId: String,
        localSigningKeyId: String,
        peerSigningKeyId: String,
        senderDeviceId: String,
        recipientDeviceId: String,
        keyVersion: Int
    ): ByteArray {
        require(sharedSecret.size in 32..128) { "Secret ECDH authentifié invalide." }
        require(DEVICE.matches(localDeviceId) && DEVICE.matches(peerDeviceId) && localDeviceId != peerDeviceId)
        require(KEY_ID.matches(localSigningKeyId) && KEY_ID.matches(peerSigningKeyId))
        require(keyVersion > 0)
        require(
            (senderDeviceId == localDeviceId && recipientDeviceId == peerDeviceId) ||
                (senderDeviceId == peerDeviceId && recipientDeviceId == localDeviceId)
        ) { "Direction de dérivation étrangère à la paire locale." }

        val identities = listOf(
            localDeviceId to localSigningKeyId,
            peerDeviceId to peerSigningKeyId
        ).sortedBy { it.first }
        val saltMaterial = listOf(
            "ORION-SYNC-PAIR-SALT-V1",
            identities[0].first, identities[0].second,
            identities[1].first, identities[1].second
        ).joinToString("\n").toByteArray(StandardCharsets.US_ASCII)
        val salt = MessageDigest.getInstance("SHA-256").digest(saltMaterial)
        val info = listOf(
            "ORION-SYNC-AEAD-KEY-V1", senderDeviceId, recipientDeviceId, keyVersion.toString()
        ).joinToString("\n").toByteArray(StandardCharsets.US_ASCII)

        val prk = hmacSha256(salt, sharedSecret)
        return try {
            hmacSha256(prk, info + byteArrayOf(1))
        } finally {
            prk.fill(0)
            salt.fill(0)
        }
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private val DEVICE = Regex("[A-Za-z0-9._-]{8,80}")
    private val KEY_ID = Regex("[a-f0-9]{64}")
}
