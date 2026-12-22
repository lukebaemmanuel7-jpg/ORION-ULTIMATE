package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreAuthorityManifestAnchorTest {
    private fun keyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun sha256(bytes: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun payload(publicKey: ByteArray, version: Long, issuedAt: Long): ByteArray {
        val keyId = sha256(publicKey)
        // Python's manifest codec signs sorted-key, compact UTF-8 JSON.
        val text = """{"authorities":[{"capabilities":["federation:revoke"],"device_id":"orion-admin-0001","expires_at":1900000000,"not_before":1799999000,"public_key_sha256":"$keyId","signing_key_id":"$keyId"}],"issued_at":$issuedAt,"manifest_version":$version,"schema_version":2}"""
        return text.toByteArray(StandardCharsets.UTF_8)
    }

    private fun sign(pair: KeyPair, payload: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(payload)
            sign()
        }

    @Test
    fun distinguishesMissingValidAndCorruptPersistedAnchor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "anchor-" + UUID.randomUUID().toString().replace("-", "")
        val pair = keyPair()
        val root = pair.public.encoded
        val signedPayload = payload(root, 1L, 1_800_000_000L)
        val anchor = AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }

        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.StorageStatus.NOT_PROVISIONED,
            anchor.storageStatus()
        )
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ACCEPTED,
            anchor.pinRootAndAcceptManifest(
                root, sha256(root), signedPayload, sign(pair, signedPayload),
                1L, 1_800_000_000L, explicitlyApproved = true
            )
        )
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.StorageStatus.VALID,
            anchor.storageStatus()
        )

        val persisted = java.io.File(
            context.noBackupFilesDir,
            "orion-authority-anchor-$namespace.enc"
        )
        persisted.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.StorageStatus.INVALID,
            anchor.storageStatus()
        )
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.STORAGE_FAILURE,
            anchor.pinRootAndAcceptManifest(
                root, sha256(root), signedPayload, sign(pair, signedPayload),
                2L, 1_800_000_001L, explicitlyApproved = true
            )
        )
    }

    @Test
    fun rootPinRequiresApprovalAndManifestVersionIsMonotonicAcrossInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "anchor-" + UUID.randomUUID().toString().replace("-", "")
        val pair = keyPair()
        val root = pair.public.encoded
        val fingerprint = sha256(root)
        val firstPayload = payload(root, 2L, 1_800_000_000L)
        val firstSignature = sign(pair, firstPayload)
        val anchor = AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }

        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.APPROVAL_REQUIRED,
            anchor.pinRootAndAcceptManifest(
                root, fingerprint, firstPayload, firstSignature, 2L,
                1_800_000_000L, explicitlyApproved = false
            )
        )
        assertNull(anchor.snapshot())

        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ACCEPTED,
            anchor.pinRootAndAcceptManifest(
                root, fingerprint, firstPayload, firstSignature, 2L,
                1_800_000_000L, explicitlyApproved = true
            )
        )
        assertEquals(2L, anchor.snapshot()!!.manifestVersion)
        assertEquals(sha256(firstPayload), anchor.snapshot()!!.manifestDigestSha256)
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ROOT_MISMATCH,
            anchor.pinRootAndAcceptManifest(
                root, "0".repeat(64), firstPayload, firstSignature, 2L,
                1_800_000_000L, explicitlyApproved = true
            )
        )

        val restored = AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ALREADY_CURRENT,
            restored.acceptManifest(firstPayload, firstSignature, 2L, 1_800_000_000L)
        )

        val olderPayload = payload(root, 1L, 1_799_999_999L)
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ROLLBACK_REJECTED,
            restored.acceptManifest(olderPayload, sign(pair, olderPayload), 1L, 1_799_999_999L)
        )

        val sameVersionDifferentPayload = payload(root, 2L, 1_800_000_001L)
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ROLLBACK_REJECTED,
            restored.acceptManifest(
                sameVersionDifferentPayload, sign(pair, sameVersionDifferentPayload),
                2L, 1_800_000_001L
            )
        )

        val nextPayload = payload(root, 3L, 1_800_000_050L)
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ACCEPTED,
            restored.acceptManifest(nextPayload, sign(pair, nextPayload), 3L, 1_800_000_050L)
        )
        assertEquals(3L, AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }.snapshot()!!.manifestVersion)
    }

    @Test
    fun rejectsWrongRootFingerprintSignatureTamperingAndNonCanonicalPayload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "anchor-" + UUID.randomUUID().toString().replace("-", "")
        val pair = keyPair()
        val root = pair.public.encoded
        val fingerprint = sha256(root)
        val signed = payload(root, 1L, 1_800_000_000L)
        val anchor = AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }

        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ROOT_MISMATCH,
            anchor.pinRootAndAcceptManifest(
                root, "0".repeat(64), signed, sign(pair, signed), 1L,
                1_800_000_000L, explicitlyApproved = true
            )
        )
        val altered = signed.copyOf().also { it[it.lastIndex] = '3'.code.toByte() }
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.INVALID_SIGNATURE,
            anchor.pinRootAndAcceptManifest(
                root, fingerprint, altered, sign(pair, signed), 1L,
                1_800_000_000L, explicitlyApproved = true
            )
        )

        val duplicateKeyPayload = (
            """{"schema_version":2,"schema_version":2,"manifest_version":1,"issued_at":1800000000,"authorities":[]}"""
        ).toByteArray(StandardCharsets.UTF_8)
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.INVALID_SIGNATURE,
            anchor.pinRootAndAcceptManifest(
                root, fingerprint, duplicateKeyPayload, sign(pair, duplicateKeyPayload), 1L,
                1_800_000_000L, explicitlyApproved = true
            )
        )
        assertNull(anchor.snapshot())
    }

    @Test
    fun decodesPythonCompatibleSignedEnvelopeAndRejectsUnapprovedAdvance() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "anchor-" + UUID.randomUUID().toString().replace("-", "")
        val pair = keyPair()
        val root = pair.public.encoded
        val payload = payload(root, 7L, 1_800_000_000L)
        val signature = sign(pair, payload)
        val envelopeText = "{\"payload\":" + String(payload, StandardCharsets.UTF_8) +
            ",\"signature_base64\":\"" +
            java.util.Base64.getEncoder().encodeToString(signature) + "\"}"
        val envelope = envelopeText.toByteArray(StandardCharsets.UTF_8)
        val anchor = AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }

        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.APPROVAL_REQUIRED,
            anchor.acceptSignedEnvelope(root, sha256(root), envelope, explicitlyApproved = false)
        )
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ACCEPTED,
            anchor.acceptSignedEnvelope(root, sha256(root), envelope, explicitlyApproved = true)
        )
        assertEquals(7L, anchor.snapshot()!!.manifestVersion)
    }

    @Test
    fun refusesRootReplacementAfterInitialPin() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "anchor-" + UUID.randomUUID().toString().replace("-", "")
        val first = keyPair()
        val second = keyPair()
        val firstRoot = first.public.encoded
        val firstPayload = payload(firstRoot, 1L, 1_800_000_000L)
        val anchor = AndroidKeystoreAuthorityManifestAnchor(context, namespace) {
            1_800_000_100L
        }
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ACCEPTED,
            anchor.pinRootAndAcceptManifest(
                firstRoot, sha256(firstRoot), firstPayload, sign(first, firstPayload),
                1L, 1_800_000_000L, explicitlyApproved = true
            )
        )
        val secondRoot = second.public.encoded
        val secondPayload = payload(secondRoot, 2L, 1_800_000_001L)
        assertEquals(
            AndroidKeystoreAuthorityManifestAnchor.Result.ROOT_MISMATCH,
            anchor.pinRootAndAcceptManifest(
                secondRoot, sha256(secondRoot), secondPayload, sign(second, secondPayload),
                2L, 1_800_000_001L, explicitlyApproved = true
            )
        )
        assertEquals(1L, anchor.snapshot()!!.manifestVersion)
    }
}
