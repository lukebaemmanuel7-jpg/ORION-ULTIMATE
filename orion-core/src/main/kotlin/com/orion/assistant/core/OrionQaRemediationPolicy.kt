package com.orion.assistant.core

import java.util.UUID

/** Pure policy for a single bounded QA remediation pass. */
object OrionQaRemediationPolicy {
    fun mayRemediate(source: OrionPersistedAgentTask, review: OrionQaReview): Boolean =
        review.verdict == OrionQaVerdict.NEEDS_WORK &&
            source.status == OrionAgentTaskStatus.COMPLETED &&
            source.teamId != "qa-01" &&
            !source.agentId.startsWith("qa.") &&
            !source.id.startsWith("fix-")

    /** Stable identifier makes retries idempotent and prevents recursive correction chains. */
    fun correctionTaskId(sourceTaskId: String): String {
        require(sourceTaskId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        return "fix-" + UUID.nameUUIDFromBytes(sourceTaskId.toByteArray(Charsets.UTF_8))
            .toString().lowercase()
    }
}
