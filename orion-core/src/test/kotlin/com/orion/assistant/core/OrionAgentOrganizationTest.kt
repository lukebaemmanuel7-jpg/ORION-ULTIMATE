package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrionAgentOrganizationTest {
    @Test fun declaresNineTechnicalTeamsAndIndependentQaHierarchy() {
        val teams = OrionAgentOrganization.teams()
        val roles = OrionAgentOrganization.roles()
        assertEquals(10, teams.size)
        assertEquals(10, roles.count { it.level == OrionAgentOrganizationLevel.DEPARTMENT_LEAD })
        assertEquals(20, roles.count { it.level == OrionAgentOrganizationLevel.PROJECT_LEAD })
        assertEquals(30, roles.count { it.level == OrionAgentOrganizationLevel.SPECIALIST })
        assertTrue(teams.single { it.id == "qa-01" }.independent)
        assertTrue(OrionAgentOrganization.agentsForTeam("qa-01").all { it.teamId == "qa-01" })
        assertEquals("android-01", OrionAgentOrganization.agent("android.gguf")?.teamId)
    }

    @Test fun declarationDoesNotMeanAnAgentIsExecutable() {
        assertTrue(OrionAgentOrganization.isDeclared("core-01"))
        val registry = OrionAgentProviderRegistry()
        assertFalse(registry.isRegistered("core-01"))
    }

    @Test fun providerRegistrationMustMatchDeclaredTeamAndBeExplicit() {
        val registry = OrionAgentProviderRegistry()
        assertFalse(registry.register("core.architecture", "mind-01", "local-qwen", "qwen-0.5b") { "ok" })
        assertTrue(registry.register("core.architecture", "core-01", "local-qwen", "qwen-0.5b") { "architecture reviewed" })
        assertFalse(registry.register("core.architecture", "core-01", "local-qwen", "qwen-0.5b") { "duplicate" })
        assertTrue(registry.isRegistered("core.architecture"))
        assertEquals("local-qwen", registry.bindings().single().providerId)
        assertTrue(registry.unregister("core.architecture"))
        assertFalse(registry.isRegistered("core.architecture"))
    }

    @Test fun authorizationRequiresDeclaredMatchingTeamAndProviderBinding() {
        val registry = OrionAgentProviderRegistry()
        val policy = registry.authorization()
        val task = OrionPersistedAgentTask(
            "task-01", "core-01", "core.architecture", "Architecture audit",
            "Review the CORE", 1_800_000_000_000L
        )
        assertFalse(policy.isAllowed(task))
        assertTrue(registry.register("core.architecture", "core-01", "local-qwen", "qwen-0.5b") { "ok" })
        assertTrue(policy.isAllowed(task))
        assertFalse(policy.isAllowed(task.copy(teamId = "mind-01")))
    }

    @Test fun executorRoutesOnlyToTheRegisteredAgentProvider() {
        val registry = OrionAgentProviderRegistry()
        assertTrue(registry.register("qa.regression", "qa-01", "test-provider", "test-model") { "validated:$it" })
        assertEquals("validated:run suite", registry.executor().execute("qa.regression", "run suite"))
        assertTrue(runCatching { registry.executor().execute("qa.security", "audit") }.isFailure)
    }
}
