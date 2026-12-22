package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Signed, non-expiring revocation statement.
 *
 * This is the platform-neutral contract only: a host must persist the tombstone
 * and replay marker atomically before reporting APPLIED. Network delivery and
 * administrator-key provisioning are deliberately outside this type.
 */
data class OrionFederationRevocation(
    val issuer: OrionFederatedDevice,
    val targetDeviceId: String,
    val targetSigningKeyId: String,
    val eventId: String,
    val registryVersion: Long,
    val issuedAtEpochSeconds: Long,
    val signature: ByteArray
) {
    fun signingPayload(): ByteArray {
        require(isStructurallyValid())
        val fields = listOf(
            "ORION-FEDERATION-REVOCATION-V1",
            issuer.deviceId,
            issuer.signingKeyId,
            targetDeviceId,
            targetSigningKeyId,
            eventId,
            registryVersion.toString(),
            issuedAtEpochSeconds.toString()
        )
        return fields.joinToString("\n").toByteArray(StandardCharsets.UTF_8)
    }

    fun isStructurallyValid(): Boolean =
        issuer.isValid() &&
            targetDeviceId.matches(Regex("[A-Za-z0-9._-]{8,80}")) &&
            targetSigningKeyId.matches(Regex("[a-f0-9]{64}")) &&
            eventId.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) &&
            registryVersion > 0L &&
            issuedAtEpochSeconds > 0L &&
            signature.size == 64 &&
            !(issuer.deviceId == targetDeviceId && issuer.signingKeyId == targetSigningKeyId)

    fun fingerprint(): String = MessageDigest.getInstance("SHA-256")
        .digest(signingPayload() + signature)
        .joinToString("") { "%02x".format(it) }
}

enum class OrionRevocationApplyResult {
    APPLIED, ALREADY_APPLIED, REJECTED, STALE_REGISTRY_VERSION, STORAGE_FAILURE
}

/** Host implementation must atomically persist tombstone + event replay marker. */
fun interface OrionFederationRevocationStore {
    fun applyAtomically(event: OrionFederationRevocation): OrionRevocationApplyResult
}

/**
 * Verifies issuer authorization and signature before durable application.
 * The authorization callback must check an independently pinned administrator
 * identity and its revocation authority; ordinary sync:read/write is insufficient.
 */
object OrionFederationRevocationProtocol {
    fun verifyAndApply(
        event: OrionFederationRevocation,
        verifier: OrionSignatureVerifier,
        issuerHasRevocationAuthority: (OrionFederatedDevice) -> Boolean,
        store: OrionFederationRevocationStore
    ): OrionRevocationApplyResult {
        if (!event.isStructurallyValid()) return OrionRevocationApplyResult.REJECTED
        val authorized = runCatching { issuerHasRevocationAuthority(event.issuer) }.getOrDefault(false)
        if (!authorized) return OrionRevocationApplyResult.REJECTED
        val valid = runCatching {
            verifier.verify(event.issuer, event.signingPayload(), event.signature)
        }.getOrDefault(false)
        if (!valid) return OrionRevocationApplyResult.REJECTED
        return runCatching { store.applyAtomically(event) }
            .getOrDefault(OrionRevocationApplyResult.STORAGE_FAILURE)
    }
}
