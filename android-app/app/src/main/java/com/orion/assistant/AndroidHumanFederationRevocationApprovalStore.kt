package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.os.SystemClock
import android.util.Base64
import com.orion.assistant.core.OrionFederatedDevice
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * One-shot human approval for one exact federation-revocation delivery.
 * Approval capabilities are process-local and short-lived: they are never
 * persisted to preferences, files, backups, or the encrypted event outbox.
 */
class AndroidHumanFederationRevocationApprovalStore {
    private data class ApprovalRecord(
        val fingerprint: String,
        val expiresAtElapsedRealtimeMs: Long
    )

    private val approvals = mutableMapOf<String, ApprovalRecord>()

    fun confirmAndIssue(
        activity: Activity,
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String,
        onConfirmed: (String) -> Unit,
        onCancelled: () -> Unit = {}
    ) {
        if (!eventId.matches(EVENT_ID_PATTERN) || !responder.isValid() ||
            endpoint.isBlank() || endpoint.length > 512) {
            onCancelled()
            return
        }
        if (activity.isFinishing || activity.isDestroyed) {
            onCancelled()
            return
        }
        val summary = buildString {
            append("ORION / RÉVOCATION FÉDÉRÉE\n\n")
            append("Événement signé : ").append(eventId).append("\n")
            append("Appareil répondant : ").append(responder.deviceId).append("\n")
            append("Empreinte clé répondant : ").append(responder.signingKeyId).append("\n")
            append("Destination HTTPS : ").append(endpoint).append("\n\n")
            append("Cette opération transmet un événement de révocation déjà signé et enregistré. ")
            append("Elle ne peut pas être annulée après réception par le pair.")
        }
        AlertDialog.Builder(activity)
            .setTitle("Confirmation humaine requise")
            .setMessage(summary)
            .setNegativeButton("Annuler") { _, _ -> onCancelled() }
            .setPositiveButton("Autoriser cet envoi") { _, _ ->
                val token = runCatching { issue(eventId, responder, endpoint) }.getOrNull()
                if (token == null) onCancelled() else onConfirmed(token)
            }
            .setOnCancelListener { onCancelled() }
            .show()
    }

    @Synchronized
    fun consume(
        approvalId: String,
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String
    ): Boolean {
        if (!approvalId.matches(APPROVAL_ID_PATTERN)) return false
        // Remove before checking the binding or expiry: every attempt is one-shot.
        val record = approvals.remove(approvalId) ?: return false
        return record.expiresAtElapsedRealtimeMs >= SystemClock.elapsedRealtime() &&
            record.fingerprint == fingerprint(eventId, responder, endpoint)
    }

    @Synchronized
    private fun issue(
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String
    ): String {
        val now = SystemClock.elapsedRealtime()
        approvals.entries.removeAll { it.value.expiresAtElapsedRealtimeMs < now }
        check(approvals.size < MAX_PENDING_APPROVALS) {
            "too_many_pending_federation_approvals"
        }
        val token = ByteArray(24).also(SecureRandom()::nextBytes)
            .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
        approvals[token] = ApprovalRecord(
            fingerprint = fingerprint(eventId, responder, endpoint),
            expiresAtElapsedRealtimeMs = now + APPROVAL_TTL_MS
        )
        return token
    }

    private fun fingerprint(
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String
    ): String {
        val canonical = JSONObject()
            .put("eventId", eventId)
            .put("responderDeviceId", responder.deviceId)
            .put("responderSigningKeyId", responder.signingKeyId)
            .put("responderSigningPublicKey", Base64.encodeToString(responder.signingPublicKey, Base64.NO_WRAP))
            .put("responderProtocolVersion", responder.protocolVersion)
            .put("responderAgreementPublicKey", Base64.encodeToString(responder.keyAgreementPublicKey, Base64.NO_WRAP))
            .put("endpoint", endpoint)
            .toString()
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val APPROVAL_TTL_MS = 2 * 60 * 1000L
        const val MAX_PENDING_APPROVALS = 16
        val EVENT_ID_PATTERN = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        val APPROVAL_ID_PATTERN = Regex("[A-Za-z0-9_-]{32}")
    }
}
