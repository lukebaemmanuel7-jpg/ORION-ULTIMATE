package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Versioned, immutable audit record for one human review of an uncertain effect.
 *
 * This model records the review and its verified outcome; it does not itself
 * authorize a state transition or establish provider evidence.
 */
data class OrionExternalEffectAuditEvent(
    val eventSchemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val eventId: String,
    val effectId: String,
    val identityDigest: String,
    val requestSha256: String,
    val observedState: OrionExternalEffectState,
    val observedVersion: Long,
    val resultingState: OrionExternalEffectState? = null,
    val resultingVersion: Long? = null,
    val decision: OrionExternalEffectHumanDecision,
    val reasonCode: String,
    val reviewerRef: String,
    val approvalDigest: String,
    val evidenceRef: String? = null,
    val evidenceDigest: String? = null,
    val verificationResult: OrionExternalEffectVerificationResult,
    val timestampEpochMillis: Long,
    val transactionId: String,
    val previousEventDigest: String? = null,
    val eventDigest: String
) {
    fun expectedEventDigest(): String = OrionExternalEffectHumanResolutionDigest.sha256(
        "ORION_EXTERNAL_EFFECT_AUDIT_EVENT_V1",
        eventSchemaVersion.toString(), eventId, effectId, identityDigest,
        requestSha256, observedState.name, observedVersion.toString(),
        resultingState?.name, resultingVersion?.toString(), decision.name,
        reasonCode, reviewerRef, approvalDigest, evidenceRef, evidenceDigest,
        verificationResult.name, timestampEpochMillis.toString(), transactionId,
        previousEventDigest
    )

    fun matchesIdentity(identity: OrionExternalEffectIdentity): Boolean =
        identity.isValid() && effectId == identity.effectId &&
            requestSha256 == identity.requestSha256 &&
            identityDigest == OrionExternalEffectHumanResolutionDigest.identitySha256(identity)

    fun isValid(): Boolean {
        if (eventSchemaVersion != CURRENT_SCHEMA_VERSION ||
            !eventId.matches(EVENT_ID_PATTERN) ||
            !effectId.matches(EFFECT_ID_PATTERN) ||
            !identityDigest.matches(SHA256_PATTERN) ||
            !requestSha256.matches(SHA256_PATTERN) ||
            observedState != OrionExternalEffectState.UNKNOWN_REQUIRES_RECONCILIATION ||
            observedVersion < 0 || observedVersion == Long.MAX_VALUE ||
            !reasonCode.matches(REASON_CODE_PATTERN) ||
            !reviewerRef.matches(REVIEWER_REF_PATTERN) ||
            !approvalDigest.matches(SHA256_PATTERN) ||
            (evidenceRef != null && !evidenceRef.matches(EVIDENCE_REF_PATTERN)) ||
            (evidenceDigest != null && !evidenceDigest.matches(SHA256_PATTERN)) ||
            timestampEpochMillis <= 0 ||
            !transactionId.matches(TRANSACTION_ID_PATTERN) ||
            (previousEventDigest != null && !previousEventDigest.matches(SHA256_PATTERN)) ||
            !eventDigest.matches(SHA256_PATTERN)
        ) return false

        if ((resultingState == null) != (resultingVersion == null)) return false
        if (resultingState == null) {
            if (verificationResult != OrionExternalEffectVerificationResult.NOT_REQUIRED &&
                verificationResult != OrionExternalEffectVerificationResult.INDETERMINATE
            ) return false
        } else {
            if (resultingVersion != observedVersion + 1) return false
            val validOutcome = when (verificationResult) {
                OrionExternalEffectVerificationResult.APPLIED ->
                    resultingState == OrionExternalEffectState.SUCCEEDED
                OrionExternalEffectVerificationResult.NOT_APPLIED ->
                    resultingState == OrionExternalEffectState.RETRYABLE_FAILURE ||
                        resultingState == OrionExternalEffectState.TERMINAL_FAILURE
                OrionExternalEffectVerificationResult.INDETERMINATE,
                OrionExternalEffectVerificationResult.NOT_REQUIRED -> false
            }
            if (!validOutcome) return false
        }

        val decisionMatchesVerification = when (decision) {
            OrionExternalEffectHumanDecision.SUBMIT_APPLIED_EVIDENCE ->
                verificationResult == OrionExternalEffectVerificationResult.APPLIED ||
                    verificationResult == OrionExternalEffectVerificationResult.INDETERMINATE
            OrionExternalEffectHumanDecision.SUBMIT_NOT_APPLIED_EVIDENCE ->
                verificationResult == OrionExternalEffectVerificationResult.NOT_APPLIED ||
                    verificationResult == OrionExternalEffectVerificationResult.INDETERMINATE
            OrionExternalEffectHumanDecision.REQUEST_RECONCILIATION,
            OrionExternalEffectHumanDecision.HOLD_AND_ESCALATE,
            OrionExternalEffectHumanDecision.FLAG_DIVERGENCE ->
                verificationResult == OrionExternalEffectVerificationResult.NOT_REQUIRED ||
                    verificationResult == OrionExternalEffectVerificationResult.INDETERMINATE
        }
        if (!decisionMatchesVerification || (evidenceRef == null) != (evidenceDigest == null)) return false
        if (verificationResult == OrionExternalEffectVerificationResult.APPLIED ||
            verificationResult == OrionExternalEffectVerificationResult.NOT_APPLIED
        ) {
            if (evidenceRef == null || evidenceDigest == null) return false
        }
        return eventDigest == expectedEventDigest()
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        private val EVENT_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
        private val EFFECT_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
        private val SHA256_PATTERN = Regex("[a-f0-9]{64}")
        private val REASON_CODE_PATTERN = Regex("[A-Z][A-Z0-9_]{1,63}")
        private val REVIEWER_REF_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,159}")
        private val EVIDENCE_REF_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,255}")
        private val TRANSACTION_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
    }
}

enum class OrionExternalEffectHumanDecision {
    REQUEST_RECONCILIATION,
    HOLD_AND_ESCALATE,
    SUBMIT_APPLIED_EVIDENCE,
    SUBMIT_NOT_APPLIED_EVIDENCE,
    FLAG_DIVERGENCE
}

enum class OrionExternalEffectVerificationResult {
    APPLIED,
    NOT_APPLIED,
    INDETERMINATE,
    NOT_REQUIRED
}

/**
 * Non-reusable approval/nonce marker stored in the same durable snapshot as
 * its audit event and any permitted effect transition. Contains digests only.
 */
data class OrionExternalEffectApprovalConsumption(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val nonceDigest: String,
    val approvalDigest: String,
    val eventId: String,
    val effectId: String,
    val transactionId: String,
    val consumedAtEpochMillis: Long
) {
    fun isValid(): Boolean =
        schemaVersion == CURRENT_SCHEMA_VERSION &&
            nonceDigest.matches(SHA256_PATTERN) &&
            approvalDigest.matches(SHA256_PATTERN) &&
            eventId.matches(IDENTIFIER_PATTERN) &&
            effectId.matches(IDENTIFIER_PATTERN) &&
            transactionId.matches(IDENTIFIER_PATTERN) &&
            consumedAtEpochMillis > 0

    fun matches(event: OrionExternalEffectAuditEvent): Boolean =
        isValid() && event.isValid() &&
            approvalDigest == event.approvalDigest &&
            eventId == event.eventId &&
            effectId == event.effectId &&
            transactionId == event.transactionId &&
            consumedAtEpochMillis == event.timestampEpochMillis

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        private val SHA256_PATTERN = Regex("[a-f0-9]{64}")
        private val IDENTIFIER_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
    }
}

enum class OrionExternalEffectTransactionStatus {
    COMMITTED,
    ALREADY_COMMITTED,
    STALE_EFFECT,
    APPROVAL_REPLAYED,
    IDENTITY_CONFLICT,
    LIMIT_REACHED,
    INVALID_TRANSACTION,
    STORE_ERROR
}

/**
 * Successful results identify the durable transaction, event and generation.
 * Failed results carry no success-shaped metadata.
 */
data class OrionExternalEffectTransactionResult(
    val status: OrionExternalEffectTransactionStatus,
    val transactionId: String? = null,
    val eventId: String? = null,
    val snapshotGeneration: Long? = null
) {
    fun isValid(): Boolean {
        val success = status == OrionExternalEffectTransactionStatus.COMMITTED ||
            status == OrionExternalEffectTransactionStatus.ALREADY_COMMITTED
        if (!success) return transactionId == null && eventId == null && snapshotGeneration == null
        return transactionId != null && transactionId.matches(IDENTIFIER_PATTERN) &&
            eventId != null && eventId.matches(IDENTIFIER_PATTERN) &&
            snapshotGeneration != null && snapshotGeneration >= 0
    }

    companion object {
        private val IDENTIFIER_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,127}")
    }
}

/** Shared versioned, length-prefixed SHA-256 encoding for resolution records. */
internal object OrionExternalEffectHumanResolutionDigest {
    fun identitySha256(identity: OrionExternalEffectIdentity): String = sha256(
        "ORION_EXTERNAL_EFFECT_IDENTITY_V1",
        identity.taskId, identity.effectId, identity.providerId,
        identity.operationId, identity.requestSha256
    )

    fun sha256(vararg fields: String?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fields.forEach { field ->
            if (field == null) {
                digest.update(ByteBuffer.allocate(4).putInt(-1).array())
            } else {
                val bytes = field.toByteArray(StandardCharsets.UTF_8)
                digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
                digest.update(bytes)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }
}
