package com.orion.assistant.core

import android.content.Context
import android.os.Build
import android.security.keystore.KeyInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.security.SecureRandom
import java.util.UUID
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/**
 * Android Keystore-backed key lifecycle for portable ORION data.
 *
 * Private keys are non-exportable and never written to data/, ZIPs, logs or
 * SharedPreferences. Public Ed25519 keys may be exported by the caller and must
 * be pinned independently on every receiving device.
 *
 * Ed25519 Android Keystore support is required from API 33. AES-GCM and HMAC
 * use Android Keystore on supported API 26+ devices. No software fallback is
 * silently substituted when secure key generation is unavailable.
 */
class AndroidPortableDataKeyManager(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val keyStore: KeyStore
        get() = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    data class SigningKeyMaterial(
        val version: Int,
        val keyId: String,
        val privateKey: PrivateKey,
        val publicKey: PublicKey
    )

    data class EncryptionKeyMaterial(
        val version: Int,
        val key: SecretKey,
        val hardwareBacked: Boolean,
        val strongBoxBacked: Boolean,
        val securityLevel: String
    )

    data class KeyInventory(
        val activeSigningVersion: Int?,
        val signingVersions: List<Int>,
        val activeEncryptionVersion: Int,
        val encryptionVersions: List<Int>,
        val anchorKeyPresent: Boolean
    )

    data class KeyRotationResult(
        val previousVersion: Int,
        val activeVersion: Int,
        val keyReference: String
    )

    fun getOrCreateSigningKey(): SigningKeyMaterial {
        check(Build.VERSION.SDK_INT >= 33) {
            "Ed25519 Android Keystore nécessite Android 13 (API 33) ou supérieur."
        }
        synchronized(LOCK) {
            val store = keyStore
            val version = highestSigningVersion(store)
                ?: prefs.getInt(KEY_SIGNING_VERSION, 1).coerceIn(1, MAX_KEY_VERSION)
            return loadOrCreateSigningKey(version)
        }
    }

    /**
     * Creates a new signing identity and switches the active pointer only after
     * key-pair self-test. Older aliases are retained until explicitly revoked,
     * allowing callers to verify previously signed backups during migration.
     */
    fun rotateSigningKey(): SigningKeyMaterial {
        check(Build.VERSION.SDK_INT >= 33) {
            "Ed25519 Android Keystore nécessite Android 13 (API 33) ou supérieur."
        }
        synchronized(LOCK) {
            val oldVersion = highestSigningVersion(keyStore)
                ?: prefs.getInt(KEY_SIGNING_VERSION, 1).coerceIn(1, MAX_KEY_VERSION)
            check(oldVersion < MAX_KEY_VERSION) { "Signing-key version exhausted." }
            val next = oldVersion + 1
            val material = loadOrCreateSigningKey(next)
            val saved = prefs.edit().putInt(KEY_SIGNING_VERSION, next).commit()
            if (!saved) {
                runCatching { keyStore.deleteEntry(signingAlias(next)) }
                throw IllegalStateException("Impossible d'enregistrer la nouvelle clé active.")
            }
            return material
        }
    }

    /** Creates the snapshot signature verifier with this device's active key and local history anchor. */
    fun createSnapshotSignatureStore(rootDirectory: java.nio.file.Path): PortableDataSnapshotManifestSignatureStore {
        val signing = getOrCreateSigningKey()
        return PortableDataSnapshotManifestSignatureStore(
            rootDirectory = rootDirectory,
            trustedPublicKey = signing.publicKey,
            historyTrustAnchor = SnapshotHistoryAnchor(),
            additionalTrustedPublicKeys = trustedSigningPublicKeys()
        )
    }

    /** Bootstrap/advance anti-rollback state only after the full signed chain is verified. */
    fun recordVerifiedSnapshotHistory(
        rootDirectory: java.nio.file.Path,
        snapshotIdsInGenerationOrder: List<String>,
        highestGeneration: Long
    ): Boolean {
        val signing = getOrCreateSigningKey()
        val store = PortableDataSnapshotManifestSignatureStore(
            rootDirectory = rootDirectory,
            trustedPublicKey = signing.publicKey,
            historyTrustAnchor = SnapshotHistoryAnchor(),
            additionalTrustedPublicKeys = trustedSigningPublicKeys()
        )
        return store.recordVerifiedSnapshotHistory(snapshotIdsInGenerationOrder, highestGeneration)
    }

    /** Sign one existing snapshot manifest using the active non-exportable identity. */
    fun signSnapshot(rootDirectory: java.nio.file.Path, snapshotId: String): Boolean {
        val signing = getOrCreateSigningKey()
        return createSnapshotSignatureStore(rootDirectory).signSnapshot(
            snapshotId, signing.privateKey, signing.publicKey
        )
    }

    /** Verify a snapshot against an explicitly selected local identity version. */
    fun verifySnapshot(rootDirectory: java.nio.file.Path, snapshotId: String, trustedKeyVersion: Int): Boolean {
        val trusted = getSigningPublicKey(trustedKeyVersion) ?: return false
        return PortableDataSnapshotManifestSignatureStore(
            rootDirectory = rootDirectory,
            trustedPublicKey = trusted,
            historyTrustAnchor = SnapshotHistoryAnchor()
        ).verifySnapshot(snapshotId)
    }

    /** Export only the public half; private signing material never leaves Android Keystore. */
    fun exportSigningPublicKey(version: Int): ByteArray? =
        getSigningPublicKey(version)?.encoded?.copyOf()?.takeIf { it.size <= MAX_PUBLIC_KEY_BYTES }

    /**
     * Pin a peer Ed25519 public key only when the caller supplies its fingerprint
     * obtained through an independent trusted channel (QR verification, in-person
     * comparison, or an authenticated pairing protocol).
     */
    fun pinTrustedSigningPublicKey(encodedPublicKey: ByteArray, expectedKeyId: String): Boolean {
        if (Build.VERSION.SDK_INT < 33 || encodedPublicKey.size !in 1..MAX_PUBLIC_KEY_BYTES ||
            !expectedKeyId.matches(Regex("[a-f0-9]{64}"))) return false
        val publicKey = runCatching {
            KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(encodedPublicKey))
        }.getOrNull() ?: return false
        val canonicalEncoding = publicKey.encoded ?: return false
        if (!canonicalEncoding.contentEquals(encodedPublicKey)) return false
        val actualId = PortableDataBundleSignature.keyId(publicKey)
        if (actualId != expectedKeyId) return false
        return synchronized(LOCK) {
            runCatching {
                val current = readPinnedSigningKeys() ?: return@runCatching false
                val existing = current[actualId]
                if (existing != null) return@runCatching existing.encoded?.contentEquals(encodedPublicKey) == true
                val updated = current + (actualId to publicKey)
                writePinnedSigningKeys(updated)
            }.getOrDefault(false)
        }
    }

    fun getPinnedTrustedSigningPublicKey(keyId: String): PublicKey? {
        if (Build.VERSION.SDK_INT < 33 || !keyId.matches(Regex("[a-f0-9]{64}"))) return null
        return runCatching {
            synchronized(LOCK) { readPinnedSigningKeys()?.get(keyId) }
        }.getOrNull()
    }

    /** Removing a peer trust pin requires an explicit revocation decision. */
    fun revokePinnedTrustedSigningPublicKey(keyId: String, explicitlyApproveRevocation: Boolean): Boolean {
        if (!explicitlyApproveRevocation || !keyId.matches(Regex("[a-f0-9]{64}"))) return false
        return synchronized(LOCK) {
            runCatching {
                val current = readPinnedSigningKeys() ?: return@runCatching false
                if (keyId !in current) return@runCatching false
                writePinnedSigningKeys(current - keyId)
            }.getOrDefault(false)
        }
    }

    private fun readPinnedSigningKeys(): Map<String, PublicKey>? {
        val encoded = prefs.getString(KEY_TRUSTED_SIGNING_KEYS, null) ?: return emptyMap()
        if (encoded.length !in 1..MAX_TRUST_REGISTRY_BYTES) return null
        val lines = encoded.split('\n')
        if (lines.size < 5 || lines[0] != TRUST_REGISTRY_HEADER || lines[1] != "1" ||
            lines.last().isNotEmpty()) return null
        val count = lines[2].toIntOrNull()?.takeIf {
            it in 0..MAX_TRUSTED_SIGNING_KEYS && it.toString() == lines[2]
        } ?: return null
        if (lines.size != count + 5) return null
        val unsigned = lines.take(3 + count).joinToString("\n", postfix = "\n")
            .toByteArray(StandardCharsets.UTF_8)
        val suppliedMac = runCatching {
            Base64.getDecoder().decode(lines[3 + count])
        }.getOrNull() ?: return null
        val expectedMac = runCatching { registryMac(unsigned) }.getOrNull() ?: return null
        if (!java.security.MessageDigest.isEqual(suppliedMac, expectedMac)) return null
        val result = linkedMapOf<String, PublicKey>()
        var previous: String? = null
        for (index in 0 until count) {
            val fields = lines[3 + index].split('\t')
            if (fields.size != 2 || !fields[0].matches(Regex("[a-f0-9]{64}")) ||
                (previous != null && previous >= fields[0])) return null
            val keyBytes = runCatching { Base64.getDecoder().decode(fields[1]) }.getOrNull()
                ?: return null
            if (keyBytes.size !in 1..MAX_PUBLIC_KEY_BYTES ||
                Base64.getEncoder().encodeToString(keyBytes) != fields[1]) return null
            val key = runCatching {
                KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(keyBytes))
            }.getOrNull() ?: return null
            val canonicalKeyBytes = key.encoded ?: return null
            if (!canonicalKeyBytes.contentEquals(keyBytes) ||
                PortableDataBundleSignature.keyId(key) != fields[0]) return null
            result[fields[0]] = key
            previous = fields[0]
        }
        return result
    }

    private fun writePinnedSigningKeys(keys: Map<String, PublicKey>): Boolean {
        if (keys.size > MAX_TRUSTED_SIGNING_KEYS) return false
        val entries = ArrayList<Pair<String, ByteArray>>(keys.size)
        for ((id, key) in keys.toSortedMap()) {
            if (!id.matches(Regex("[a-f0-9]{64}")) ||
                PortableDataBundleSignature.keyId(key) != id) return false
            val bytes = key.encoded ?: return false
            if (bytes.size !in 1..MAX_PUBLIC_KEY_BYTES) return false
            entries += id to bytes
        }
        val unsigned = buildString {
            append(TRUST_REGISTRY_HEADER).append('\n').append("1").append('\n')
            append(entries.size).append('\n')
            entries.forEach { (id, bytes) ->
                append(id).append('\t').append(Base64.getEncoder().encodeToString(bytes)).append('\n')
            }
        }.toByteArray(StandardCharsets.UTF_8)
        val envelope = unsigned + Base64.getEncoder().encode(registryMac(unsigned)) +
            byteArrayOf('\n'.code.toByte())
        if (envelope.size > MAX_TRUST_REGISTRY_BYTES) return false
        return prefs.edit().putString(KEY_TRUSTED_SIGNING_KEYS, envelope.toString(StandardCharsets.UTF_8)).commit()
    }

    /** HMAC for bounded app-private federation metadata; never export the MAC key. */
    fun computeLocalMetadataMac(payload: ByteArray): ByteArray? {
        if (payload.size !in 1..MAX_TRUST_REGISTRY_BYTES) return null
        return runCatching { registryMac(payload) }.getOrNull()
    }

    fun verifyLocalMetadataMac(payload: ByteArray, suppliedMac: ByteArray): Boolean {
        if (payload.size !in 1..MAX_TRUST_REGISTRY_BYTES || suppliedMac.size != 32) return false
        val expected = computeLocalMetadataMac(payload) ?: return false
        return java.security.MessageDigest.isEqual(expected, suppliedMac)
    }

    private fun registryMac(bytes: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(getOrCreateAnchorMacKey())
            doFinal(bytes)
        }

    fun getSigningPublicKey(version: Int): PublicKey? {
        if (Build.VERSION.SDK_INT < 33 || version !in 1..MAX_KEY_VERSION) return null
        return runCatching { keyStore.getCertificate(signingAlias(version))?.publicKey }.getOrNull()
    }

    /**
     * Revocation removes a private identity only after choosing a valid next
     * active generation. A max-version key with no successor is not deleted.
     */
    fun revokeSigningKey(version: Int, explicitlyApproveRevocation: Boolean): Boolean {
        if (!explicitlyApproveRevocation || version !in 1..MAX_KEY_VERSION || Build.VERSION.SDK_INT < 33) return false
        synchronized(LOCK) {
            return runCatching {
                val store = keyStore
                val alias = signingAlias(version)
                if (!store.containsAlias(alias)) return false
                val highest = highestSigningVersion(store) ?: return false
                if (version != highest) {
                    store.deleteEntry(alias)
                    return true
                }

                val remaining = store.aliases().toList().mapNotNull { candidate ->
                    candidate.removePrefix(SIGNING_ALIAS_PREFIX)
                        .takeIf { candidate.startsWith(SIGNING_ALIAS_PREFIX) }?.toIntOrNull()
                }.filter { it in 1..MAX_KEY_VERSION && it != version }
                val nextActive = remaining.maxOrNull() ?: version.takeIf { it < MAX_KEY_VERSION }?.plus(1)
                    ?: return false

                // Prepare and persist the successor before deleting the current identity.
                if (!store.containsAlias(signingAlias(nextActive))) {
                    loadOrCreateSigningKey(nextActive)
                }
                if (!prefs.edit().putInt(KEY_SIGNING_VERSION, nextActive).commit()) return false
                store.deleteEntry(alias)
                true
            }.getOrDefault(false)
        }
    }

    val activeEncryptionVersion: Int
        get() = highestEncryptionVersion(keyStore)
            ?: prefs.getInt(KEY_ENCRYPTION_VERSION, 1).coerceIn(1, MAX_KEY_VERSION)

    fun keyInventory(): KeyInventory = synchronized(LOCK) {
        val store = keyStore
        fun versions(prefix: String): List<Int> = store.aliases().toList()
            .mapNotNull { alias ->
                alias.removePrefix(prefix).takeIf { alias.startsWith(prefix) }?.toIntOrNull()
            }.filter { it in 1..MAX_KEY_VERSION }.distinct().sorted()
        val signing = versions(SIGNING_ALIAS_PREFIX)
        val encryption = versions(ENCRYPTION_ALIAS_PREFIX)
        KeyInventory(
            activeSigningVersion = signing.maxOrNull()
                ?: prefs.getInt(KEY_SIGNING_VERSION, 1).coerceIn(1, MAX_KEY_VERSION),
            signingVersions = signing,
            activeEncryptionVersion = activeEncryptionVersion,
            encryptionVersions = encryption,
            anchorKeyPresent = store.containsAlias(ANCHOR_MAC_ALIAS)
        )
    }

    fun getOrCreateEncryptionKey(
        version: Int = activeEncryptionVersion,
        requireStrongBox: Boolean = false,
        requireHardwareBacked: Boolean = false
    ): EncryptionKeyMaterial {
        require(version in 1..MAX_KEY_VERSION)
        synchronized(LOCK) {
            val active = activeEncryptionVersion
            require(version <= active + 1) {
                "A new encryption key may only be created for the active or immediately next generation."
            }
            if (version < active) {
                val existing = getExistingEncryptionKey(version)
                    ?: throw IllegalStateException("Encryption key version $version does not exist.")
                check(!requireStrongBox || existing.strongBoxBacked) {
                    "The requested historical key is not StrongBox-backed."
                }
                check(!requireHardwareBacked || existing.hardwareBacked) {
                    "The requested historical key is not hardware-backed."
                }
                return existing
            }
            val alias = encryptionAlias(version)
            val store = keyStore
            var key = store.getKey(alias, null) as? SecretKey
            val created = key == null
            if (key == null) {
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
                val builder = KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                if (requireStrongBox) {
                    check(Build.VERSION.SDK_INT >= 28) { "StrongBox nécessite Android 9 (API 28+)." }
                    builder.setIsStrongBoxBacked(true)
                }
                generator.init(builder.build())
                key = generator.generateKey()
            }
            check(key.algorithm.equals("AES", ignoreCase = true))
            check(key.encoded == null) { "AES key unexpectedly became exportable." }
            val info = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEY_STORE)
                .getKeySpec(key, KeyInfo::class.java) as KeyInfo
            val hardwareBacked = info.isInsideSecureHardware
            val strongBoxBacked = if (Build.VERSION.SDK_INT >= 28) {
                runCatching { info.isStrongBoxBacked }.getOrDefault(false)
            } else false
            if ((requireStrongBox && !strongBoxBacked) ||
                (requireHardwareBacked && !hardwareBacked)) {
                if (created) runCatching { store.deleteEntry(alias) }
                throw IllegalStateException(
                    if (requireStrongBox) "La clé demandée StrongBox n'est pas réellement protégée par StrongBox."
                    else "La clé demandée n'est pas protégée par le matériel."
                )
            }
            val securityLevel = when {
                strongBoxBacked -> "STRONGBOX"
                hardwareBacked -> "TEE_OR_HARDWARE"
                else -> "SOFTWARE_BACKED"
            }
            return EncryptionKeyMaterial(version, key, hardwareBacked, strongBoxBacked, securityLevel)
        }
    }

    /** Load an existing decryptor without ever creating a replacement key on a miss. */
    fun getExistingEncryptionKey(version: Int): EncryptionKeyMaterial? {
        if (version !in 1..MAX_KEY_VERSION) return null
        return runCatching {
            synchronized(LOCK) {
                val key = keyStore.getKey(encryptionAlias(version), null) as? SecretKey ?: return@synchronized null
                val info = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEY_STORE)
                    .getKeySpec(key, KeyInfo::class.java) as KeyInfo
                EncryptionKeyMaterial(
                    version, key, info.isInsideSecureHardware,
                    if (Build.VERSION.SDK_INT >= 28) runCatching { info.isStrongBoxBacked }.getOrDefault(false) else false,
                    if (Build.VERSION.SDK_INT >= 28 && runCatching { info.isStrongBoxBacked }.getOrDefault(false)) {
                        "STRONGBOX"
                    } else if (info.isInsideSecureHardware) "TEE_OR_HARDWARE" else "SOFTWARE_BACKED"
                )
            }
        }.getOrNull()
    }

    /** Fresh salt for a portable, passphrase-protected archive. Never reused by the caller. */
    fun newPortableArchiveSalt(): ByteArray =
        ByteArray(PortableDataPassphraseKeyDerivation.SALT_BYTES).also(SecureRandom()::nextBytes)

    /** Portable cross-device key derivation; passphrase is not retained by ORION. */
    fun derivePortableArchiveKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = PortableDataPassphraseKeyDerivation.DEFAULT_ITERATIONS
    ): SecretKey = PortableDataPassphraseKeyDerivation.deriveAes256(passphrase, salt, iterations)

    fun rotateEncryptionKey(
        requireStrongBox: Boolean = false,
        requireHardwareBacked: Boolean = false
    ): KeyRotationResult =
        synchronized(LOCK) {
            val previous = activeEncryptionVersion
            check(previous < MAX_KEY_VERSION) { "Encryption-key version exhausted." }
            val next = previous + 1
            getOrCreateEncryptionKey(next, requireStrongBox, requireHardwareBacked)
            val committed = prefs.edit().putInt(KEY_ENCRYPTION_VERSION, next).commit()
            if (!committed) {
                runCatching { keyStore.deleteEntry(encryptionAlias(next)) }
                throw IllegalStateException("Impossible d'enregistrer la nouvelle clé AES active.")
            }
            KeyRotationResult(previous, next, "aes256gcm-v$next")
        }

    /**
     * Revocation is intentionally blocked for the active key. The caller must
     * explicitly attest that every payload encrypted with this version has been
     * re-encrypted and independently verified before removing its only decryptor.
     */
    /**
     * Revocation is coupled to a full integrity scan of the current encrypted
     * Android memory store. The repository excludes concurrent writes/deletes
     * while checking key_version references and invoking the alias deletion.
     * Portable ZIPs use independent passphrases and do not reference Keystore keys.
     */
    fun revokeEncryptionKey(
        version: Int,
        repository: AndroidEncryptedUniversalMemoryRepository,
        explicitlyApproveRevocation: Boolean
    ): Boolean {
        if (version !in 1..MAX_KEY_VERSION || !explicitlyApproveRevocation ||
            version == activeEncryptionVersion) return false
        return runCatching {
            repository.revokeKeyIfUnused(version) {
                synchronized(LOCK) {
                    if (version == activeEncryptionVersion) return@synchronized false
                    val alias = encryptionAlias(version)
                    if (!keyStore.containsAlias(alias)) return@synchronized false
                    keyStore.deleteEntry(alias)
                    true
                }
            }
        }.getOrDefault(false)
    }

    /**
     * Canonical AAD binds a payload to its bundle, key generation and exact
     * relative data/ path. It prevents ciphertext swapping between files/bundles.
     */
    fun payloadAad(bundleId: String, relativePath: String, keyVersion: Int): ByteArray {
        require(bundleId.matches(Regex("[a-f0-9]{32}"))) { "Invalid bundle identifier." }
        require(keyVersion in 1..MAX_KEY_VERSION)
        require(relativePath.isNotBlank() && relativePath.length <= 1024)
        require(relativePath.matches(Regex("[A-Za-z0-9._/-]+")))
        require(!relativePath.startsWith("/") && !relativePath.endsWith("/") &&
            !relativePath.contains("//") && !relativePath.contains("\\"))
        val segments = relativePath.split('/')
        require(segments.all { it.isNotEmpty() && it != "." && it != ".." && !it.startsWith(".") }) {
            "Non-canonical or hidden payload path."
        }
        return "ORION-PAYLOAD-AAD\n1\n$keyVersion\n$bundleId\n$relativePath\n"
            .toByteArray(StandardCharsets.UTF_8)
            .also { require(it.size <= PortableDataBundleCrypto.MAX_AAD_BYTES) }
    }

    fun encryptPayload(
        input: InputStream,
        output: OutputStream,
        bundleId: String,
        relativePath: String,
        keyVersion: Int = activeEncryptionVersion,
        maxPlaintextBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
    ): Long {
        require(keyVersion == activeEncryptionVersion) {
            "New payloads must use the current active encryption-key generation."
        }
        val material = getOrCreateEncryptionKey(keyVersion)
        return PortableDataBundleCrypto.encrypt(
            input, output, material.key, payloadAad(bundleId, relativePath, keyVersion),
            maxPlaintextBytes
        )
    }

    /**
     * The destination must be a private temporary staging stream/file. On any
     * exception (especially a failed GCM tag), the caller MUST discard all bytes
     * written to that destination and must never publish them.
     */
    fun decryptPayloadToStaging(
        input: InputStream,
        stagingOutput: OutputStream,
        bundleId: String,
        relativePath: String,
        keyVersion: Int,
        maxPlaintextBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES
    ): Long {
        val material = getExistingEncryptionKey(keyVersion)
            ?: throw IllegalStateException("No existing Android Keystore key for encryption version $keyVersion.")
        return PortableDataBundleCrypto.decrypt(
            input, stagingOutput, material.key, payloadAad(bundleId, relativePath, keyVersion),
            maxPlaintextBytes
        )
    }

    private fun trustedSigningPublicKeys(): List<PublicKey> =
        (keyInventory().signingVersions.mapNotNull(::getSigningPublicKey) +
            synchronized(LOCK) { readPinnedSigningKeys()?.values?.toList().orEmpty() })
            .distinctBy { PortableDataBundleSignature.keyId(it) }

    private fun highestEncryptionVersion(store: KeyStore): Int? =
        store.aliases().toList().mapNotNull { alias ->
            alias.removePrefix(ENCRYPTION_ALIAS_PREFIX)
                .takeIf { alias.startsWith(ENCRYPTION_ALIAS_PREFIX) }?.toIntOrNull()
        }.filter { it in 1..MAX_KEY_VERSION }.maxOrNull()

    private fun highestSigningVersion(store: KeyStore): Int? {
        val prefix = "orion.data.signing.ed25519.v"
        return store.aliases().toList().mapNotNull { alias ->
            alias.removePrefix(prefix).takeIf { alias.startsWith(prefix) }?.toIntOrNull()
        }.filter { it in 1..MAX_KEY_VERSION }.maxOrNull()
    }

    private fun loadOrCreateSigningKey(version: Int): SigningKeyMaterial {
        require(Build.VERSION.SDK_INT >= 33) {
            "Les signatures Ed25519 Android Keystore exigent Android 13 ou ultérieur; aucune clé logicielle de remplacement n'est créée."
        }
        require(version in 1..MAX_KEY_VERSION)
        val alias = signingAlias(version)
        var store = keyStore
        if (!store.containsAlias(alias)) {
            val generator = KeyPairGenerator.getInstance("Ed25519", ANDROID_KEY_STORE)
            generator.initialize(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                )
                    .setDigests(KeyProperties.DIGEST_NONE)
                    .build()
            )
            generator.generateKeyPair()
            store = keyStore
        }
        val privateKey = store.getKey(alias, null) as? PrivateKey
            ?: throw IllegalStateException("Android Keystore private signing key is unavailable.")
        val publicKey = store.getCertificate(alias)?.publicKey
            ?: throw IllegalStateException("Android Keystore public signing certificate is unavailable.")
        val challenge = "ORION-KEY-SELF-TEST:$version".toByteArray(StandardCharsets.UTF_8)
        val signature = Signature.getInstance("Ed25519").run {
            initSign(privateKey); update(challenge); sign()
        }
        val valid = Signature.getInstance("Ed25519").run {
            initVerify(publicKey); update(challenge); verify(signature)
        }
        check(valid) { "Android Keystore signing key self-test failed." }
        val keyId = PortableDataBundleSignature.keyId(publicKey)
        return SigningKeyMaterial(version, keyId, privateKey, publicKey)
    }

    /**
     * Creates a device-bound HMAC key for authenticating the local history anchor.
     * The anchor file is in noBackupFilesDir and is MAC-protected. Android Keystore
     * has no general-purpose monotonic counter API: this detects edits and ordinary
     * rollback against the current file, but cannot prove freshness after a full
     * filesystem snapshot rollback or device compromise. High-assurance anti-rollback
     * still requires an external trusted counter/service.
     */
    private fun getOrCreateAnchorMacKey(): SecretKey {
        val alias = ANCHOR_MAC_ALIAS
        val store = keyStore
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            ).setDigests(KeyProperties.DIGEST_SHA256).build()
        )
        return generator.generateKey()
    }

    inner class SnapshotHistoryAnchor : PortableDataSnapshotHistoryRecorder {
        private val anchorFile: File
            get() = File(File(app.noBackupFilesDir, "orion-trust"), "snapshot-history.v1")

        override val anchorId: String
            get() = java.security.MessageDigest.getInstance("SHA-256")
                .digest(Mac.getInstance("HmacSHA256").run {
                    init(getOrCreateAnchorMacKey())
                    doFinal("ORION-ANCHOR-ID-V1".toByteArray(StandardCharsets.UTF_8))
                }).joinToString("") { "%02x".format(it) }

        /**
         * Explicit bootstrap/update API. Existing history must be an exact prefix;
         * generations must increase. Call only after validating the new snapshot
         * chain and obtaining the user's authorization for a trust-anchor update.
         */
        override fun recordSnapshotHistory(snapshotIdsInGenerationOrder: List<String>, highestGeneration: Long): Boolean {
            if (!validHistory(snapshotIdsInGenerationOrder, highestGeneration)) return false
            return synchronized(LOCK) {
                runCatching {
                    val anchorAlreadyExists = anchorFile.exists()
                    val previous = readAnchor()
                    if (anchorAlreadyExists && previous == null) return@runCatching false
                    if (previous != null) {
                        if (highestGeneration <= previous.second) return@runCatching false
                        if (snapshotIdsInGenerationOrder.size < previous.first.size ||
                            snapshotIdsInGenerationOrder.take(previous.first.size) != previous.first) return@runCatching false
                    }
                    writeAnchor(snapshotIdsInGenerationOrder, highestGeneration)
                }.getOrDefault(false)
            }
        }

        /** Returns the authenticated local anchor state, or null if not initialized/invalid. */
        fun currentSnapshotHistory(): Pair<List<String>, Long>? = synchronized(LOCK) {
            runCatching { readAnchor() }.getOrNull()
        }

        override fun verifySnapshotHistory(
            snapshotIdsInGenerationOrder: List<String>,
            highestGeneration: Long
        ): Boolean {
            if (!validHistory(snapshotIdsInGenerationOrder, highestGeneration)) return false
            return synchronized(LOCK) {
                runCatching {
                    val stored = readAnchor() ?: return@runCatching false
                    stored.second == highestGeneration && stored.first == snapshotIdsInGenerationOrder
                }.getOrDefault(false)
            }
        }

        private fun validHistory(ids: List<String>, generation: Long): Boolean =
            generation >= 0L && ids.size <= MAX_HISTORY &&
                ids.distinct().size == ids.size &&
                ids.all { it.matches(Regex("[a-f0-9]{32}")) } &&
                ((ids.isEmpty() && generation == 0L) || (ids.isNotEmpty() && generation > 0L))

        private fun readAnchor(): Pair<List<String>, Long>? {
            val file = anchorFile
            if (!file.exists()) return null
            if (java.nio.file.Files.isSymbolicLink(file.toPath()) ||
                !file.isFile || file.length() !in 1..MAX_ANCHOR_BYTES.toLong()) return null
            val bytes = file.readBytes()
            val text = bytes.toString(StandardCharsets.UTF_8)
            val lines = text.split('\n')
            if (lines.size < 5 || lines[0] != ANCHOR_HEADER || lines[1] != "1" ||
                lines.last().isNotEmpty()) return null
            val generation = lines[2].toLongOrNull()?.takeIf { it >= 0L && it.toString() == lines[2] } ?: return null
            val count = lines[3].toIntOrNull()?.takeIf { it in 0..MAX_HISTORY } ?: return null
            if (lines.size != count + 6) return null
            val ids = lines.subList(4, 4 + count)
            if (!validHistory(ids, generation)) return null
            val macText = lines[4 + count]
            val unsigned = lines.take(4 + count).joinToString("\n", postfix = "\n")
                .toByteArray(StandardCharsets.UTF_8)
            val expected = mac(unsigned)
            val supplied = runCatching { android.util.Base64.decode(macText, android.util.Base64.NO_WRAP) }.getOrNull()
                ?: return null
            if (!java.security.MessageDigest.isEqual(expected, supplied)) return null
            return ids to generation
        }

        private fun writeAnchor(ids: List<String>, generation: Long): Boolean {
            val directory = anchorFile.parentFile ?: return false
            if (!directory.exists() && !directory.mkdirs()) return false
            if (!directory.isDirectory || java.nio.file.Files.isSymbolicLink(directory.toPath())) return false
            val noBackupRoot = app.noBackupFilesDir.canonicalFile.toPath()
            if (!directory.canonicalFile.toPath().startsWith(noBackupRoot)) return false
            if (java.nio.file.Files.isSymbolicLink(anchorFile.toPath())) return false
            val unsigned = buildString {
                append(ANCHOR_HEADER).append('\n').append("1").append('\n')
                append(generation).append('\n').append(ids.size).append('\n')
                ids.forEach { append(it).append('\n') }
            }.toByteArray(StandardCharsets.UTF_8)
            val envelope = unsigned + android.util.Base64.encode(mac(unsigned), android.util.Base64.NO_WRAP) +
                byteArrayOf('\n'.code.toByte())
            if (envelope.size > MAX_ANCHOR_BYTES) return false
            val temporary = File(directory, ".history-${UUID.randomUUID()}.tmp")
            return try {
                java.io.FileOutputStream(temporary).use { output ->
                    output.write(envelope); output.fd.sync()
                }
                val source = temporary.toPath()
                val target = anchorFile.toPath()
                try {
                    java.nio.file.Files.move(
                        source, target,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    return false
                }
                runCatching {
                    java.nio.channels.FileChannel.open(
                        directory.toPath(), java.nio.file.StandardOpenOption.READ
                    ).use { it.force(true) }
                }
                true
            } finally {
                temporary.delete()
            }
        }

        private fun mac(bytes: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run {
                init(getOrCreateAnchorMacKey()); doFinal(bytes)
            }
    }

    companion object {
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val PREFS = "orion_keystore_metadata_v1"
        private const val KEY_SIGNING_VERSION = "active_signing_version"
        private const val KEY_ENCRYPTION_VERSION = "active_encryption_version"
        private const val KEY_TRUSTED_SIGNING_KEYS = "trusted_signing_keys_v1"
        private const val TRUST_REGISTRY_HEADER = "ORION-TRUSTED-ED25519"
        private const val MAX_TRUSTED_SIGNING_KEYS = 64
        private const val MAX_PUBLIC_KEY_BYTES = 1024
        private const val MAX_TRUST_REGISTRY_BYTES = 128 * 1024
        private const val SIGNING_ALIAS_PREFIX = "orion.data.signing.ed25519.v"
        private const val ENCRYPTION_ALIAS_PREFIX = "orion.data.encryption.aes256gcm.v"
        private const val ANCHOR_MAC_ALIAS = "orion.data.anchor.hmac.v1"
        private const val ANCHOR_HEADER = "ORION-SNAPSHOT-HISTORY"
        private const val MAX_HISTORY = 10_000
        private const val MAX_ANCHOR_BYTES = 512 * 1024
        private const val MAX_KEY_VERSION = 10_000
        private val LOCK = Any()
        private fun signingAlias(version: Int) = "$SIGNING_ALIAS_PREFIX$version"
        private fun encryptionAlias(version: Int) = "$ENCRYPTION_ALIAS_PREFIX$version"
    }
}
