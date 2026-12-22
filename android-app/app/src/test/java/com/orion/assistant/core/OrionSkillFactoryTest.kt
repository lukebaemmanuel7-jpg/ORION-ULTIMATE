package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionSkillFactoryTest {
    @Test
    fun skillRequiresApprovalBeforeActivationAndRunsOnlyRegisteredCapabilities() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        var executions = 0
        registry.register(
            OrionCapabilityDescriptor("diagnostic.sample", "Diagnostic local")
        ) {
            executions++
            mapOf("status" to "ok")
        }
        val factory = OrionSkillFactory()
        val draft = factory.propose(
            id = "daily-check",
            version = 1,
            title = "Contrôle quotidien",
            description = "Exécuter un diagnostic local.",
            steps = listOf(OrionSkillStep("diagnostic.sample")),
            availableCapabilities = registry.available()
        )

        assertEquals(OrionSkillState.DRAFT, draft.state)
        assertFalse(factory.runIfActiveDoesNotExist("daily-check", registry))

        val active = factory.activate("daily-check", 1, approvedByUser = true)
        val result = factory.run(active.id, registry)

        assertEquals(OrionSkillState.ACTIVE, active.state)
        assertTrue(result.success)
        assertEquals(1, executions)
    }

    @Test
    fun coreRegistersSkillFactoryCapabilities() {
        val core = OrionCore(modelGateway = UnavailableOrionModelGateway)
        val ids = core.availableCapabilities().map { it.id }.toSet()

        assertTrue(ids.contains(OrionSkillFactoryCapabilities.PROPOSE_ID))
        assertTrue(ids.contains(OrionSkillFactoryCapabilities.LIST_ID))
        assertTrue(ids.contains(OrionSkillFactoryCapabilities.ACTIVATE_ID))
        assertTrue(ids.contains(OrionSkillFactoryCapabilities.DISABLE_ID))
        assertTrue(ids.contains(OrionSkillFactoryCapabilities.ROLLBACK_ID))
        assertTrue(ids.contains(OrionSkillFactoryCapabilities.RUN_ID))
    }

    @Test
    fun proposalCapabilityCreatesDraftFromInstalledSafeCapabilities() {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY
            }
        )
        registry.register(OrionCapabilityDescriptor("diagnostic.sample", "Diagnostic local")) {
            mapOf("status" to "ok")
        }
        val factory = OrionSkillFactory()
        OrionSkillFactoryCapabilities.register(registry, factory)
        val result = registry.execute(
            OrionCapabilityRequest(
                capabilityId = OrionSkillFactoryCapabilities.PROPOSE_ID,
                arguments = mapOf(
                    "id" to "daily-check",
                    "version" to "1",
                    "title" to "Contrôle quotidien",
                    "description" to "Diagnostic local.",
                    "step_count" to "1",
                    "step_0_capability" to "diagnostic.sample"
                )
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals(OrionSkillState.DRAFT, factory.list().single().state)
    }

    @Test
    fun skillRunRequiresFreshOneTimeUserConfirmation() {
        val authority = OrionActionConfirmationAuthority()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.READ_MEMORY ||
                    it == OrionCapabilityPermission.WRITE_MEMORY
            },
            confirmationVerifier = authority
        )
        var calls = 0
        registry.register(OrionCapabilityDescriptor("diagnostic.sample", "Diagnostic local")) {
            calls++
            mapOf("status" to "ok")
        }
        val factory = OrionSkillFactory()
        factory.propose(
            "approved-check",
            1,
            "Contrôle approuvé",
            "Lecture diagnostique.",
            listOf(OrionSkillStep("diagnostic.sample")),
            registry.available()
        )
        factory.activate("approved-check", 1, approvedByUser = true)
        OrionSkillFactoryCapabilities.register(registry, factory)

        val arguments = mapOf("id" to "approved-check")
        val missing = registry.execute(
            OrionCapabilityRequest(OrionSkillFactoryCapabilities.RUN_ID, arguments)
        )
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED, missing.status)
        assertEquals(0, calls)

        val token = authority.issueAfterUserApproval(
            OrionSkillFactoryCapabilities.RUN_ID,
            arguments
        )
        val approved = registry.execute(
            OrionCapabilityRequest(
                OrionSkillFactoryCapabilities.RUN_ID,
                arguments,
                confirmationToken = token
            )
        )
        val replay = registry.execute(
            OrionCapabilityRequest(
                OrionSkillFactoryCapabilities.RUN_ID,
                arguments,
                confirmationToken = token
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, approved.status)
        assertEquals("true", approved.data["success"])
        assertEquals("1", approved.data["completed_steps"])
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED, replay.status)
        assertEquals(1, calls)
    }

    @Test(expected = IllegalArgumentException::class)
    fun destructiveCapabilitiesCannotBeEmbeddedInSkills() {
        OrionSkillFactory().propose(
            id = "unsafe-skill",
            version = 1,
            title = "Action destructive",
            description = "Ne doit pas être intégrée.",
            steps = listOf(OrionSkillStep("files.delete")),
            availableCapabilities = listOf(
                OrionCapabilityDescriptor("files.delete", "Supprimer", destructive = true)
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun recursiveSkillInvocationIsRejected() {
        OrionSkillFactory().propose(
            id = "recursive",
            version = 1,
            title = "Récursion",
            description = "Ne doit pas s'appeler elle-même.",
            steps = listOf(OrionSkillStep(OrionSkillFactoryCapabilities.RUN_ID)),
            availableCapabilities = listOf(
                OrionCapabilityDescriptor(OrionSkillFactoryCapabilities.RUN_ID, "Exécuter une compétence")
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun activationWithoutExplicitApprovalIsRejected() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        registry.register(OrionCapabilityDescriptor("diagnostic.sample", "Diagnostic")) { emptyMap() }
        val factory = OrionSkillFactory()
        factory.propose(
            "daily-check", 1, "Contrôle", "Diagnostic.",
            listOf(OrionSkillStep("diagnostic.sample")),
            registry.available()
        )
        factory.activate("daily-check", 1, approvedByUser = false)
    }

    @Test
    fun rollbackCreatesNewVersionAndPreservesHistory() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        registry.register(OrionCapabilityDescriptor("diagnostic.sample", "Diagnostic")) { emptyMap() }
        val factory = OrionSkillFactory()
        factory.propose(
            "daily-check", 1, "Contrôle v1", "Première version.",
            listOf(OrionSkillStep("diagnostic.sample")),
            registry.available()
        )
        factory.activate("daily-check", 1, approvedByUser = true)
        factory.propose(
            "daily-check", 2, "Contrôle v2", "Deuxième version.",
            listOf(OrionSkillStep("diagnostic.sample")),
            registry.available()
        )
        factory.activate("daily-check", 2, approvedByUser = true)

        val restored = factory.rollback("daily-check", 1, approvedByUser = true)

        assertEquals(3, restored.version)
        assertEquals("Contrôle v1", restored.title)
        assertEquals(3, factory.list().size)
        assertTrue(factory.run("daily-check", registry).success)
    }

    private fun OrionSkillFactory.runIfActiveDoesNotExist(
        id: String,
        registry: OrionCapabilityRegistry
    ): Boolean = runCatching { run(id, registry) }.isSuccess
}
