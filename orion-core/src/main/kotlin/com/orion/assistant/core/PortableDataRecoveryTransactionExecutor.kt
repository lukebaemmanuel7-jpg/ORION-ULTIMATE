package com.orion.assistant.core

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

data class PortableDataRecoveryPublication(
    val targetPath: String, val stagedPath: Path, val expectedSizeBytes: Long,
    val expectedSha256: String, val sourceId: String
)

sealed interface PortableDataRecoveryPublishResult {
    data class Published(val filesPublished: Int) : PortableDataRecoveryPublishResult
    data class Conflict(val targetPath: String) : PortableDataRecoveryPublishResult
    data class Failed(val reasonCode: String) : PortableDataRecoveryPublishResult
}

/** Implementations must compare live targets and commit through the journaled store under its root lock. */
fun interface PortableDataRecoveryPublisher {
    fun publishAtomically(publications: List<PortableDataRecoveryPublication>): PortableDataRecoveryPublishResult
}

enum class PortableDataRecoveryExecutionStatus {
    PUBLISHED, NOTHING_TO_REPAIR, INVALID_PLAN, STAGED_CONTENT_CHANGED,
    PUBLICATION_CONFLICT, PUBLICATION_FAILED
}

data class PortableDataRecoveryExecutionReport(
    val status: PortableDataRecoveryExecutionStatus, val filesPublished: Int,
    val bytesRevalidated: Long, val reasonCode: String
)

/**
 * Final recovery gate. Re-reads every staged file immediately before handing it
 * to a conditional publisher. It never performs an unsafe blind REPLACE_EXISTING.
 */
class PortableDataRecoveryTransactionExecutor(private val publisher: PortableDataRecoveryPublisher) {
    fun execute(plans: List<PortableDataRecoveryPlan>, batch: PortableDataRecoveryPreparedBatch): PortableDataRecoveryExecutionReport {
        val restorePlans = plans.filter { it.decision == PortableDataRecoveryDecision.RESTORE_FROM_VERIFIED_COPY }.sortedBy { it.targetPath }
        if (plans.any { it.decision == PortableDataRecoveryDecision.MANUAL_REVIEW_REQUIRED ||
                it.decision == PortableDataRecoveryDecision.NO_VERIFIED_COPY_AVAILABLE })
            return report(PortableDataRecoveryExecutionStatus.INVALID_PLAN, "PLAN_HAS_UNRESOLVED_TARGETS")
        if (restorePlans.isEmpty()) return report(PortableDataRecoveryExecutionStatus.NOTHING_TO_REPAIR, "NO_RESTORE_ACTIONS")
        val files = batch.stagedFiles
        if (restorePlans.size != files.size || restorePlans.map { it.targetPath }.distinct().size != restorePlans.size ||
            files.map { it.targetPath }.distinct().size != files.size)
            return report(PortableDataRecoveryExecutionStatus.INVALID_PLAN, "PLAN_BATCH_MISMATCH")
        val byTarget = files.associateBy { it.targetPath }
        val publications = mutableListOf<PortableDataRecoveryPublication>()
        var totalBytes = 0L
        for (plan in restorePlans) {
            val staged = byTarget[plan.targetPath] ?: return report(PortableDataRecoveryExecutionStatus.INVALID_PLAN, "STAGED_TARGET_MISSING")
            if (plan.selectedSourceId != staged.sourceId || plan.expectedSizeBytes != staged.sizeBytes ||
                plan.expectedSha256 != staged.sha256 || !plan.targetPath.startsWith("data/") ||
                PortableDataPathPolicy.parse(plan.targetPath.removePrefix("data/"))?.normalizedPath != plan.targetPath)
                return report(PortableDataRecoveryExecutionStatus.INVALID_PLAN, "PLAN_STAGE_METADATA_MISMATCH")
            val path = staged.stagedPath
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path) ||
                Files.size(path) != staged.sizeBytes || sha256(path) != staged.sha256)
                return report(PortableDataRecoveryExecutionStatus.STAGED_CONTENT_CHANGED, "STAGED_BYTES_CHANGED")
            if (Long.MAX_VALUE - totalBytes < staged.sizeBytes)
                return report(PortableDataRecoveryExecutionStatus.INVALID_PLAN, "BYTE_COUNT_OVERFLOW")
            totalBytes += staged.sizeBytes
            publications += PortableDataRecoveryPublication(staged.targetPath, path, staged.sizeBytes, staged.sha256, staged.sourceId)
        }
        val result = try { publisher.publishAtomically(publications.toList()) }
        catch (_: Exception) { PortableDataRecoveryPublishResult.Failed("PUBLISHER_EXCEPTION") }
        return when (result) {
            is PortableDataRecoveryPublishResult.Published ->
                if (result.filesPublished != publications.size) report(PortableDataRecoveryExecutionStatus.PUBLICATION_FAILED, "PUBLISHER_COUNT_MISMATCH")
                else PortableDataRecoveryExecutionReport(PortableDataRecoveryExecutionStatus.PUBLISHED, result.filesPublished, totalBytes, "VERIFIED_BATCH_PUBLISHED")
            is PortableDataRecoveryPublishResult.Conflict ->
                report(PortableDataRecoveryExecutionStatus.PUBLICATION_CONFLICT, "LIVE_TARGET_CHANGED:" + result.targetPath)
            is PortableDataRecoveryPublishResult.Failed ->
                report(PortableDataRecoveryExecutionStatus.PUBLICATION_FAILED, result.reasonCode)
        }
    }
    private fun sha256(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) { val read = input.read(buffer); if (read < 0) break; if (read > 0) digest.update(buffer, 0, read) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun report(status: PortableDataRecoveryExecutionStatus, reason: String) =
        PortableDataRecoveryExecutionReport(status, 0, 0L, reason)
}
