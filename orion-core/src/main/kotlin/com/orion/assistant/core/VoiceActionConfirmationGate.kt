package com.orion.assistant.core

/**
 * One-shot, expiring confirmation gate for actions requested through voice.
 * This class never executes an action; callers receive an opaque action id only
 * after an explicit affirmative phrase is recognized.
 */
class VoiceActionConfirmationGate(
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val timeoutMillis: Long = 30_000L
) {
    enum class Status { PENDING, CONFIRMED, CANCELLED, EXPIRED, NO_PENDING, IGNORED }
    data class Result(val status: Status, val actionId: String? = null, val description: String? = null)
    private data class Pending(
        val actionId: String,
        val description: String,
        val expiresAt: Long
    )

    private var pending: Pending? = null

    @Synchronized
    fun request(actionId: String, description: String): Result {
        val id = actionId.trim()
        val label = description.trim()
        require(id.isNotEmpty() && id.length <= 128) { "Invalid action identifier" }
        require(label.isNotEmpty() && label.length <= 240) { "Invalid action description" }
        require(timeoutMillis in 1_000L..120_000L) { "Invalid confirmation timeout" }
        val expires = nowMillis() + timeoutMillis
        pending = Pending(id, label, expires)
        return Result(Status.PENDING, description = label)
    }

    @Synchronized
    fun resolve(spokenConfirmation: String): Result {
        val current = pending ?: return Result(Status.NO_PENDING)
        if (nowMillis() >= current.expiresAt) {
            pending = null
            return Result(Status.EXPIRED)
        }
        val phrase = VoiceActivationPolicy.normalize(spokenConfirmation)
        val affirmative = setOf("oui", "confirme", "oui confirme", "je confirme", "valide", "oui valide")
        val negative = setOf("non", "non annule", "annule", "annuler", "je refuse", "ne confirme pas", "pas maintenant")
        return when {
            phrase in affirmative -> {
                pending = null
                Result(Status.CONFIRMED, current.actionId, current.description)
            }
            phrase in negative -> {
                pending = null
                Result(Status.CANCELLED)
            }
            else -> Result(Status.IGNORED, description = current.description)
        }
    }

    @Synchronized
    fun cancelAll() {
        pending = null
    }

    @Synchronized
    fun hasPending(): Boolean = pending?.let { nowMillis() < it.expiresAt } == true
}
