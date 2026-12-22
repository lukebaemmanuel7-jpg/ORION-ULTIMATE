package com.orion.assistant

import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

data class OrionSyncDataBatch(val batchId: String, val jsonPayload: ByteArray)

/**
 * DATA adapter contract. applyIncomingBatch must durably commit atomically and be
 * idempotent by batchId, because a network retry may deliver a batch again.
 */
interface OrionSyncDataPort {
    fun createOutboundBatch(peerDeviceId: String): OrionSyncDataBatch?
    fun applyIncomingBatch(peerDeviceId: String, batchId: String, jsonPayload: ByteArray): Boolean
}

data class OrionBidirectionalSyncReport(
    val outboundSent: Boolean,
    val inboundApplied: Boolean,
    val inboundBatchId: String? = null,
    val message: String
)

/** Signed + encrypted Android <-> Termux sync coordinator over the HTTPS transport. */
class OrionBidirectionalSyncCoordinator(
    private val identity: OrionSyncKeystoreIdentity,
    private val peerStore: OrionSyncPeerStore,
    private val transport: OrionSyncHttpsClient,
    private val localDeviceId: String,
    private val localKeyId: String = "android-keystore-p256-v1"
) {
    fun synchronize(baseEndpoint: String, peerDeviceId: String, peerKeyId: String,
                    dataPort: OrionSyncDataPort): OrionBidirectionalSyncReport {
        val peer = peerStore.get(peerDeviceId, peerKeyId)
            ?: return OrionBidirectionalSyncReport(false, false, message = "Pair non approuvé.")
        val base = baseEndpoint.trimEnd('/')
        val inboxEndpoint = "$base/v1/sync/inbox"
        val outboxEndpoint = "$base/v1/sync/outbox"
        val ackEndpoint = "$base/v1/sync/ack"
        var outboundSent = false
        var inboundApplied = false
        var inboundId: String? = null

        val outgoingResult = runCatching { dataPort.createOutboundBatch(peerDeviceId) }
        val outgoing = outgoingResult.getOrNull()
        var outboundError = outgoingResult.exceptionOrNull()?.message
        if (outgoing != null) {
            val session = newSessionId()
            val salt = ByteArray(32).also(SecureRandom()::nextBytes)
            var sessionKey: ByteArray? = null
            val clear = outgoing.jsonPayload.copyOf()
            try {
                require(clear.isNotEmpty() && clear.size <= 700_000) { "Lot DATA trop volumineux pour le protocole actuel." }
                sessionKey = identity.deriveSessionKey(peer.agreementPublicKey, salt, session)
                require(outgoing.batchId.isNotBlank() && outgoing.batchId.length <= 128)
                val encrypted = identity.encryptSessionPayload(sessionKey!!, clear)
                val payload = JSONObject()
                    .put("batch_id", outgoing.batchId)
                    .put("session_id", session)
                    .put("salt_base64", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .put("encrypted_payload_base64", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .toString().toByteArray(Charsets.UTF_8)
                val wire = signedBatchEnvelope(payload, peer.deviceId, session, 0L)
                val ackRaw = transport.postSignedEnvelope(inboxEndpoint, wire)
                verifyAck(ackRaw, peer.deviceId, peer.keyId, session, 0L, outgoing.batchId, payload)
                outboundSent = true
            } catch (failure: Exception) {
                // No outgoing batch is considered delivered without a verified signed ACK.
                outboundError = failure.message ?: "Envoi non confirmé."
            } finally {
                sessionKey?.fill(0)
                clear.fill(0)
            }
        }

        val pollAuthorization = identity.createPollAuthorization(
            localDeviceId, localKeyId, peer.deviceId
        )
        val incomingResult = runCatching {
            transport.fetchPendingEnvelope(outboxEndpoint, pollAuthorization)
        }
        val incomingWire = incomingResult.getOrNull()
        val pollError = incomingResult.exceptionOrNull()?.message
        if (incomingWire != null) {
            var sessionKey: ByteArray? = null
            var clear: ByteArray? = null
            try {
                val verified = verifyBatchEnvelope(incomingWire, peer.deviceId, peer.keyId)
                val payload = JSONObject(String(verified.payload, Charsets.UTF_8))
                inboundId = payload.getString("batch_id")
                require(inboundId!!.length in 1..128)
                val session = verified.sessionId
                require(payload.getString("session_id") == session)
                val salt = Base64.decode(payload.getString("salt_base64"), Base64.NO_WRAP)
                require(salt.size == 32)
                val encrypted = Base64.decode(payload.getString("encrypted_payload_base64"), Base64.NO_WRAP)
                require(encrypted.size in 28..700_028)
                val derivedKey = identity.deriveSessionKey(peer.agreementPublicKey, salt, session)
                sessionKey = derivedKey
                val decryptedPayload = identity.decryptSessionPayload(derivedKey, encrypted)
                clear = decryptedPayload
                if (!dataPort.applyIncomingBatch(peer.deviceId, inboundId!!, decryptedPayload)) {
                    return OrionBidirectionalSyncReport(outboundSent, false, inboundId,
                        "Le lot reçu n'a pas été validé ou enregistré ; aucun accusé n'a été envoyé.")
                }
                val ack = signedAckEnvelope(peer.deviceId, session, verified.sequence, inboundId!!, verified.payload)
                if (!transport.postSignedAck(ackEndpoint, ack)) {
                    return OrionBidirectionalSyncReport(outboundSent, true, inboundId,
                        "Lot reçu et enregistré ; l'accusé réseau reste à confirmer. Le lot pourra être renvoyé.")
                }
                inboundApplied = true
            } catch (_: Exception) {
                return OrionBidirectionalSyncReport(outboundSent, false, inboundId,
                    "Le lot entrant n'a pas passé toutes les vérifications cryptographiques ou DATA.")
            } finally {
                sessionKey?.fill(0)
                clear?.fill(0)
            }
        }

        return OrionBidirectionalSyncReport(
            outboundSent, inboundApplied, inboundId,
            when {
                outboundSent && inboundApplied -> "Synchronisation bidirectionnelle effectuée."
                outboundSent && pollError != null ->
                    "Lot Android envoyé et accusé vérifié ; retrait entrant non confirmé : $pollError"
                outboundSent -> "Lot Android envoyé et accusé vérifié ; aucun lot entrant disponible."
                inboundApplied && outboundError != null ->
                    "Lot entrant appliqué ; envoi sortant non confirmé : $outboundError"
                inboundApplied -> "Lot Termux reçu, enregistré et accusé."
                outgoing == null && incomingWire == null && outboundError == null && pollError == null ->
                    "Aucun changement à synchroniser."
                outgoingErrorMessage(outboundError, pollError) != null ->
                    outgoingErrorMessage(outboundError, pollError)!!
                else -> "Synchronisation partielle ou en attente ; aucun succès non vérifié n'est déclaré."
            }
        )
    }

    private fun outgoingErrorMessage(outbound: String?, poll: String?): String? =
        when {
            outbound != null && poll != null -> "Export/envoi : $outbound. Retrait entrant : $poll"
            outbound != null -> "Envoi sortant non confirmé : $outbound"
            poll != null -> "Retrait entrant non confirmé : $poll"
            else -> null
        }

    private data class VerifiedBatch(val payload: ByteArray, val sessionId: String, val sequence: Long)

    private fun signedBatchEnvelope(payload: ByteArray, recipientId: String, session: String, sequence: Long): ByteArray {
        val fields = linkedMapOf<String, Any>(
            "version" to 1,
            "message_type" to "sync_batch",
            "sender_device_id" to localDeviceId,
            "sender_key_id" to localKeyId,
            "recipient_device_id" to recipientId,
            "session_id" to session,
            "sequence" to sequence,
            "payload_base64" to Base64.encodeToString(payload, Base64.NO_WRAP)
        )
        val signature = identity.sign(canonical(fields))
        val envelope = JSONObject()
        fields.forEach { (key, value) -> envelope.put(key, value) }
        envelope.put("signature_base64", Base64.encodeToString(signature, Base64.NO_WRAP))
        return canonical(envelope)
    }

    private fun verifyBatchEnvelope(raw: ByteArray, expectedSender: String, expectedKeyId: String): VerifiedBatch {
        require(raw.size in 1..2 * 1024 * 1024)
        val envelope = JSONObject(String(raw, Charsets.UTF_8))
        val signature = Base64.decode(envelope.getString("signature_base64"), Base64.DEFAULT)
        require(signature.size in 16..512)
        envelope.remove("signature_base64")
        require(envelope.optInt("version") == 1 && envelope.optString("message_type") == "sync_batch")
        require(envelope.getString("sender_device_id") == expectedSender)
        require(envelope.getString("sender_key_id") == expectedKeyId)
        require(envelope.getString("recipient_device_id") == localDeviceId)
        val session = envelope.getString("session_id")
        require(session.matches(Regex("[A-Za-z0-9_-]{16,128}")))
        val sequence = envelope.getLong("sequence")
        require(sequence >= 0)
        require(identity.verifyPeerSignature(
            peerStore.get(expectedSender, expectedKeyId)!!.signingPublicKey,
            canonical(envelope), signature
        )) { "Signature de lot invalide." }
        val payload = Base64.decode(envelope.getString("payload_base64"), Base64.DEFAULT)
        require(payload.isNotEmpty() && payload.size <= 1_048_576)
        return VerifiedBatch(payload, session, sequence)
    }

    private fun verifyAck(raw: ByteArray, expectedSender: String, expectedKeyId: String,
                          session: String, sequence: Long, batchId: String, payload: ByteArray) {
        val ack = JSONObject(String(raw, Charsets.UTF_8))
        val signature = Base64.decode(ack.getString("signature_base64"), Base64.DEFAULT)
        require(signature.size in 16..512)
        ack.remove("signature_base64")
        require(ack.optInt("version") == 1 && ack.optString("message_type") == "sync_ack")
        require(ack.getString("sender_device_id") == expectedSender)
        require(ack.getString("sender_key_id") == expectedKeyId)
        require(ack.getString("recipient_device_id") == localDeviceId)
        require(ack.getString("session_id") == session && ack.getLong("sequence") == sequence)
        require(ack.getString("batch_id") == batchId)
        require(ack.getString("batch_digest") == sha256(payload))
        require(identity.verifyPeerSignature(
            peerStore.get(expectedSender, expectedKeyId)!!.signingPublicKey, canonical(ack), signature
        )) { "Signature d'accusé invalide." }
    }

    private fun signedAckEnvelope(recipientId: String, session: String, sequence: Long,
                                  batchId: String, payload: ByteArray): ByteArray {
        val fields = linkedMapOf<String, Any>(
            "version" to 1,
            "message_type" to "sync_ack",
            "sender_device_id" to localDeviceId,
            "sender_key_id" to localKeyId,
            "recipient_device_id" to recipientId,
            "session_id" to session,
            "sequence" to sequence,
            "batch_id" to batchId,
            "batch_digest" to sha256(payload)
        )
        val signature = identity.sign(canonical(fields))
        val envelope = JSONObject()
        fields.forEach { (key, value) -> envelope.put(key, value) }
        envelope.put("signature_base64", Base64.encodeToString(signature, Base64.NO_WRAP))
        return canonical(envelope)
    }

    private fun canonical(fields: Map<String, Any>): ByteArray {
        val values = fields.toSortedMap().map { (key, value) ->
            JSONObject.quote(key) + ":" + when (value) {
                is String -> JSONObject.quote(value)
                is Number, is Boolean -> value.toString()
                else -> error("Type JSON non autorisé.")
            }
        }
        return values.joinToString(",", "{", "}").toByteArray(Charsets.UTF_8)
    }

    private fun canonical(json: JSONObject): ByteArray {
        val keys = json.keys().asSequence().toList().sorted()
        val fields = keys.associateWith { key -> json.get(key) }
        val values = fields.map { (key, value) ->
            JSONObject.quote(key) + ":" + when (value) {
                is String -> JSONObject.quote(value)
                is Number, is Boolean -> value.toString()
                else -> error("Type JSON non autorisé.")
            }
        }
        return values.joinToString(",", "{", "}").toByteArray(Charsets.UTF_8)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun newSessionId(): String {
        val bytes = ByteArray(24).also(SecureRandom()::nextBytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
