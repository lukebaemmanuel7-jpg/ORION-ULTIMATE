package com.orion.assistant.core

/**
 * Structured, bounded draft-review loop inspired by graph-based agent workflows.
 *
 * This is an orchestration primitive, not an LLM implementation: model calls are
 * injected by the host and therefore remain behind ORION's model gateway and
 * permission boundary. The loop never interprets natural-language keywords as
 * approval and cannot run indefinitely.
 */
data class OrionReviewAssessment(
    val approved: Boolean,
    val feedback: String,
    val score: Int? = null
)

fun interface OrionDraftGenerator {
    fun generate(task: String, previousDraft: String?, feedback: String, attempt: Int): String
}

fun interface OrionDraftCritic {
    fun assess(task: String, draft: String, attempt: Int): OrionReviewAssessment
}

enum class OrionReviewStatus {
    APPROVED,
    REVISION_LIMIT_REACHED,
    GENERATION_FAILED,
    REVIEW_FAILED,
    INVALID_INPUT
}

data class OrionReviewAttempt(
    val number: Int,
    val draftCharacters: Int,
    val approved: Boolean,
    val feedback: String
)

data class OrionReviewResult(
    val status: OrionReviewStatus,
    val finalDraft: String?,
    val attempts: List<OrionReviewAttempt>,
    val errorCode: String? = null
) {
    val approved: Boolean get() = status == OrionReviewStatus.APPROVED
}

/**
 * Runs at most [maxAttempts] draft/review cycles. Each revision receives the
 * previous draft and critic feedback. The last draft is returned even when it
 * was not approved, but the status makes that distinction explicit.
 */
class OrionBoundedReviewCycle(
    private val generator: OrionDraftGenerator,
    private val critic: OrionDraftCritic,
    private val maxAttempts: Int = 3,
    private val maxTaskCharacters: Int = 8_192,
    private val maxDraftCharacters: Int = 32_768,
    private val maxFeedbackCharacters: Int = 4_096
) {
    init {
        require(maxAttempts in 1..5) { "maxAttempts must be between 1 and 5." }
        require(maxTaskCharacters > 0)
        require(maxDraftCharacters > 0)
        require(maxFeedbackCharacters > 0)
    }

    fun run(task: String): OrionReviewResult {
        if (task.isBlank() || task.length > maxTaskCharacters) {
            return OrionReviewResult(OrionReviewStatus.INVALID_INPUT, null, emptyList(), "invalid_task")
        }

        val history = mutableListOf<OrionReviewAttempt>()
        var previousDraft: String? = null
        var feedback = ""

        for (attempt in 1..maxAttempts) {
            val draft = try {
                generator.generate(task, previousDraft, feedback, attempt)
            } catch (_: Exception) {
                return OrionReviewResult(
                    OrionReviewStatus.GENERATION_FAILED,
                    previousDraft,
                    history.toList(),
                    "draft_generation_failed"
                )
            }

            if (draft.isBlank() || draft.length > maxDraftCharacters) {
                return OrionReviewResult(
                    OrionReviewStatus.GENERATION_FAILED,
                    previousDraft,
                    history.toList(),
                    "invalid_draft"
                )
            }

            val assessment = try {
                critic.assess(task, draft, attempt)
            } catch (_: Exception) {
                return OrionReviewResult(
                    OrionReviewStatus.REVIEW_FAILED,
                    draft,
                    history.toList(),
                    "draft_review_failed"
                )
            }

            val boundedFeedback = assessment.feedback.take(maxFeedbackCharacters)
            history += OrionReviewAttempt(
                number = attempt,
                draftCharacters = draft.length,
                approved = assessment.approved,
                feedback = boundedFeedback
            )
            previousDraft = draft

            if (assessment.approved) {
                return OrionReviewResult(
                    OrionReviewStatus.APPROVED,
                    draft,
                    history.toList()
                )
            }
            feedback = boundedFeedback
        }

        return OrionReviewResult(
            OrionReviewStatus.REVISION_LIMIT_REACHED,
            previousDraft,
            history.toList(),
            "revision_limit_reached"
        )
    }
}
