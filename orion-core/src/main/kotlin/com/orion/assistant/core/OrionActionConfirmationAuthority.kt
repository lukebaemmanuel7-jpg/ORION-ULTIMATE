package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** Consumes a one-time approval bound to one exact capability and argument set. */
fun interface OrionActionConfirmationVerifier {
    fun consume(token: String, capabilityId: String, arguments: Map<String, String>): Boolean
}

/**
 * Host-owned confirmation authority. The host must call issueAfterUserApproval
 * only after displaying the exact action and receiving an explicit user tap.
 * Tokens expire, are single-use, and cannot be replayed for changed arguments.
 */
class OrionActionConfirmationAuthority(
    private val ttlMillis: Long = 60_000L,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val secureRandom: SecureRandom = SecureRandom(),
    private val maxPending: Int = 1_024
) : OrionActionConfirmationVerifier {
    private data class Pending(val capabilityId: String, val digest: ByteArray, val expiresAt: Long)
    private val pending = ConcurrentHashMap<String, Pending>()

    init {
        require(ttlMillis in 1_000L..300_000L)
        require(maxPending in 1..10_000)
    }

    @Synchronized
    fun issueAfterUserApproval(capabilityId: String, arguments: Map<String, String>): String {
        require(capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(arguments.size <= 32)
        require(arguments.all { (key, value) ->
            key.isNotBlank() && key.length <= 128 && value.length <= 8_192
        })
        val now = nowEpochMillis()
        pending.entries.removeIf { it.value.expiresAt < now }
        check(pending.size < maxPending) { "Trop de confirmations en attente." }
        val bytes = ByteArray(32).also(secureRandom::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        pending[token] = Pending(capabilityId, digest(capabilityId, arguments), now + ttlMillis)
        return token
    }

    override fun consume(token: String, capabilityId: String, arguments: Map<String, String>): Boolean {
        if (token.isBlank() || capabilityId.isBlank()) return false
        // Remove before checking binding: even a mismatched attempt burns the token.
        val approval = pending.remove(token) ?: return false
        if (nowEpochMillis() > approval.expiresAt) return false
        if (approval.capabilityId != capabilityId) return false
        return MessageDigest.isEqual(approval.digest, digest(capabilityId, arguments))
    }

    @Synchronized
    fun pendingCount(): Int {
        val now = nowEpochMillis()
        pending.entries.removeIf { it.value.expiresAt < now }
        return pending.size
    }

    private fun digest(capabilityId: String, arguments: Map<String, String>): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(value: String) {
            val encoded = value.toByteArray(StandardCharsets.UTF_8)
            digest.update(ByteBuffer.allocate(4).putInt(encoded.size).array())
            digest.update(encoded)
        }
        add(capabilityId)
        arguments.toSortedMap().forEach { (key, value) ->
            add(key)
            add(value)
        }
        return digest.digest()
    }
}
