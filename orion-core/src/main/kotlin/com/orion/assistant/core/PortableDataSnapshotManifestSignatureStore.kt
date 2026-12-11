package com.orion.assistant.core

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.util.Base64

/**
 * Ed25519 signatures for the exact canonical snapshot-manifest bytes.
 *
 * The trusted public key is injected by the caller; it is never learned from a
 * signature sidecar. Android Keystore supplies the local private identity; peer
 * public keys are explicitly pinned by the caller. The GC invokes verify()
 * while already holding the shared root lock, so verify() deliberately performs
 * read-only checks without acquiring that non-reentrant lock again.
 */
class PortableDataSnapshotManifestSignatureStore(
    rootDirectory: Path,
    private val trustedPublicKey: PublicKey,
    private val historyTrustAnchor: PortableDataSnapshotHistoryTrustAnchor? = null,
    additionalTrustedPublicKeys: Collection<PublicKey> = emptyList()
) : PortableDataSnapshotManifestTrustVerifier {
    private val root: Path
    private val snapshotRoot: Path
    private val manifestsRoot: Path
    private val signaturesRoot: Path
    private val lock: PortableDataRootLock
    private val trustedKeysById: Map<String, PublicKey> =
        (listOf(trustedPublicKey) + additionalTrustedPublicKeys).associateBy { keyId(it) }

    override val trustDomainId: String = trustFingerprint(trustedKeysById.keys, historyTrustAnchor)

    init {
        Files.createDirectories(rootDirectory)
        root = rootDirectory.toRealPath()
        val stagingRoot = root.resolve(".orion-staging")
        snapshotRoot = root.resolve(".orion-snapshots")
        Files.createDirectories(stagingRoot)
        ensureDirectory(root, stagingRoot)
        Files.createDirectories(snapshotRoot)
        ensureDirectory(root, snapshotRoot)
        manifestsRoot = snapshotRoot.resolve("manifests")
        signaturesRoot = snapshotRoot.resolve("signatures")
        Files.createDirectories(manifestsRoot)
        ensureDirectory(snapshotRoot, manifestsRoot)
        Files.createDirectories(signaturesRoot)
        ensureDirectory(snapshotRoot, signaturesRoot)
        lock = PortableDataRootLock(root, stagingRoot)
    }

    /** Signs an existing canonical manifest. Existing sidecars are never silently replaced. */
    fun signSnapshot(snapshotId: String, privateKey: PrivateKey, publicKey: PublicKey): Boolean {
        if (!ID_PATTERN.matches(snapshotId) || keyId(publicKey) != keyId(trustedPublicKey)) return false
        return runCatching {
            lock.acquire().use {
                verifyDirectories()
                val manifestPath = manifestsRoot.resolve("$snapshotId.manifest")
                val manifestBytes = readManifest(manifestPath) ?: return@use false
                val manifest = PortableDataVersionManifestCodec.decode(manifestBytes)
                    ?: return@use false
                if (manifest.snapshotId != snapshotId) return@use false
                val signature = Signature.getInstance("Ed25519").run {
                    initSign(privateKey)
                    update(manifestBytes)
                    sign()
                }
                if (signature.size != 64) return@use false
                val selfCheck = Signature.getInstance("Ed25519").run {
                    initVerify(publicKey)
                    update(manifestBytes)
                    verify(signature)
                }
                if (!selfCheck) return@use false
                val envelope = encodeEnvelope(keyId(publicKey), signature)
                val target = signaturesRoot.resolve("$snapshotId.sig")
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    if (!safeFile(target, signaturesRoot)) return@use false
                    val existingSize = Files.size(target)
                    if (existingSize !in 1..MAX_SIGNATURE_BYTES.toLong()) return@use false
                    return@use Files.readAllBytes(target).contentEquals(envelope) &&
                        verify(snapshotId, manifestBytes)
                }
                atomicCreate(target, envelope)
            }
        }.getOrDefault(false)
    }

    /** Implements the trust verifier contract; caller must hold the shared root lock. */
    override fun verify(snapshotId: String, canonicalManifestBytes: ByteArray): Boolean {
        if (!ID_PATTERN.matches(snapshotId) ||
            PortableDataVersionManifestCodec.decode(canonicalManifestBytes)?.snapshotId != snapshotId) return false
        return runCatching {
            verifyDirectories()
            val path = signaturesRoot.resolve("$snapshotId.sig")
            if (!safeFile(path, signaturesRoot)) return false
            val size = Files.size(path)
            if (size !in 1..MAX_SIGNATURE_BYTES.toLong()) return false
            val envelope = Files.readAllBytes(path).takeIf { it.size.toLong() == size } ?: return false
            val decoded = decodeEnvelope(envelope) ?: return false
            val signingKey = trustedKeysById[decoded.keyId] ?: return false
            Signature.getInstance("Ed25519").run {
                initVerify(signingKey)
                update(canonicalManifestBytes)
                verify(decoded.signature)
            }
        }.getOrDefault(false)
    }

    /** Requires an independent monotonic anchor; signed files alone cannot detect deletion of a valid suffix. */
    override fun verifyHistory(
        snapshotIdsInGenerationOrder: List<String>,
        highestGeneration: Long
    ): Boolean {
        val anchor = historyTrustAnchor ?: return false
        if (!anchor.anchorId.matches(Regex("[a-f0-9]{64}")) || highestGeneration < 0L ||
            snapshotIdsInGenerationOrder.size > MAX_HISTORY ||
            snapshotIdsInGenerationOrder.distinct().size != snapshotIdsInGenerationOrder.size) return false
        return runCatching {
            anchor.verifySnapshotHistory(snapshotIdsInGenerationOrder.toList(), highestGeneration)
        }.getOrDefault(false)
    }

    /**
     * Advances the independent history anchor only after every manifest in the
     * supplied complete chain is canonical, correctly linked and signature-valid.
     * The root lock spans manifest reads, signature checks and anchor update.
     */
    fun recordVerifiedSnapshotHistory(
        snapshotIdsInGenerationOrder: List<String>,
        highestGeneration: Long
    ): Boolean {
        val recorder = historyTrustAnchor as? PortableDataSnapshotHistoryRecorder ?: return false
        if (snapshotIdsInGenerationOrder.size > MAX_HISTORY ||
            snapshotIdsInGenerationOrder.distinct().size != snapshotIdsInGenerationOrder.size ||
            snapshotIdsInGenerationOrder.any { !ID_PATTERN.matches(it) }) return false
        return runCatching {
            lock.acquire().use {
                verifyDirectories()
                val manifestPaths = Files.list(manifestsRoot).use { it.toList() }
                val expectedNames = snapshotIdsInGenerationOrder.map { "$it.manifest" }.toSet()
                if (manifestPaths.size != snapshotIdsInGenerationOrder.size ||
                    manifestPaths.any { path ->
                        path.fileName.toString() !in expectedNames || !safeFile(path, manifestsRoot)
                    }) return@use false
                var previous: PortableDataVersionManifest? = null
                for (snapshotId in snapshotIdsInGenerationOrder) {
                    val bytes = readManifest(manifestsRoot.resolve("$snapshotId.manifest")) ?: return@use false
                    val manifest = PortableDataVersionManifestCodec.decode(bytes) ?: return@use false
                    if (manifest.snapshotId != snapshotId || !verify(snapshotId, bytes)) return@use false
                    val prior = previous
                    if (prior == null) {
                        if (manifest.generation != 1L || manifest.parentSnapshotId != null) return@use false
                    } else {
                        if (manifest.generation != prior.generation + 1L ||
                            manifest.parentSnapshotId != prior.snapshotId) return@use false
                    }
                    previous = manifest
                }
                val actualHighest = previous?.generation ?: 0L
                if (actualHighest != highestGeneration) return@use false
                recorder.recordSnapshotHistory(snapshotIdsInGenerationOrder.toList(), highestGeneration)
            }
        }.getOrDefault(false)
    }

    /** Convenience API for callers outside a GC scan; acquires the root lock. */
    fun verifySnapshot(snapshotId: String): Boolean = runCatching {
        lock.acquire().use {
            verifyDirectories()
            val bytes = readManifest(manifestsRoot.resolve("$snapshotId.manifest")) ?: return@use false
            verify(snapshotId, bytes)
        }
    }.getOrDefault(false)

    private fun readManifest(path: Path): ByteArray? {
        if (!safeFile(path, manifestsRoot)) return null
        val size = Files.size(path)
        if (size !in 1..MAX_MANIFEST_BYTES.toLong()) return null
        return Files.readAllBytes(path).takeIf { it.size.toLong() == size }
    }

    private fun encodeEnvelope(keyId: String, signature: ByteArray): ByteArray {
        val text = buildString {
            append(HEADER).append('\n')
            append(VERSION).append('\n')
            append(keyId).append('\n')
            append(encoder.encodeToString(signature)).append('\n')
        }
        return text.toByteArray(StandardCharsets.UTF_8)
    }

    private data class DecodedSignatureEnvelope(val keyId: String, val signature: ByteArray)

    private fun decodeEnvelope(bytes: ByteArray): DecodedSignatureEnvelope? {
        if (bytes.isEmpty() || bytes.size > MAX_SIGNATURE_BYTES) return null
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        if (!text.endsWith("\n")) return null
        val lines = text.split('\n')
        if (lines.size != 5 || lines[0] != HEADER || lines[1] != VERSION ||
            !lines[2].matches(Regex("[a-f0-9]{64}")) || lines.last().isNotEmpty()) return null
        val signature = try { decoder.decode(lines[3]) } catch (_: Exception) { return null }
        if (signature.size != 64 || encoder.encodeToString(signature) != lines[3]) return null
        return DecodedSignatureEnvelope(lines[2], signature)
    }

    private fun atomicCreate(target: Path, bytes: ByteArray): Boolean {
        val temporary = Files.createTempFile(signaturesRoot, ".snapshot-signature-", ".tmp")
        return try {
            FileChannel.open(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                return false
            }
            runCatching { FileChannel.open(signaturesRoot, StandardOpenOption.READ).use { it.force(true) } }
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    private fun verifyDirectories() {
        require(safeDirectory(snapshotRoot, root) &&
            safeDirectory(snapshotRoot, manifestsRoot) &&
            safeDirectory(snapshotRoot, signaturesRoot))
    }

    private fun ensureDirectory(parent: Path, directory: Path) {
        require(!Files.isSymbolicLink(directory) &&
            Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) &&
            directory.toRealPath().startsWith(parent.toRealPath())) {
            "Snapshot signature storage directory is unsafe."
        }
    }

    private fun safeDirectory(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { path.toRealPath().startsWith(parent.toRealPath()) }.getOrDefault(false)

    private fun safeFile(path: Path, parent: Path): Boolean =
        !Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            runCatching { path.toRealPath().startsWith(parent.toRealPath()) }.getOrDefault(false)

    companion object {
        private const val HEADER = "ORION-SNAPSHOT-SIGNATURE"
        private const val VERSION = "1"
        private const val MAX_SIGNATURE_BYTES = 4096
        private const val MAX_MANIFEST_BYTES = 1_048_576
        private const val MAX_HISTORY = 10_000
        private val ID_PATTERN = Regex("[a-f0-9]{32}")
        private val encoder = Base64.getUrlEncoder().withoutPadding()
        private val decoder = Base64.getUrlDecoder()

        private fun keyId(publicKey: PublicKey): String =
            MessageDigest.getInstance("SHA-256").digest(publicKey.encoded)
                .joinToString("") { "%02x".format(it) }

        private fun trustFingerprint(
            trustedKeyIds: Set<String>,
            anchor: PortableDataSnapshotHistoryTrustAnchor?
        ): String {
            val canonical = "ORION-SNAPSHOT-TRUST\\n1\\n${trustedKeyIds.sorted().joinToString("\\n")}\\n${anchor?.anchorId ?: "NO-ANCHOR"}\\n"
            return MessageDigest.getInstance("SHA-256")
                .digest(canonical.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
