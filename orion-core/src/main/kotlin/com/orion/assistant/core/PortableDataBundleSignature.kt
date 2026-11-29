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
 * Ed25519 authenticity envelope for the exact canonical manifest bytes.
 *
 * The verifier must receive a public key already trusted by the user/device.
 * A public key carried beside an archive is NOT automatically trusted.
 * This authenticates the manifest and its hashes; it does not encrypt payloads.
 */
object PortableDataBundleSignature {
    private const val HEADER = "ORION-DATA-SIGNATURE"
    private const val VERSION = "1"
    const val MAX_SIGNATURE_BYTES = 4096
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun keyId(publicKey: PublicKey): String =
        sha256(publicKey.encoded)

    fun sign(
        manifestBytes: ByteArray,
        privateKey: PrivateKey,
        publicKey: PublicKey
    ): ByteArray {
        require(manifestBytes.size in 1..PortableDataBundleManifestCodec.MAX_MANIFEST_BYTES)
        require(PortableDataBundleManifestCodec.decode(manifestBytes) != null) {
            "Cannot sign an invalid ORION data manifest."
        }
        val signature = Signature.getInstance("Ed25519")
        signature.initSign(privateKey)
        signature.update(manifestBytes)
        val signed = signature.sign()
        val selfCheck = Signature.getInstance("Ed25519")
        selfCheck.initVerify(publicKey)
        selfCheck.update(manifestBytes)
        require(selfCheck.verify(signed)) { "Signing key pair does not match." }
        val text = buildString {
            append(HEADER).append('\n')
            append(VERSION).append('\n')
            append(keyId(publicKey)).append('\n')
            append(encoder.encodeToString(signed)).append('\n')
        }
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_SIGNATURE_BYTES)
        return bytes
    }

    /** Returns true only when signature and trusted-key fingerprint both match. */
    fun verify(
        manifestBytes: ByteArray,
        envelopeBytes: ByteArray,
        trustedPublicKey: PublicKey
    ): Boolean {
        if (manifestBytes.isEmpty() ||
            manifestBytes.size > PortableDataBundleManifestCodec.MAX_MANIFEST_BYTES ||
            PortableDataBundleManifestCodec.decode(manifestBytes) == null ||
            envelopeBytes.isEmpty() || envelopeBytes.size > MAX_SIGNATURE_BYTES) return false

        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(envelopeBytes)).toString()
        } catch (_: Exception) {
            return false
        }
        if (!text.endsWith('\n')) return false
        val lines = text.dropLast(1).split('\n')
        if (lines.size != 4 || lines[0] != HEADER || lines[1] != VERSION) return false
        val expectedKeyId = keyId(trustedPublicKey)
        if (lines[2] != expectedKeyId) return false
        val signatureBytes = try { decoder.decode(lines[3]) } catch (_: Exception) { return false }
        if (encoder.encodeToString(signatureBytes) != lines[3] || signatureBytes.size != 64) return false

        return runCatching {
            Signature.getInstance("Ed25519").run {
                initVerify(trustedPublicKey)
                update(manifestBytes)
                verify(signatureBytes)
            }
        }.getOrDefault(false)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
