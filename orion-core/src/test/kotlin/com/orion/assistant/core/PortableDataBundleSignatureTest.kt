package com.orion.assistant.core

import java.security.KeyPairGenerator
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PortableDataBundleSignatureTest {
    private fun manifestBytes() = PortableDataBundleManifestCodec.encode(
        PortableDataBundleManifest(
            "f".repeat(32), 1_800_000_000_000L,
            emptyList()
        )
    )

    private fun keyPair() = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    @Test fun trustedKeyVerifiesCanonicalManifestSignature() {
        val pair = keyPair()
        val manifest = manifestBytes()
        val envelope = PortableDataBundleSignature.sign(manifest, pair.private, pair.public)
        assertTrue(PortableDataBundleSignature.verify(manifest, envelope, pair.public))
    }

    @Test fun alteredManifestIsRejected() {
        val pair = keyPair()
        val manifest = manifestBytes()
        val envelope = PortableDataBundleSignature.sign(manifest, pair.private, pair.public)
        val altered = manifest.toString(Charsets.UTF_8)
            .replace("1800000000000", "1800000000001")
            .toByteArray(Charsets.UTF_8)
        assertFalse(PortableDataBundleSignature.verify(altered, envelope, pair.public))
    }

    @Test fun differentTrustedKeyIsRejected() {
        val signer = keyPair()
        val other = keyPair()
        val manifest = manifestBytes()
        val envelope = PortableDataBundleSignature.sign(manifest, signer.private, signer.public)
        assertNotEquals(
            PortableDataBundleSignature.keyId(signer.public),
            PortableDataBundleSignature.keyId(other.public)
        )
        assertFalse(PortableDataBundleSignature.verify(manifest, envelope, other.public))
    }

    @Test fun malformedOrNonCanonicalEnvelopeIsRejected() {
        val pair = keyPair()
        val manifest = manifestBytes()
        assertFalse(PortableDataBundleSignature.verify(manifest, byteArrayOf(0, 1), pair.public))
        val valid = PortableDataBundleSignature.sign(manifest, pair.private, pair.public)
        val text = valid.toString(Charsets.UTF_8).replace("\n1\n", "\n01\n")
        assertFalse(PortableDataBundleSignature.verify(manifest, text.toByteArray(), pair.public))
    }
}
