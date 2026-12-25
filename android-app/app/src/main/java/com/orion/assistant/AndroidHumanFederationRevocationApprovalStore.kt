package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.util.Base64
import com.orion.assistant.core.OrionFederatedDevice
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * One-shot human approval for one exact federation-revocation delivery.
 * The approval is bound to event ID, responder key material and endpoint;
 * it cannot be replayed for another event, peer, or destination.
 */
class AndroidHumanFederationRevocationApprovalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun confirmAndIssue(
        activity: Activity,
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String,
        onConfirmed: (String) -> Unit,
        onCancelled: () -> Unit = {}
    ) {
        require(eventId.matches(EVENT_ID_PATTERN))
        require(responder.isValid())
        require(endpoint.isNotBlank() && endpoint.length <= 512)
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
        if (approvalId.isBlank() || approvalId.length > 128) return false
        val raw = prefs.getString(approvalId, null) ?: return false
        // Consume first, even when expired or mismatched, to prevent replay probing.
        if (!prefs.edit().remove(approvalId).commit()) return false
        return runCatching {
            val record = JSONObject(raw)
            record.optLong("expiresAt", 0L) >= System.currentTimeMillis() &&
                record.optString("fingerprint") == fingerprint(eventId, responder, endpoint)
        }.getOrDefault(false)
    }

    @Synchronized
    private fun issue(
        eventId: String,
        responder: OrionFederatedDevice,
        endpoint: String
    ): String {
        val token = ByteArray(24).also(SecureRandom()::nextBytes)
            .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
        val record = JSONObject()
            .put("fingerprint", fingerprint(eventId, responder, endpoint))
            .put("expiresAt", System.currentTimeMillis() + APPROVAL_TTL_MS)
        check(prefs.edit().putString(token, record.toString()).commit()) {
            "federation_approval_persistence_failed"
        }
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
        const val PREFS = "orion_federation_human_approvals"
        const val APPROVAL_TTL_MS = 2 * 60 * 1000L
        val EVENT_ID_PATTERN = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}
