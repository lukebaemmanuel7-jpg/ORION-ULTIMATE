package com.orion.assistant.core

enum class ClarificationDecision { PROCEED, ASK_USER, REQUIRE_CONFIRMATION, REFUSE_AUTOMATION }

object ConversationClarificationPolicy {
    fun decide(analysis: ConversationAnalysis): ClarificationDecision = when {
        analysis.intent == ConversationIntent.UNKNOWN -> ClarificationDecision.ASK_USER
        analysis.risk == ConversationRisk.DESTRUCTIVE -> ClarificationDecision.REQUIRE_CONFIRMATION
        analysis.risk == ConversationRisk.EXTERNAL_SIDE_EFFECT -> ClarificationDecision.REQUIRE_CONFIRMATION
        analysis.requiresClarification -> ClarificationDecision.ASK_USER
        analysis.confidence < 0.4 -> ClarificationDecision.ASK_USER
        analysis.intent == ConversationIntent.ACTION_REQUEST -> ClarificationDecision.REQUIRE_CONFIRMATION
        else -> ClarificationDecision.PROCEED
    }

    fun shouldExecute(decision: ClarificationDecision, confirmed: Boolean): Boolean =
        decision == ClarificationDecision.PROCEED ||
            (decision == ClarificationDecision.REQUIRE_CONFIRMATION && confirmed)
}
