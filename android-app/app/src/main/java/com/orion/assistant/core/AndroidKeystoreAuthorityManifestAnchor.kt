package com.orion.assistant.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android-side high-water mark for Termux authority manifests.
 *
 * Android independently verifies the P-256 root signature before advancing
 * the encrypted version/digest anchor. The Keystore key is non-exportable.
 * AtomicFile + AEAD protect integrity and interrupted writes, but this is not
 * a hardware monotonic counter: restoring an older valid encrypted snapshot
 * together with the app data can roll the high-water mark back.
 */
class AndroidKeystoreAuthorityManifestAnchor(
    context: Context,
    namespace: String = "default",
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    private val appContext = context.applicationContext
    private val federationGate = AndroidOrionFederationGate(appContext)
    private val file: AtomicFile
    private val keyAlias: String

    init {
        require(namespace.matches(Regex("[A-Za-z0-9_-]{1,40}")))
        file = AtomicFile(java.io.File(
            appContext.noBackupFilesDir, "orion-authority-anchor-$namespace.enc"
        ))
        keyAlias = "orion.authority-anchor.$namespace.aes256.v1"
    }

    enum class Result {
        ACCEPTED, ALREADY_CURRENT, APPROVAL_REQUIRED, NO_PINNED_ROOT,
        ROLLBACK_REJECTED, INVALID_SIGNATURE, ROOT_MISMATCH,
        INVALID_MANIFEST, STORAGE_FAILURE
    }

    enum class StorageStatus { NOT_PROVISIONED, VALID, INVALID }

    data class Snapshot(
        val rootFingerprintSha256: String,
        val manifestVersion: Long,
        val issuedAtEpochSeconds: Long,
        val manifestDigestSha256: String
    )

    /**
     * Decode the Termux-supplied signed envelope, canonicalize its payload locally,
     * and verify it against the Android-pinned root before advancing the anchor.
     */
    fun acceptSignedEnvelope(
        rootPublicKeyX509: ByteArray,
        expectedRootFingerprintSha256: String,
        signedEnvelope: ByteArray,
        explicitlyApproved: Boolean
    ): Result = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!explicitlyApproved) return@synchronized Result.APPROVAL_REQUIRED
        if (signedEnvelope.isEmpty() || signedEnvelope.size > MAX_ENVELOPE_BYTES) {
            return@synchronized Result.INVALID_MANIFEST
        }
        val decoded = runCatching {
            val text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(signedEnvelope)).toString()
            val envelope = JSONObject(text)
            require(envelope.keys().asSequence().toSet() == setOf("payload", "signature_base64"))
            require(canonicalJson(envelope) == text)
            val payloadObject = envelope.getJSONObject("payload")
            val payload = canonicalJson(payloadObject).toByteArray(StandardCharsets.UTF_8)
            val signatureText = envelope.getString("signature_base64")
            val signature = Base64.getDecoder().decode(signatureText)
            require(Base64.getEncoder().encodeToString(signature) == signatureText)
            val version = payloadObject.getLong("manifest_version")
            val issuedAt = payloadObject.getLong("issued_at")
            Triple(payload, signature, version to issuedAt)
        }.getOrElse { return@synchronized Result.INVALID_MANIFEST }
        return@synchronized pinRootAndAcceptManifest(
            rootPublicKeyX509, expectedRootFingerprintSha256,
            decoded.first, decoded.second, decoded.third.first, decoded.third.second,
            explicitlyApproved = true
        )
    }

    /** First-time root pinning is an explicit user-approved trust decision. */
    fun pinRootAndAcceptManifest(
        rootPublicKeyX509: ByteArray,
        expectedRootFingerprintSha256: String,
        canonicalManifestPayload: ByteArray,
        rootSignatureDer: ByteArray,
        manifestVersion: Long,
        issuedAtEpochSeconds: Long,
        explicitlyApproved: Boolean
    ): Result = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        if (!explicitlyApproved) return@synchronized Result.APPROVAL_REQUIRED
        val existingState = runCatching { readStateOrNull() }
            .getOrElse { return@synchronized Result.STORAGE_FAILURE }
        if (existingState != null) {
            val state = existingState
            val fingerprint = sha256Hex(rootPublicKeyX509)
            if (!HEX_256.matches(expectedRootFingerprintSha256) ||
                fingerprint != expectedRootFingerprintSha256 ||
                fingerprint != state.rootFingerprintSha256) {
                return@synchronized Result.ROOT_MISMATCH
            }
            return@synchronized acceptAgainstState(
                state, canonicalManifestPayload, rootSignatureDer,
                manifestVersion, issuedAtEpochSeconds
            )
        }
        if (existingKey() != null) return@synchronized Result.STORAGE_FAILURE
        val root = parseP256Root(rootPublicKeyX509) ?: return@synchronized Result.INVALID_MANIFEST
        val fingerprint = sha256Hex(root.encoded)
        if (!HEX_256.matches(expectedRootFingerprintSha256) ||
            !MessageDigest.isEqual(
                fingerprint.toByteArray(StandardCharsets.US_ASCII),
                expectedRootFingerprintSha256.toByteArray(StandardCharsets.US_ASCII)
            )) return@synchronized Result.ROOT_MISMATCH
        val verified = verifyManifest(root, canonicalManifestPayload, rootSignatureDer,
            manifestVersion, issuedAtEpochSeconds)
        if (verified == null) return@synchronized Result.INVALID_SIGNATURE
        val state = State(
            root.encoded.copyOf(), fingerprint, manifestVersion,
            issuedAtEpochSeconds, verified
        )
        return@synchronized try {
            writeState(state)
            Result.ACCEPTED
        } catch (_: Exception) {
            Result.STORAGE_FAILURE
        }
    }

    /** Accept only a newer, independently root-verified manifest under the pinned root. */
    fun acceptManifest(
        canonicalManifestPayload: ByteArray,
        rootSignatureDer: ByteArray,
        manifestVersion: Long,
        issuedAtEpochSeconds: Long
    ): Result = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        val state = try { readState() } catch (_: Exception) {
            val persistedStateExists = runCatching { hasAnyAnchorState() }.getOrDefault(true)
            return@synchronized if (persistedStateExists) Result.STORAGE_FAILURE
                else Result.NO_PINNED_ROOT
        }
        acceptAgainstState(state, canonicalManifestPayload, rootSignatureDer,
            manifestVersion, issuedAtEpochSeconds)
    }

    /** Distinguish a genuinely absent anchor from a corrupt/unreadable persisted anchor. */
    fun storageStatus(): StorageStatus = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        val pending = java.io.File(base.absolutePath + ".new")
        val baseExists = Files.exists(base.toPath(), LinkOption.NOFOLLOW_LINKS)
        val backupExists = Files.exists(backup.toPath(), LinkOption.NOFOLLOW_LINKS)
        if (Files.exists(pending.toPath(), LinkOption.NOFOLLOW_LINKS)) return@synchronized StorageStatus.INVALID
        if (!baseExists && !backupExists) {
            return@synchronized if (existingKey() == null) StorageStatus.NOT_PROVISIONED
            else StorageStatus.INVALID
        }
        if (runCatching { readState() }.isSuccess) StorageStatus.VALID else StorageStatus.INVALID
    }
    fun snapshot(): Snapshot? = synchronized(OrionFederationProcessLock.LOCK) {
        federationGate.requireOpen()
        runCatching {
            readState().let {
                Snapshot(it.rootFingerprintSha256, it.version, it.issuedAt, it.digest)
            }
        }.getOrNull()
    }

    private fun acceptAgainstState(
        state: State,
        payload: ByteArray,
        signature: ByteArray,
        version: Long,
        issuedAt: Long
    ): Result {
        val root = parseP256Root(state.rootPublicKeyX509)
            ?: return Result.STORAGE_FAILURE
        val digest = verifyManifest(root, payload, signature, version, issuedAt)
            ?: return Result.INVALID_SIGNATURE
        if (version < state.version) return Result.ROLLBACK_REJECTED
        if (version == state.version) {
            return if (digest == state.digest && issuedAt == state.issuedAt)
                Result.ALREADY_CURRENT else Result.ROLLBACK_REJECTED
        }
        if (issuedAt < state.issuedAt) return Result.ROLLBACK_REJECTED
        return try {
            writeState(state.copy(version = version, issuedAt = issuedAt, digest = digest))
            Result.ACCEPTED
        } catch (_: Exception) {
            Result.STORAGE_FAILURE
        }
    }

    private fun verifyManifest(
        root: ECPublicKey,
        payload: ByteArray,
        signature: ByteArray,
        version: Long,
        issuedAt: Long
    ): String? {
        if (payload.isEmpty() || payload.size > MAX_PAYLOAD_BYTES ||
            signature.size !in 8..MAX_SIGNATURE_BYTES ||
            version <= 0L || issuedAt <= 0L || issuedAt > nowEpochSeconds() + MAX_FUTURE_SKEW_SECONDS ||
            !payloadMetadataMatches(payload, version, issuedAt)) {
            return null
        }
        val valid = runCatching {
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(root)
                update(payload)
                verify(signature)
            }
        }.getOrDefault(false)
        return if (valid) sha256Hex(payload) else null
    }

    /**
     * Enforce the exact v2 payload contract before accepting the signed version
     * supplied by the caller. Canonical re-encoding also rejects duplicate keys.
     */
    private fun payloadMetadataMatches(payload: ByteArray, version: Long, issuedAt: Long): Boolean =
        runCatching {
            val text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(payload)).toString()
            val json = JSONObject(text)
            require(json.keys().asSequence().toSet() ==
                setOf("schema_version", "manifest_version", "issued_at", "authorities"))
            require(json.get("schema_version") is Int && json.getInt("schema_version") == 2)
            require(json.get("manifest_version").toString() == version.toString())
            require(json.get("issued_at").toString() == issuedAt.toString())
            val authorities = json.get("authorities") as? JSONArray ?: error("Liste d'autorités absente.")
            require(authorities.length() <= MAX_AUTHORITIES)
            val expected = setOf(
                "device_id", "signing_key_id", "public_key_sha256",
                "capabilities", "not_before", "expires_at"
            )
            val ids = mutableSetOf<String>()
            val keys = mutableSetOf<String>()
            for (index in 0 until authorities.length()) {
                val entry = authorities.getJSONObject(index)
                require(entry.keys().asSequence().toSet() == expected)
                val id = entry.getString("device_id")
                val keyId = entry.getString("signing_key_id")
                require(ids.add(id) && keys.add(keyId))
                require(HEX_256.matches(entry.getString("public_key_sha256")))
                val capabilities = entry.getJSONArray("capabilities")
                require(capabilities.length() in 1..MAX_CAPABILITIES)
                val seenCapabilities = mutableSetOf<String>()
                for (capabilityIndex in 0 until capabilities.length()) {
                    require(seenCapabilities.add(capabilities.getString(capabilityIndex)))
                }
                require(entry.get("not_before").toString().matches(Regex("[0-9]+")))
                require(entry.get("expires_at").toString().matches(Regex("[0-9]+")))
                require(entry.getLong("not_before") > 0L &&
                    entry.getLong("expires_at") > entry.getLong("not_before"))
            }
            canonicalJson(json) == text
        }.getOrDefault(false)

    private fun canonicalJson(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { key ->
            quoteJsonString(key) + ":" + canonicalJson(value.get(key))
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { index ->
            canonicalJson(value.get(index))
        }
        is String -> quoteJsonString(value)
        is Number -> value.toString().also {
            require(it.matches(Regex("-?(0|[1-9][0-9]*)")))
        }
        is Boolean -> value.toString()
        JSONObject.NULL -> "null"
        else -> error("Type JSON non pris en charge.")
    }

    /** Match Python json.dumps(..., ensure_ascii=False, separators=(",", ":")). */
    private fun quoteJsonString(value: String): String = buildString {
        append('"')
        value.forEach { character ->
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\t' -> append("\\t")
                '\n' -> append("\\n")
                '\u000c' -> append("\\f")
                '\r' -> append("\\r")
                else -> if (character.code < 0x20) {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else append(character)
            }
        }
        append('"')
    }

    private fun parseP256Root(encoded: ByteArray): ECPublicKey? = runCatching {
        require(encoded.isNotEmpty() && encoded.size <= MAX_ROOT_BYTES)
        (KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded)) as ECPublicKey)
            .also { require(it.params.curve.field.fieldSize == 256) }
    }.getOrNull()

    private fun hasAnyAnchorState(): Boolean {
        val base = file.baseFile
        return Files.exists(base.toPath(), LinkOption.NOFOLLOW_LINKS) ||
            Files.exists(java.io.File(base.absolutePath + ".bak").toPath(), LinkOption.NOFOLLOW_LINKS) ||
            Files.exists(java.io.File(base.absolutePath + ".new").toPath(), LinkOption.NOFOLLOW_LINKS) ||
            existingKey() != null
    }

    private fun readStateOrNull(): State? {
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        val pending = java.io.File(base.absolutePath + ".new")
        require(!Files.exists(pending.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "Écriture interrompue de l'ancre d'autorité."
        }
        if (!Files.exists(base.toPath(), LinkOption.NOFOLLOW_LINKS) &&
            !Files.exists(backup.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            require(existingKey() == null) { "Ancre d'autorité absente alors que sa clé Keystore existe." }
            return null
        }
        return readState()
    }

    private fun readState(): State {
        val base = file.baseFile
        val backup = java.io.File(base.absolutePath + ".bak")
        val pending = java.io.File(base.absolutePath + ".new")
        require(!Files.exists(pending.toPath(), LinkOption.NOFOLLOW_LINKS))
        val baseExists = Files.exists(base.toPath(), LinkOption.NOFOLLOW_LINKS)
        val backupExists = Files.exists(backup.toPath(), LinkOption.NOFOLLOW_LINKS)
        require((!baseExists || Files.isRegularFile(base.toPath(), LinkOption.NOFOLLOW_LINKS)) &&
            (!backupExists || Files.isRegularFile(backup.toPath(), LinkOption.NOFOLLOW_LINKS)))
        val encrypted = file.openRead().use { it.readBytes() }
        require(encrypted.size in (MAGIC.size + NONCE_BYTES + TAG_BYTES + 16)..MAX_FILE_BYTES)
        require(encrypted.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
        val nonce = encrypted.copyOfRange(MAGIC.size, MAGIC.size + NONCE_BYTES)
        val clear = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE,
                existingKey() ?: error("Clé Keystore de l'ancre absente."),
                GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(MAGIC)
            doFinal(encrypted.copyOfRange(MAGIC.size + NONCE_BYTES, encrypted.size))
        }
        return try { decode(clear) } finally { clear.fill(0) }
    }

    private fun writeState(state: State) {
        val clear = encode(state)
        try {
            require(clear.size <= MAX_CLEAR_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = requireNotNull(cipher.iv) { "Android Keystore did not return an AES-GCM IV." }
        require(nonce.size == NONCE_BYTES) { "Unexpected Android Keystore AES-GCM IV length." }
            cipher.updateAAD(MAGIC)
            val encrypted = MAGIC + nonce + cipher.doFinal(clear)
            val stream = file.startWrite()
            try {
                stream.write(encrypted)
                stream.fd.sync()
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        } finally {
            clear.fill(0)
        }
    }

    private fun encode(state: State): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(FORMAT_VERSION)
            out.writeSized(state.rootPublicKeyX509, MAX_ROOT_BYTES)
            out.writeText(state.rootFingerprintSha256, 64)
            out.writeLong(state.version)
            out.writeLong(state.issuedAt)
            out.writeText(state.digest, 64)
        }
    }.toByteArray()

    private fun decode(clear: ByteArray): State {
        require(clear.size in 16..MAX_CLEAR_BYTES)
        val input = DataInputStream(ByteArrayInputStream(clear))
        require(input.readInt() == FORMAT_VERSION)
        val root = input.readSized(MAX_ROOT_BYTES)
        val fingerprint = input.readText(64)
        val version = input.readLong()
        val issuedAt = input.readLong()
        val digest = input.readText(64)
        require(input.available() == 0 && root.isNotEmpty() &&
            HEX_256.matches(fingerprint) && HEX_256.matches(digest) &&
            version > 0L && issuedAt > 0L)
        val parsed = parseP256Root(root) ?: error("Racine persistée invalide.")
        require(sha256Hex(parsed.encoded) == fingerprint)
        return State(root, fingerprint, version, issuedAt, digest)
    }

    private fun DataOutputStream.writeSized(bytes: ByteArray, max: Int) {
        require(bytes.isNotEmpty() && bytes.size <= max)
        writeInt(bytes.size); write(bytes)
    }

    private fun DataInputStream.readSized(max: Int): ByteArray {
        val size = readInt()
        require(size in 1..max && size <= available())
        return ByteArray(size).also(::readFully)
    }

    private fun DataOutputStream.writeText(value: String, max: Int) =
        writeSized(value.toByteArray(StandardCharsets.US_ASCII), max)

    private fun DataInputStream.readText(max: Int): String =
        String(readSized(max), StandardCharsets.US_ASCII)

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private data class State(
        val rootPublicKeyX509: ByteArray,
        val rootFingerprintSha256: String,
        val version: Long,
        val issuedAt: Long,
        val digest: String
    )

    companion object {
        private val random = java.security.SecureRandom()
        private val MAGIC = "ORION-AUTHORITY-ANCHOR-AEAD-V1".toByteArray(StandardCharsets.US_ASCII)
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val FORMAT_VERSION = 1
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val MAX_ROOT_BYTES = 16 * 1024
        private const val MAX_PAYLOAD_BYTES = 64 * 1024
        private const val MAX_ENVELOPE_BYTES = 80 * 1024
        private const val MAX_SIGNATURE_BYTES = 80
        private const val MAX_FUTURE_SKEW_SECONDS = 300L
        private const val MAX_AUTHORITIES = 128
        private const val MAX_CAPABILITIES = 8
        private const val MAX_CLEAR_BYTES = 96 * 1024
        private val MAX_FILE_BYTES = MAX_CLEAR_BYTES + MAGIC.size + NONCE_BYTES + TAG_BYTES
        private val HEX_256 = Regex("[0-9a-f]{64}")

        private fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
