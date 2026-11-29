package com.orion.assistant.core

import java.io.InputStream
import java.security.PublicKey
import java.util.concurrent.CancellationException

/**
 * One payload as exposed by a ZIP reader. The metadata must come from the same
 * archive entry as the stream; adapters must not reopen by an untrusted path.
 */
data class PortableDataImportEntry(
    val metadata: PortableDataArchiveEntryMetadata,
    val openStream: () -> InputStream
)

enum class PortableDataConflictPolicy {
    /** Safest default: refuse the whole import if any destination already exists. */
    REJECT_EXISTING,
    /** Preserve existing files and publish only new paths. */
    KEEP_EXISTING,
    /** Replace existing paths only when the caller explicitly selects this mode. */
    REPLACE_EXISTING
}

interface PortableDataStagingSession {
    /**
     * Writes one stream into an isolated staging area and returns a reader for
     * those staged bytes. Implementations MUST enforce maxBytes while copying,
     * close the input, and never publish to the live data tree here.
     */
    fun stage(path: String, input: InputStream, maxBytes: Long): PortableDataPayload

    /**
     * Atomically publishes the staged set according to conflictPolicy.
     * REJECT_EXISTING must check all conflicts before publishing any file.
     * A failed commit must leave the live tree unchanged.
     */
    fun commit(conflictPolicy: PortableDataConflictPolicy): Int

    /** Discards all staged bytes; must be safe after any failed operation. */
    fun rollback()
}

fun interface PortableDataStagingStore {
    fun begin(bundleId: String): PortableDataStagingSession
}

sealed interface PortableDataImportResult {
    data class Imported(
        val bundleId: String,
        val filesPublished: Int,
        val bytesVerified: Long,
        val conflictPolicy: PortableDataConflictPolicy
    ) : PortableDataImportResult

    data class Rejected(
        val reason: Reason,
        val entryName: String? = null
    ) : PortableDataImportResult

    enum class Reason {
        INVALID_MANIFEST, SIGNATURE_REQUIRED_OR_UNTRUSTED, ARCHIVE_POLICY_REJECTED, STAGING_FAILED,
        PAYLOAD_VERIFICATION_FAILED, COMMIT_FAILED
    }
}

/**
 * Coordinates a fail-closed import. It never extracts archive paths itself:
 * a platform adapter supplies metadata and streams, while the store owns
 * isolated staging and atomic publication (Android SAF/private storage later).
 */
object PortableDataImportCoordinator {
    fun import(
        manifest: PortableDataBundleManifest,
        entries: List<PortableDataImportEntry>,
        store: PortableDataStagingStore,
        conflictPolicy: PortableDataConflictPolicy = PortableDataConflictPolicy.REJECT_EXISTING,
        signatureEnvelope: ByteArray? = null,
        trustedPublicKey: PublicKey? = null,
        allowUnsignedLegacy: Boolean = false
    ): PortableDataImportResult {
        val manifestBytes = runCatching {
            PortableDataBundleManifestCodec.encode(manifest)
        }.getOrNull() ?: return PortableDataImportResult.Rejected(
            PortableDataImportResult.Reason.INVALID_MANIFEST
        )
        // Freeze caller-owned mutable collections before any callbacks or I/O.
        // The exact decoded manifest is the canonical snapshot authenticated below.
        val canonicalManifest = PortableDataBundleManifestCodec.decode(manifestBytes)
            ?: return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.INVALID_MANIFEST
            )
        val archiveEntries = try {
            entries.map { entry -> entry.copy(metadata = entry.metadata.copy()) }
        } catch (_: Exception) {
            return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED
            )
        }
        val signatureSnapshot = signatureEnvelope?.copyOf()
        val hasSignature = signatureSnapshot != null
        val hasTrustedKey = trustedPublicKey != null
        val trusted = when {
            hasSignature && hasTrustedKey -> PortableDataBundleSignature.verify(
                manifestBytes, signatureSnapshot!!, trustedPublicKey!!
            )
            !hasSignature && !hasTrustedKey -> allowUnsignedLegacy
            else -> false
        }
        if (!trusted) return PortableDataImportResult.Rejected(
            PortableDataImportResult.Reason.SIGNATURE_REQUIRED_OR_UNTRUSTED
        )

        when (val preflight = PortableDataArchivePolicy.validate(
            canonicalManifest, archiveEntries.map { it.metadata }
        )) {
            is PortableDataArchivePolicyResult.Rejected ->
                return PortableDataImportResult.Rejected(
                    PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED,
                    preflight.entryName
                )
            is PortableDataArchivePolicyResult.Accepted -> Unit
        }

        val session = try {
            store.begin(canonicalManifest.bundleId)
        } catch (cancelled: CancellationException) {
            // Never turn caller cancellation into an ordinary import rejection.
            throw cancelled
        } catch (_: Exception) {
            return PortableDataImportResult.Rejected(
                PortableDataImportResult.Reason.STAGING_FAILED
            )
        }

        var committed = false
        try {
            val staged = ArrayList<PortableDataArchiveEntry>(archiveEntries.size)
            for (entry in archiveEntries) {
                val parsed = PortableDataPathPolicy.parse(entry.metadata.name)
                    ?: return rollbackAndReject(
                        session, PortableDataImportResult.Reason.ARCHIVE_POLICY_REJECTED,
                        entry.metadata.name
                    )
                val payload = try {
                    session.stage(
                        parsed.normalizedPath,
                        entry.openStream(),
                        parsed.area.maxEntryBytes
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return rollbackAndReject(
                        session, PortableDataImportResult.Reason.STAGING_FAILED,
                        entry.metadata.name
                    )
                }
                staged += PortableDataArchiveEntry(entry.metadata.name, payload)
            }

            when (val verification = PortableDataBundleVerifier.verify(canonicalManifest, staged)) {
                is PortableDataVerificationResult.Rejected ->
                    return rollbackAndReject(
                        session, PortableDataImportResult.Reason.PAYLOAD_VERIFICATION_FAILED,
                        verification.path
                    )
                is PortableDataVerificationResult.Verified -> {
                    try {
                        val publishedCount = session.commit(conflictPolicy)
                        committed = true
                        return PortableDataImportResult.Imported(
                            verification.bundleId,
                            publishedCount,
                            verification.totalBytesVerified,
                            conflictPolicy
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return rollbackAndReject(
                            session, PortableDataImportResult.Reason.COMMIT_FAILED
                        )
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return rollbackAndReject(session, PortableDataImportResult.Reason.STAGING_FAILED)
        } finally {
            if (!committed) runCatching { session.rollback() }
        }
    }

    private fun rollbackAndReject(
        session: PortableDataStagingSession,
        reason: PortableDataImportResult.Reason,
        path: String? = null
    ): PortableDataImportResult.Rejected {
        return PortableDataImportResult.Rejected(reason, path)
    }
}
