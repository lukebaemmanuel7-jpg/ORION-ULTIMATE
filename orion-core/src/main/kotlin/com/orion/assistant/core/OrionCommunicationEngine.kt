package com.orion.assistant.core

import java.util.UUID

enum class OrionCommunicationChannel { SMS, WHATSAPP, EMAIL }
enum class OrionCommunicationStatus { NEEDS_CONFIRMATION, SENT, CANCELLED, REJECTED, UNAVAILABLE, FAILED }

data class OrionCommunicationRequest(
    val channel: OrionCommunicationChannel,
    val recipient: String,
    val message: String
)

data class OrionCommunicationResult(
    val status: OrionCommunicationStatus,
    val actionId: String? = null,
    val message: String
)

fun interface OrionCommunicationProvider {
    /** Platform adapter performs exactly one send to the validated recipient. */
    fun send(request: OrionCommunicationRequest): Boolean
}

fun interface OrionCommunicationPermission {
    /** Must re-check the current user grant for this channel. */
    fun isGranted(channel: OrionCommunicationChannel): Boolean
}

/** External communication is never sent before a one-shot, time-limited confirmation. */
class OrionCommunicationEngine(
    private val provider: OrionCommunicationProvider?,
    private val permission: OrionCommunicationPermission,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val confirmationLifetimeMillis: Long = 120_000L
) {
    private data class Pending(
        val actionId: String,
        val request: OrionCommunicationRequest,
        val createdAt: Long,
        val expiresAt: Long
    )
    private var pending: Pending? = null

    init { require(confirmationLifetimeMillis in 5_000L..300_000L) }

    @Synchronized
    fun request(request: OrionCommunicationRequest): OrionCommunicationResult {
        // A new request invalidates any older, unconfirmed external action.
        pending = null
        val invalid = validate(request)
        if (invalid != null) return OrionCommunicationResult(OrionCommunicationStatus.REJECTED, message = invalid)
        if (provider == null) return OrionCommunicationResult(
            OrionCommunicationStatus.UNAVAILABLE, message = "Aucun adaptateur de communication n'est installé."
        )
        if (!runCatching { permission.isGranted(request.channel) }.getOrDefault(false)) {
            return OrionCommunicationResult(OrionCommunicationStatus.REJECTED, message = "Autorisation absente pour ce canal.")
        }
        val now = nowEpochMillis()
        if (now <= 0L || now > Long.MAX_VALUE - confirmationLifetimeMillis) {
            return OrionCommunicationResult(OrionCommunicationStatus.REJECTED, message = "Horloge système invalide.")
        }
        val id = UUID.randomUUID().toString()
        pending = Pending(id, request.copy(recipient = normalizeRecipient(request)), now, now + confirmationLifetimeMillis)
        return OrionCommunicationResult(
            OrionCommunicationStatus.NEEDS_CONFIRMATION,
            id,
            "Confirmer l'envoi " + request.channel.name + " au destinataire indiqué ? Le contenu n'est pas encore envoyé."
        )
    }

    @Synchronized
    fun confirm(actionId: String, explicitlyConfirmed: Boolean): OrionCommunicationResult {
        val current = pending ?: return OrionCommunicationResult(
            OrionCommunicationStatus.REJECTED, message = "Aucune communication en attente."
        )
        if (actionId != current.actionId) return OrionCommunicationResult(
            OrionCommunicationStatus.REJECTED, message = "Identifiant de confirmation invalide."
        )
        pending = null
        if (!explicitlyConfirmed) return OrionCommunicationResult(
            OrionCommunicationStatus.CANCELLED, message = "Envoi annulé; aucun message n'a été envoyé."
        )
        val confirmedAt = nowEpochMillis()
        if (confirmedAt !in current.createdAt..current.expiresAt) return OrionCommunicationResult(
            OrionCommunicationStatus.REJECTED, message = "Confirmation expirée; aucun message n'a été envoyé."
        )
        if (!runCatching { permission.isGranted(current.request.channel) }.getOrDefault(false)) {
            return OrionCommunicationResult(OrionCommunicationStatus.REJECTED, message = "Autorisation retirée avant l'envoi.")
        }
        val sent = runCatching { provider?.send(current.request) == true }.getOrDefault(false)
        return if (sent) OrionCommunicationResult(
            OrionCommunicationStatus.SENT, message = "Le fournisseur a confirmé la transmission."
        ) else OrionCommunicationResult(
            OrionCommunicationStatus.FAILED, message = "La transmission a échoué ou n'a pas pu être confirmée."
        )
    }

    @Synchronized fun cancel() { pending = null }

    @Synchronized
    fun hasPending(): Boolean = pending?.let { nowEpochMillis() in it.createdAt..it.expiresAt } == true

    private fun validate(request: OrionCommunicationRequest): String? {
        if (request.message.isBlank() || request.message.length > MAX_MESSAGE_CHARS ||
            request.message.any { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' }) {
            return "Message vide, trop long ou contenant des caractères de contrôle."
        }
        val recipient = request.recipient.trim()
        val valid = when (request.channel) {
            OrionCommunicationChannel.SMS, OrionCommunicationChannel.WHATSAPP ->
                recipient.matches(Regex("\\+?[0-9][0-9 .()\\-]{5,24}"))
            OrionCommunicationChannel.EMAIL ->
                recipient.length <= 254 && recipient.matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
        }
        return if (valid) null else "Destinataire invalide pour le canal demandé."
    }

    private fun normalizeRecipient(request: OrionCommunicationRequest): String =
        if (request.channel == OrionCommunicationChannel.SMS || request.channel == OrionCommunicationChannel.WHATSAPP) {
            val digits = request.recipient.filter { it.isDigit() }
            if (request.recipient.trim().startsWith("+")) "+$digits" else digits
        } else request.recipient.trim()

    companion object { const val MAX_MESSAGE_CHARS = 4_000 }
}
