package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant

/** Stable identity of one ORION installation. No private key is portable. */
data class OrionFederatedDevice(
    val deviceId: String,
    val displayName: String,
    val signingKeyId: String,
    val signingPublicKey: ByteArray,
    val protocolVersion: Int = 1,
    /** X.509 secp256r1 public key used only for ECDH in protocol v2. */
    val keyAgreementPublicKey: ByteArray = byteArrayOf()
) {
    fun isValid(): Boolean =
        deviceId.matches(Regex("[a-zA-Z0-9._-]{8,80}")) &&
            displayName.length in 1..80 &&
            displayName.none { it.code < 0x20 || it.code == 0x7f } &&
            signingKeyId.matches(Regex("[a-f0-9]{64}")) &&
            signingPublicKey.size in 1..512 &&
            protocolVersion in 1..2 &&
            sha256(signingPublicKey) == signingKeyId &&
            (if (protocolVersion == 1) keyAgreementPublicKey.isEmpty()
            else isValidP256PublicKey(keyAgreementPublicKey))

    companion object {
        private fun sha256(bytes: ByteArray) =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }

        private fun isValidP256PublicKey(encoded: ByteArray): Boolean = runCatching {
            if (encoded.size !in 80..256) return false
            val key = java.security.KeyFactory.getInstance("EC")
                .generatePublic(java.security.spec.X509EncodedKeySpec(encoded))
                as? java.security.interfaces.ECPublicKey ?: return false
            key.params.order == java.math.BigInteger(
                "FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16
            ) && key.params.curve.field.fieldSize == 256
        }.getOrDefault(false)
    }
}

data class OrionPairingInvitation(
    val initiator: OrionFederatedDevice,
    val invitationId: String,
    val nonce: ByteArray,
    val createdAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
    val allowDeletes: Boolean = false
) {
    fun isValid(nowEpochSeconds: Long): Boolean =
        initiator.isValid() &&
            invitationId.matches(Regex("[a-f0-9-]{36}")) &&
            nonce.size == NONCE_BYTES &&
            createdAtEpochSeconds > 0 &&
            expiresAtEpochSeconds > createdAtEpochSeconds &&
            expiresAtEpochSeconds - createdAtEpochSeconds <= MAX_INVITATION_LIFETIME_SECONDS &&
            nowEpochSeconds in createdAtEpochSeconds..expiresAtEpochSeconds

    companion object {
        const val NONCE_BYTES = 32
        const val MAX_INVITATION_LIFETIME_SECONDS = 300L
        fun create(device: OrionFederatedDevice, now: Instant, random: SecureRandom = SecureRandom()): OrionPairingInvitation {
            require(device.isValid())
            val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
            return OrionPairingInvitation(device, java.util.UUID.randomUUID().toString(), nonce,
                now.epochSecond, now.epochSecond + MAX_INVITATION_LIFETIME_SECONDS)
        }
    }
}

data class OrionPairingChallenge(
    val invitationId: String,
    val responder: OrionFederatedDevice,
    val challengeNonce: ByteArray,
    val signature: ByteArray,
    val initiatorSignature: ByteArray
)

fun interface OrionSignatureVerifier {
    fun verify(device: OrionFederatedDevice, message: ByteArray, signature: ByteArray): Boolean
}

/** Persistence is injected; implementations must commit atomically and never TOFU-pin. */
interface OrionPeerTrustStore {
    fun isTrusted(deviceId: String, keyId: String): Boolean
    fun pin(device: OrionFederatedDevice): Boolean
    fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean
}

enum class OrionPairingStatus { CHALLENGE_VALID, APPROVAL_REQUIRED, PAIRED, REJECTED, EXPIRED }

data class OrionPairingResult(val status: OrionPairingStatus, val reason: String)

/**
 * Stateless pairing verifier. The caller must show both fingerprints to the user
 * through an independent channel and pass explicitApproval=true only after approval.
 */
object OrionPairingProtocol {
    fun challengePayload(invitation: OrionPairingInvitation, responder: OrionFederatedDevice,
                         challengeNonce: ByteArray): ByteArray {
        require(invitation.initiator.isValid() && responder.isValid())
        require(challengeNonce.size == OrionPairingInvitation.NONCE_BYTES)
        require(invitation.initiator.protocolVersion == responder.protocolVersion) {
            "Les deux appareils doivent partager la même version de protocole."
        }
        val fields = if (responder.protocolVersion == 1) {
            listOf("ORION-PAIR-V1", invitation.invitationId, invitation.initiator.deviceId,
                invitation.initiator.signingKeyId, responder.deviceId, responder.signingKeyId,
                hex(invitation.nonce), hex(challengeNonce))
        } else {
            listOf("ORION-PAIR-V2", invitation.invitationId,
                invitation.initiator.deviceId, invitation.initiator.signingKeyId,
                sha256Hex(invitation.initiator.keyAgreementPublicKey),
                responder.deviceId, responder.signingKeyId,
                sha256Hex(responder.keyAgreementPublicKey),
                hex(invitation.nonce), hex(challengeNonce))
        }
        return fields.joinToString("\n").toByteArray(StandardCharsets.UTF_8)
    }

    fun initiatorProofPayload(invitation: OrionPairingInvitation, responder: OrionFederatedDevice,
                              challengeNonce: ByteArray): ByteArray {
        require(invitation.initiator.isValid() && responder.isValid())
        require(challengeNonce.size == OrionPairingInvitation.NONCE_BYTES)
        require(invitation.initiator.protocolVersion == responder.protocolVersion) {
            "Les deux appareils doivent partager la même version de protocole."
        }
        val fields = if (responder.protocolVersion == 1) {
            listOf("ORION-PAIR-INIT-V1", invitation.invitationId,
                invitation.initiator.deviceId, invitation.initiator.signingKeyId,
                responder.deviceId, responder.signingKeyId, hex(invitation.nonce),
                hex(challengeNonce))
        } else {
            listOf("ORION-PAIR-INIT-V2", invitation.invitationId,
                invitation.initiator.deviceId, invitation.initiator.signingKeyId,
                sha256Hex(invitation.initiator.keyAgreementPublicKey),
                responder.deviceId, responder.signingKeyId,
                sha256Hex(responder.keyAgreementPublicKey),
                hex(invitation.nonce), hex(challengeNonce))
        }
        return fields.joinToString("\n").toByteArray(StandardCharsets.UTF_8)
    }

    fun verify(invitation: OrionPairingInvitation, challenge: OrionPairingChallenge,
               now: Instant, verifier: OrionSignatureVerifier, trustStore: OrionPeerTrustStore,
               explicitApproval: Boolean): OrionPairingResult {
        if (!invitation.isValid(now.epochSecond)) return OrionPairingResult(OrionPairingStatus.EXPIRED, "Invitation expirée ou invalide.")
        if (challenge.invitationId != invitation.invitationId ||
            !challenge.responder.isValid() ||
            challenge.responder.protocolVersion != invitation.initiator.protocolVersion ||
            challenge.challengeNonce.size != OrionPairingInvitation.NONCE_BYTES ||
            challenge.signature.size != 64 || challenge.initiatorSignature.size != 64) {
            return OrionPairingResult(OrionPairingStatus.REJECTED, "Challenge malformé ou lié à une autre invitation.")
        }
        val payload = runCatching { challengePayload(invitation, challenge.responder, challenge.challengeNonce) }.getOrNull()
            ?: return OrionPairingResult(OrionPairingStatus.REJECTED, "Identité invalide.")
        val initiatorPayload = runCatching {
            initiatorProofPayload(invitation, challenge.responder, challenge.challengeNonce)
        }.getOrNull() ?: return OrionPairingResult(OrionPairingStatus.REJECTED, "Transcript initiateur invalide.")
        val proofValid = runCatching {
            verifier.verify(invitation.initiator, initiatorPayload, challenge.initiatorSignature) &&
                verifier.verify(challenge.responder, payload, challenge.signature)
        }.getOrDefault(false)
        if (!proofValid)
            return OrionPairingResult(OrionPairingStatus.REJECTED, "Preuve de possession d'une des deux clés invalide.")
        val alreadyTrusted = runCatching {
            trustStore.isTrusted(challenge.responder.deviceId, challenge.responder.signingKeyId)
        }.getOrDefault(false)
        if (alreadyTrusted)
            return OrionPairingResult(OrionPairingStatus.PAIRED, "Cet appareil est déjà approuvé.")
        if (!explicitApproval)
            return OrionPairingResult(OrionPairingStatus.APPROVAL_REQUIRED, "Vérifier l'empreinte par un canal indépendant puis approuver explicitement.")
        val pinned = runCatching { trustStore.pin(challenge.responder) }.getOrDefault(false)
        return if (pinned) OrionPairingResult(OrionPairingStatus.PAIRED, "Appareil appairé et clé épinglée.")
        else OrionPairingResult(OrionPairingStatus.REJECTED, "Échec de persistance de la confiance; aucun appairage confirmé.")
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private fun sha256Hex(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/** Strict per-session sequence guard. Call only after authenticated decryption succeeds. */
class OrionReplayGuard(private val maxFutureGap: Long = 64L) {
    init { require(maxFutureGap in 1L..1024L) }
    private val highestBySession = mutableMapOf<String, Long>()
    @Synchronized fun accept(sessionId: String, sequence: Long): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9-]{16,64}")) || sequence < 0) return false
        val previous = highestBySession[sessionId] ?: -1L
        if (sequence <= previous) return false
        val gapTooLarge = if (previous < 0L) sequence >= maxFutureGap
            else sequence - previous > maxFutureGap
        if (gapTooLarge) return false
        highestBySession[sessionId] = sequence
        return true
    }
    @Synchronized fun forget(sessionId: String) { highestBySession.remove(sessionId) }
}

/**
 * Atomic persistence contract for replay protection. Implementations must commit
 * the new highest sequence durably before returning true and must never roll back.
 */
fun interface OrionReplaySequenceStore {
    fun acceptIfFresh(sessionId: String, sequence: Long, maxFutureGap: Long): Boolean
}

/** Replay guard that delegates to a durable, atomic host store rather than RAM state. */
class OrionDurableReplayGuard(
    private val store: OrionReplaySequenceStore,
    private val maxFutureGap: Long = 64L
) {
    init { require(maxFutureGap in 1L..1024L) }

    fun accept(sessionId: String, sequence: Long): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9-]{16,64}")) || sequence < 0L) return false
        return runCatching { store.acceptIfFresh(sessionId, sequence, maxFutureGap) }.getOrDefault(false)
    }
}

/** Only these user-data domains may be synchronized; credentials and executable code are excluded. */
enum class OrionSyncDomain(
    val pathArea: PortableDataArea,
    /** Exact domain label used by the Termux ORION-SYNC-BATCH v1 codec. */
    val wireDomain: String?,
) {
    MEMORY(PortableDataArea.MEMORY, null),
    KNOWLEDGE(PortableDataArea.KNOWLEDGE, "KNOWLEDGE"),
    DOCUMENTS(PortableDataArea.DOCUMENTS, "DOCUMENT"),
    CONVERSATIONS(PortableDataArea.CONVERSATIONS, null),
    TASKS(PortableDataArea.TASKS, "TASK"),
    SETTINGS(PortableDataArea.SETTINGS, null);

    /** V1 intentionally synchronizes only the three domains enabled by Termux. */
    val isWireSyncable: Boolean get() = wireDomain != null
}

data class OrionSyncConsent(
    val approvedDomains: Set<OrionSyncDomain>,
    val approvedAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
    /** Destructive synchronization is a separate, explicit consent. */
    val allowDeletes: Boolean = false
) {
    fun permits(domain: OrionSyncDomain, nowEpochSeconds: Long): Boolean =
        approvedAtEpochSeconds > 0 &&
            expiresAtEpochSeconds > approvedAtEpochSeconds &&
            expiresAtEpochSeconds - approvedAtEpochSeconds <= MAX_CONSENT_LIFETIME_SECONDS &&
            nowEpochSeconds in approvedAtEpochSeconds..expiresAtEpochSeconds &&
            domain in approvedDomains

    companion object { const val MAX_CONSENT_LIFETIME_SECONDS = 30L * 24L * 60L * 60L }
}

data class OrionSyncRequest(
    val peerDeviceId: String,
    val peerKeyId: String,
    val domains: Set<OrionSyncDomain>,
    val includeDeletes: Boolean = false
)

object OrionSyncPolicy {
    fun validate(request: OrionSyncRequest, localDeviceId: String, consent: OrionSyncConsent,
                 trustStore: OrionPeerTrustStore,
                 nowEpochSeconds: Long = Instant.now().epochSecond): Boolean {
        if ((request.includeDeletes && !consent.allowDeletes) ||
            request.peerDeviceId == localDeviceId ||
            !request.peerDeviceId.matches(Regex("[a-zA-Z0-9._-]{8,80}")) ||
            !request.peerKeyId.matches(Regex("[a-f0-9]{64}")) ||
            request.domains.isEmpty() || request.domains.size > OrionSyncDomain.entries.size) return false
        if (!runCatching { trustStore.isTrusted(request.peerDeviceId, request.peerKeyId) }.getOrDefault(false)) return false
        return request.domains.all { it.isWireSyncable && consent.permits(it, nowEpochSeconds) }
    }
}

/** Vector clock for deterministic causal comparison; missing counters are zero. */
data class OrionVectorClock(val counters: Map<String, Long>) {
    fun isValid(): Boolean = counters.size <= 64 &&
        counters.all { (id, value) -> id.matches(Regex("[a-zA-Z0-9._-]{8,80}")) && value >= 0L }
    fun compare(other: OrionVectorClock): CausalOrder {
        require(isValid() && other.isValid())
        val ids = counters.keys + other.counters.keys
        val less = ids.any { (counters[it] ?: 0L) < (other.counters[it] ?: 0L) }
        val greater = ids.any { (counters[it] ?: 0L) > (other.counters[it] ?: 0L) }
        return when {
            !less && !greater -> CausalOrder.EQUAL
            less && !greater -> CausalOrder.BEFORE
            !less && greater -> CausalOrder.AFTER
            else -> CausalOrder.CONCURRENT
        }
    }
    fun merge(other: OrionVectorClock): OrionVectorClock {
        require(isValid() && other.isValid())
        return OrionVectorClock((counters.keys + other.counters.keys).associateWith {
            maxOf(counters[it] ?: 0L, other.counters[it] ?: 0L)
        })
    }
}

enum class CausalOrder { BEFORE, AFTER, EQUAL, CONCURRENT }
enum class OrionConflictDecision { KEEP_LOCAL, ACCEPT_REMOTE, MERGE_REQUIRED, IDENTICAL }

data class OrionSyncRecordVersion(val recordId: String, val contentHash: String,
                                  val clock: OrionVectorClock, val tombstone: Boolean = false)

object OrionSyncConflictResolver {
    fun decide(local: OrionSyncRecordVersion, remote: OrionSyncRecordVersion): OrionConflictDecision {
        if (!local.recordId.matches(Regex("[A-Za-z0-9._-]{1,128}")) ||
            local.recordId != remote.recordId ||
            !local.contentHash.matches(Regex("[a-f0-9]{64}")) ||
            !remote.contentHash.matches(Regex("[a-f0-9]{64}")) ||
            !local.clock.isValid() || !remote.clock.isValid()) return OrionConflictDecision.MERGE_REQUIRED
        if (local.contentHash == remote.contentHash && local.tombstone == remote.tombstone)
            return OrionConflictDecision.IDENTICAL
        return when (local.clock.compare(remote.clock)) {
            CausalOrder.BEFORE -> OrionConflictDecision.ACCEPT_REMOTE
            CausalOrder.AFTER -> OrionConflictDecision.KEEP_LOCAL
            CausalOrder.EQUAL, CausalOrder.CONCURRENT -> OrionConflictDecision.MERGE_REQUIRED
        }
    }
}

/** Network adapters must guarantee authenticated encryption and peer-key pinning. */
interface OrionSecurePeerChannel : AutoCloseable {
    val peerDeviceId: String
    val isAuthenticated: Boolean
    val isEncrypted: Boolean
    fun send(frame: ByteArray)
    fun receive(maxBytes: Int): ByteArray?
}

object OrionFederationChannelPolicy {
    fun mayExchange(channel: OrionSecurePeerChannel, expectedPeerId: String): Boolean =
        channel.peerDeviceId == expectedPeerId && channel.isAuthenticated && channel.isEncrypted
}
