package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.util.Base64

/**
 * Authenticated, versioned wrapper around the canonical expected-file index.
 *
 * The public key is supplied by the caller and is never accepted from this
 * envelope. minimumGeneration must come from independently protected state
 * if rollback resistance is required; a caller-supplied value alone is not
 * durable anti-rollback protection.
 */
data class PortableDataTrustedIndexSnapshot(
    val generation: Long,
    val createdAtEpochMillis: Long,
    val files: Map<String, PortableDataExpectedFile>,
    val signerKeyId: String
)

object PortableDataTrustedIndexEnvelope {
    private const val HEADER = "ORION-DATA-TRUSTED-INDEX"
    private const val VERSION = "1"
    private const val MAX_ENVELOPE_BYTES = 1_060_000
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encodeSigned(
        files: Map<String, PortableDataExpectedFile>,
        generation: Long,
        createdAtEpochMillis: Long,
        privateKey: PrivateKey,
        publicKey: PublicKey
    ): ByteArray? {
        if (generation <= 0L || createdAtEpochMillis <= 0L) return null
        val index = PortableDataTrustedIndexCodec.encode(files) ?: return null
        val keyId = fingerprint(publicKey)
        val unsigned = buildString {
            append(HEADER).append('\n')
            append(VERSION).append('\n')
            append(generation).append('\n')
            append(createdAtEpochMillis).append('\n')
            append(keyId).append('\n')
            append(encoder.encodeToString(index)).append('\n')
        }.toByteArray(StandardCharsets.UTF_8)
        val signature = try {
            Signature.getInstance("Ed25519").run {
                initSign(privateKey)
                update(unsigned)
                sign()
            }
        } catch (_: Exception) { return null }
        // Refuse mismatched key pairs before persisting an unusable baseline.
        val selfCheck = runCatching {
            Signature.getInstance("Ed25519").run {
                initVerify(publicKey)
                update(unsigned)
                verify(signature)
            }
        }.getOrDefault(false)
        if (!selfCheck || signature.size != 64) return null
        val result = unsigned + (encoder.encodeToString(signature) + "\n").toByteArray(StandardCharsets.UTF_8)
        return result.takeIf { it.size <= MAX_ENVELOPE_BYTES }
    }

    /**
     * Returns a snapshot only after strict canonical parsing, key pin matching,
     * Ed25519 verification and generation floor validation.
     */
    fun decodeAndVerify(
        envelopeBytes: ByteArray,
        trustedPublicKey: PublicKey,
        minimumGeneration: Long = 0L
    ): PortableDataTrustedIndexSnapshot? {
        if (envelopeBytes.isEmpty() || envelopeBytes.size > MAX_ENVELOPE_BYTES ||
            minimumGeneration < 0L) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(envelopeBytes)).toString()
        } catch (_: Exception) { return null }
        if (!text.endsWith('\n')) return null
        val lines = text.dropLast(1).split('\n')
        if (lines.size != 7 || lines[0] != HEADER || lines[1] != VERSION) return null
        val generation = lines[2].toLongOrNull()
            ?.takeIf { it > 0L && it.toString() == lines[2] } ?: return null
        if (generation < minimumGeneration) return null
        val createdAt = lines[3].toLongOrNull()
            ?.takeIf { it > 0L && it.toString() == lines[3] } ?: return null
        val keyId = fingerprint(trustedPublicKey)
        if (lines[4] != keyId) return null
        val indexBytes = decodeCanonicalBase64(lines[5]) ?: return null
        val signatureBytes = decodeCanonicalBase64(lines[6]) ?: return null
        if (signatureBytes.size != 64) return null
        val unsigned = lines.take(6).joinToString("\n", postfix = "\n")
            .toByteArray(StandardCharsets.UTF_8)
        val valid = runCatching {
            Signature.getInstance("Ed25519").run {
                initVerify(trustedPublicKey)
                update(unsigned)
                verify(signatureBytes)
            }
        }.getOrDefault(false)
        if (!valid) return null
        val files = PortableDataTrustedIndexCodec.decode(indexBytes) ?: return null
        return PortableDataTrustedIndexSnapshot(generation, createdAt, files.toSortedMap(), keyId)
    }

    fun fingerprint(publicKey: PublicKey): String =
        MessageDigest.getInstance("SHA-256").digest(publicKey.encoded)
            .joinToString("") { "%02x".format(it) }

    private fun decodeCanonicalBase64(value: String): ByteArray? {
        val decoded = try { decoder.decode(value) } catch (_: Exception) { return null }
        return decoded.takeIf { encoder.encodeToString(it) == value }
    }
}
