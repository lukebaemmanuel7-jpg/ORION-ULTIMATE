package com.orion.assistant.core

/** Adapter boundary for a configured model provider; credentials stay in the host layer. */
fun interface OrionAgentModelProvider {
    fun generate(prompt: String): String
}

data class OrionAgentProviderBinding(
    val agentId: String,
    val teamId: String,
    val providerId: String,
    val modelId: String
)

/** An agent is executable only after an explicit provider binding is installed. */
class OrionAgentProviderRegistry {
    private data class Registration(
        val binding: OrionAgentProviderBinding,
        val provider: OrionAgentModelProvider
    )
    private val registrations = linkedMapOf<String, Registration>()

    @Synchronized
    fun register(agentId: String, teamId: String, providerId: String, modelId: String,
        provider: OrionAgentModelProvider): Boolean {
        val role = OrionAgentOrganization.agent(agentId) ?: return false
        if (role.teamId != teamId || !providerId.matches(IDENTIFIER) ||
            !modelId.matches(IDENTIFIER) || agentId in registrations) return false
        registrations[agentId] = Registration(
            OrionAgentProviderBinding(agentId, teamId, providerId, modelId), provider)
        return true
    }

    @Synchronized fun unregister(agentId: String): Boolean = registrations.remove(agentId) != null
    @Synchronized fun isRegistered(agentId: String): Boolean = agentId in registrations
    @Synchronized fun bindings(): List<OrionAgentProviderBinding> = registrations.values.map { it.binding }

    fun executor(): OrionAgentExecutor = OrionAgentExecutor { agentId, prompt ->
        val provider = synchronized(this) { registrations[agentId]?.provider }
            ?: throw IllegalStateException("agent_provider_not_registered")
        provider.generate(prompt)
    }

    fun authorization(
        additionalPolicy: (OrionPersistedAgentTask) -> Boolean = { true }
    ): OrionAgentAuthorization = OrionAgentAuthorization { task ->
        val role = OrionAgentOrganization.agent(task.agentId)
        val team = OrionAgentOrganization.team(task.teamId)
        val registered = synchronized(this) { registrations.containsKey(task.agentId) }
        role != null && team != null && role.teamId == task.teamId &&
            registered && runCatching { additionalPolicy(task) }.getOrDefault(false)
    }

    private companion object {
        val IDENTIFIER = Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}")
    }
}
