package com.orion.assistant.core

/**
 * Declarative organization chart for ORION's nine technical departments and
 * independent QA group. Entries describe responsibilities only; they are not
 * model instances and do not imply that an agent is currently executable.
 */
enum class OrionAgentOrganizationLevel { DEPARTMENT_LEAD, PROJECT_LEAD, SPECIALIST }

data class OrionAgentRoleDefinition(
    val id: String,
    val displayName: String,
    val teamId: String,
    val parentAgentId: String?,
    val level: OrionAgentOrganizationLevel,
    val responsibility: String
)

data class OrionAgentTeamDefinition(
    val id: String,
    val displayName: String,
    val mission: String,
    val departmentLeadId: String,
    val independent: Boolean = false
)

object OrionAgentOrganization {
    private val teamDefinitions = listOf(
        OrionAgentTeamDefinition("core-01", "CORE-01 — Architecture & CORE",
            "Architecture, contracts, integration boundaries and CORE coherence.", "core-01"),
        OrionAgentTeamDefinition("mind-01", "MIND-01 — Intelligence & memory",
            "Conversation continuity, memory retrieval, context and knowledge quality.", "mind-01"),
        OrionAgentTeamDefinition("mission-01", "MISSION-01 — Missions & automation",
            "Task lifecycle, scheduling, queues, cancellation and recovery.", "mission-01"),
        OrionAgentTeamDefinition("sentinel-01", "SENTINEL-01 — Security & permissions",
            "Authorization, least privilege, auditability and defensive security.", "sentinel-01"),
        OrionAgentTeamDefinition("nexus-01", "NEXUS-01 — Models & adaptive intelligence",
            "Provider adapters, model routing, local/remote selection and budgets.", "nexus-01"),
        OrionAgentTeamDefinition("federation-01", "FEDERATION-01 — Federation & sync",
            "Device identity, trusted peers, pairing, synchronization and revocation.", "federation-01"),
        OrionAgentTeamDefinition("connect-01", "CONNECT-01 — API, MCP & integrations",
            "API boundaries, MCP transports, integrations and approval workflows.", "connect-01"),
        OrionAgentTeamDefinition("android-01", "ANDROID-01 — Android, APK & JARVIS UI",
            "Android application, native runtime, packaging and JARVIS interface.", "android-01"),
        OrionAgentTeamDefinition("infra-01", "INFRA-01 — Termux & infrastructure",
            "Termux runtime, process lifecycle, local services and device operations.", "infra-01"),
        OrionAgentTeamDefinition("qa-01", "QA-01 — Assurance indépendante",
            "Independent verification, regression testing and evidence-based release gates.",
            "qa-01", independent = true)
    )

    private val roleDefinitions = listOf(
        // CORE-01
        lead("core-01", "CORE-01", "core-01", "Owns architecture decisions and integration contracts."),
        project("core.contracts", "Contracts Lead", "core-01", "core-01", "Maintains stable module and API contracts."),
        project("core.integration", "Integration Lead", "core-01", "core-01", "Coordinates safe integration into the single CORE."),
        specialist("core.architecture", "Architecture Specialist", "core-01", "core.contracts", "Maps dependencies and architecture boundaries."),
        specialist("core.compatibility", "Compatibility Specialist", "core-01", "core.contracts", "Checks source, binary and platform compatibility."),
        specialist("core.integration-tests", "Integration Test Specialist", "core-01", "core.integration", "Validates cross-module behavior."),

        // MIND-01
        lead("mind-01", "MIND-01", "mind-01", "Owns intelligence and memory workstreams."),
        project("mind.memory", "Memory Lead", "mind-01", "mind-01", "Owns durable memory, retrieval and retention."),
        project("mind.context", "Context Lead", "mind-01", "mind-01", "Owns conversation state and context assembly."),
        specialist("mind.retrieval", "Retrieval Specialist", "mind-01", "mind.memory", "Improves grounded memory retrieval."),
        specialist("mind.integrity", "Memory Integrity Specialist", "mind-01", "mind.memory", "Validates persistence and integrity."),
        specialist("mind.conversation", "Conversation Specialist", "mind-01", "mind.context", "Maintains session continuity and isolation."),

        // MISSION-01
        lead("mission-01", "MISSION-01", "mission-01", "Owns task orchestration and automation lifecycle."),
        project("mission.queue", "Queue Lead", "mission-01", "mission-01", "Owns durable queues and task claiming."),
        project("mission.lifecycle", "Lifecycle Lead", "mission-01", "mission-01", "Owns cancellation, retries and recovery."),
        specialist("mission.scheduler", "Scheduler Specialist", "mission-01", "mission.queue", "Schedules bounded task execution."),
        specialist("mission.persistence", "Persistence Specialist", "mission-01", "mission.queue", "Maintains durable mission state."),
        specialist("mission.recovery", "Recovery Specialist", "mission-01", "mission.lifecycle", "Tests interruption and recovery behavior."),

        // SENTINEL-01
        lead("sentinel-01", "SENTINEL-01", "sentinel-01", "Owns security policy and authorization."),
        project("sentinel.permissions", "Permissions Lead", "sentinel-01", "sentinel-01", "Owns capability and permission policy."),
        project("sentinel.audit", "Audit Lead", "sentinel-01", "sentinel-01", "Owns audit trails and security evidence."),
        specialist("sentinel.policy", "Policy Specialist", "sentinel-01", "sentinel.permissions", "Reviews least-privilege rules."),
        specialist("sentinel.threats", "Threat Review Specialist", "sentinel-01", "sentinel.audit", "Performs defensive threat modeling."),
        specialist("sentinel.secrets", "Secrets Specialist", "sentinel-01", "sentinel.permissions", "Checks secret handling and storage."),

        // NEXUS-01
        lead("nexus-01", "NEXUS-01", "nexus-01", "Owns model providers and adaptive intelligence."),
        project("nexus.providers", "Provider Lead", "nexus-01", "nexus-01", "Owns model provider adapters and configuration."),
        project("nexus.routing", "Routing Lead", "nexus-01", "nexus-01", "Owns model selection, fallback and resource budgets."),
        specialist("nexus.local", "Local Model Specialist", "nexus-01", "nexus.providers", "Maintains local GGUF and Qwen integration."),
        specialist("nexus.remote", "Remote Provider Specialist", "nexus-01", "nexus.providers", "Maintains approved remote model adapters."),
        specialist("nexus.adaptive", "Adaptive Routing Specialist", "nexus-01", "nexus.routing", "Validates routing and resource-aware fallback."),

        // FEDERATION-01
        lead("federation-01", "FEDERATION-01", "federation-01", "Owns device federation and synchronization."),
        project("federation.identity", "Identity Lead", "federation-01", "federation-01", "Owns device identity and trusted-peer lifecycle."),
        project("federation.sync", "Synchronization Lead", "federation-01", "federation-01", "Owns durable synchronization and conflict handling."),
        specialist("federation.pairing", "Pairing Specialist", "federation-01", "federation.identity", "Validates invitation and challenge pairing."),
        specialist("federation.revocation", "Revocation Specialist", "federation-01", "federation.identity", "Validates peer revocation and cleanup."),
        specialist("federation.transport", "Sync Transport Specialist", "federation-01", "federation.sync", "Validates authenticated synchronization."),

        // CONNECT-01
        lead("connect-01", "CONNECT-01", "connect-01", "Owns APIs, MCP and external integrations."),
        project("connect.api", "API Lead", "connect-01", "connect-01", "Owns local API contracts and authentication."),
        project("connect.mcp", "MCP Lead", "connect-01", "connect-01", "Owns MCP discovery, transport and approvals."),
        specialist("connect.http", "HTTP API Specialist", "connect-01", "connect.api", "Validates API behavior and HTTP boundaries."),
        specialist("connect.transport", "MCP Transport Specialist", "connect-01", "connect.mcp", "Implements bounded MCP transport adapters."),
        specialist("connect.approvals", "Integration Approval Specialist", "connect-01", "connect.mcp", "Validates explicit capability approvals."),

        // ANDROID-01
        lead("android-01", "ANDROID-01", "android-01", "Owns Android app, APK and JARVIS interface."),
        project("android.native", "Native Runtime Lead", "android-01", "android-01", "Owns native GGUF runtime and model packaging."),
        project("android.experience", "Experience Lead", "android-01", "android-01", "Owns Android UI and interaction design."),
        specialist("android.gguf", "GGUF Runtime Specialist", "android-01", "android.native", "Validates native inference and model lifecycle."),
        specialist("android.build", "APK Build Specialist", "android-01", "android.native", "Validates Gradle, SDK, NDK and packaging."),
        specialist("android.jarvis", "JARVIS UI Specialist", "android-01", "android.experience", "Maintains the JARVIS interface and accessibility."),

        // INFRA-01
        lead("infra-01", "INFRA-01", "infra-01", "Owns Termux and runtime infrastructure."),
        project("infra.termux", "Termux Lead", "infra-01", "infra-01", "Owns Termux packaging and shell integration."),
        project("infra.runtime", "Runtime Lead", "infra-01", "infra-01", "Owns process supervision, health and local services."),
        specialist("infra.launcher", "Launcher Specialist", "infra-01", "infra.termux", "Validates install, start and stop commands."),
        specialist("infra.health", "Health Monitor Specialist", "infra-01", "infra.runtime", "Validates health checks and diagnostics."),
        specialist("infra.services", "Local Services Specialist", "infra-01", "infra.runtime", "Validates ports and local service lifecycle."),

        // QA-01 remains independent from development departments.
        lead("qa-01", "QA-01", "qa-01", "Owns independent quality gates and evidence."),
        project("qa.core", "CORE QA Lead", "qa-01", "qa-01", "Owns unit and integration verification."),
        project("qa.platform", "Platform QA Lead", "qa-01", "qa-01", "Owns Android and Termux validation."),
        specialist("qa.regression", "Regression Specialist", "qa-01", "qa.core", "Runs regression and recovery scenarios."),
        specialist("qa.security", "Security QA Specialist", "qa-01", "qa.core", "Verifies security controls independently."),
        specialist("qa.device", "Device QA Specialist", "qa-01", "qa.platform", "Validates behavior on physical devices.")
    )

    private val teamsById = teamDefinitions.associateBy { it.id }
    private val rolesById = roleDefinitions.associateBy { it.id }

    init {
        require(teamsById.size == teamDefinitions.size) { "Duplicate ORION team id." }
        require(rolesById.size == roleDefinitions.size) { "Duplicate ORION agent id." }
        require(teamDefinitions.all { team ->
            rolesById[team.departmentLeadId]?.let {
                it.level == OrionAgentOrganizationLevel.DEPARTMENT_LEAD && it.teamId == team.id
            } == true
        }) { "Every team must have exactly one declared department lead." }
        require(roleDefinitions.all { role ->
            role.id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")) &&
                role.displayName.isNotBlank() && role.displayName.length <= 96 &&
                role.responsibility.isNotBlank() && role.responsibility.length <= 240 &&
                role.teamId in teamsById &&
                (role.parentAgentId == null || rolesById[role.parentAgentId]?.teamId == role.teamId)
        }) { "Agent hierarchy contains an invalid role, unknown or cross-team parent." }
        require(teamDefinitions.all { team ->
            roleDefinitions.count {
                it.teamId == team.id && it.level == OrionAgentOrganizationLevel.DEPARTMENT_LEAD
            } == 1
        }) { "Each team must have exactly one department lead." }
        require(roleDefinitions.filter { it.level == OrionAgentOrganizationLevel.DEPARTMENT_LEAD }
            .all { it.parentAgentId == null })
        require(roleDefinitions.filter { it.level == OrionAgentOrganizationLevel.PROJECT_LEAD }
            .all { it.parentAgentId == teamsById.getValue(it.teamId).departmentLeadId })
        require(roleDefinitions.filter { it.level == OrionAgentOrganizationLevel.SPECIALIST }
            .all { it.parentAgentId != null && rolesById[it.parentAgentId]?.level == OrionAgentOrganizationLevel.PROJECT_LEAD })
    }

    fun teams(): List<OrionAgentTeamDefinition> = teamDefinitions.toList()
    fun roles(): List<OrionAgentRoleDefinition> = roleDefinitions.toList()
    fun team(teamId: String): OrionAgentTeamDefinition? = teamsById[teamId]
    fun agent(agentId: String): OrionAgentRoleDefinition? = rolesById[agentId]
    fun agentsForTeam(teamId: String): List<OrionAgentRoleDefinition> =
        roleDefinitions.filter { it.teamId == teamId }

    /** Only direct reports may receive work from a parent agent. */
    fun directReports(agentId: String): List<OrionAgentRoleDefinition> =
        roleDefinitions.filter { it.parentAgentId == agentId }

    /** Declarative presence never means a model adapter is installed or active. */
    fun isDeclared(agentId: String): Boolean = agentId in rolesById

    private fun lead(id: String, name: String, team: String, responsibility: String) =
        OrionAgentRoleDefinition(id, name, team, null, OrionAgentOrganizationLevel.DEPARTMENT_LEAD, responsibility)

    private fun project(id: String, name: String, team: String, parent: String, responsibility: String) =
        OrionAgentRoleDefinition(id, name, team, parent, OrionAgentOrganizationLevel.PROJECT_LEAD, responsibility)

    private fun specialist(id: String, name: String, team: String, parent: String, responsibility: String) =
        OrionAgentRoleDefinition(id, name, team, parent, OrionAgentOrganizationLevel.SPECIALIST, responsibility)
}
