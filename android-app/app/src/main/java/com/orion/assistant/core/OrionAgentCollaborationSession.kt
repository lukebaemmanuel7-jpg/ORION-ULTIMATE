package com.orion.assistant.core

import java.util.concurrent.ConcurrentHashMap

/** A specialist can request bounded assistance from another registered specialist. */
interface OrionAgentCommunicationPort {
    fun request(
        targetAgentId: String,
        instruction: String,
        priority: OrionAgentMessagePriority = OrionAgentMessagePriority.NORMAL
    ): OrionAgentCollaborationResult
}

data class OrionAgentCollaborationResult(
    val success: Boolean,
    val content: String,
    val artifacts: List<OrionKnowledgeItem> = emptyList(),
    val errorCode: String? = null
)

/**
 * One isolated collaboration session per root task.
 *
 * Requests travel through the shared CORE message bus. The recipient executes
 * its real registered specialist adapter and returns a bounded result to the
 * requester. Route and message budgets prevent circular consultations.
 */
internal class OrionAgentCollaborationSession(
    private val originalRequest: String,
    private val specialists: Map<String, OrionSpecialistAgent>,
    private val maxMessagesPerMission: Int = 24,
    private val maxRouteLength: Int = 6,
    private val maxDispatchesPerRequest: Int = 24,
    private val maxResultCharacters: Int = 16_384
) {
    private val bus = OrionInterAgentCommunicationSystem(
        maxMessagesPerMission = maxMessagesPerMission,
        maxRouteLength = maxRouteLength,
        additionalAgentIds = specialists.keys
    )
    private val outcomes = ConcurrentHashMap<Long, OrionAgentTaskOutcome>()

    init {
        specialists.forEach { (agentId, specialist) ->
            check(bus.register(agentId) { message ->
                val nestedPort = portFor(agentId, message.missionId, message.route)
                val task = OrionAgentTask(
                    id = "collab-${message.id}",
                    agentId = agentId,
                    instruction = message.content
                )
                val outcome = runCatching {
                    specialist.execute(
                        OrionAgentTaskContext(
                            originalRequest = originalRequest,
                            task = task,
                            dependencyResults = emptyMap(),
                            communication = nestedPort
                        )
                    )
                }.getOrElse {
                    OrionAgentTaskOutcome(success = false, content = "", retryable = false)
                }
                outcomes[message.id] = outcome
            }) { "Unable to register collaboration handler for $agentId" }
        }
    }

    fun portFor(
        senderAgentId: String,
        missionId: String,
        route: List<String> = listOf(senderAgentId.trim().lowercase())
    ): OrionAgentCommunicationPort = object : OrionAgentCommunicationPort {
        override fun request(
            targetAgentId: String,
            instruction: String,
            priority: OrionAgentMessagePriority
        ): OrionAgentCollaborationResult {
            val queued = bus.send(
                senderId = senderAgentId,
                recipientId = targetAgentId,
                missionId = missionId,
                content = instruction,
                kind = OrionAgentMessageKind.REQUEST,
                priority = priority,
                route = route
            )
            if (queued.status != OrionAgentSendStatus.QUEUED || queued.messageId == null) {
                return OrionAgentCollaborationResult(
                    success = false,
                    content = "",
                    errorCode = "collaboration_${queued.status.name.lowercase()}"
                )
            }

            repeat(maxDispatchesPerRequest) {
                outcomes.remove(queued.messageId)?.let { outcome ->
                    return outcome.toCollaborationResult(maxResultCharacters)
                }
                val dispatch = bus.dispatchNext(missionId)
                if (dispatch.status == OrionAgentDispatchStatus.EMPTY) {
                    return OrionAgentCollaborationResult(
                        success = false, content = "", errorCode = "collaboration_no_response"
                    )
                }
                if (dispatch.status == OrionAgentDispatchStatus.HANDLER_FAILED) {
                    return OrionAgentCollaborationResult(
                        success = false, content = "", errorCode = "collaboration_handler_failed"
                    )
                }
            }

            outcomes.remove(queued.messageId)?.let { return it.toCollaborationResult(maxResultCharacters) }
            return OrionAgentCollaborationResult(
                success = false, content = "", errorCode = "collaboration_dispatch_limit"
            )
        }
    }

    private fun OrionAgentTaskOutcome.toCollaborationResult(limit: Int) =
        if (success && content.isNotBlank() && content.length <= limit &&
            artifacts.size <= 32 && artifacts.all {
                it.title.isNotBlank() && it.content.isNotBlank() &&
                    it.title.length <= limit && it.content.length <= limit
            }
        ) {
            OrionAgentCollaborationResult(true, content.trim(), artifacts.toList())
        } else {
            OrionAgentCollaborationResult(false, "", errorCode = "collaboration_invalid_or_failed_result")
        }
}
