package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionSkillFactoryTest {
    @Test
    fun skillRequiresApprovalBeforeActivationAndRunsOnlyRegisteredCapabilities() {
        val registry = OrionCapabilityRegistry()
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
        val registry = OrionCapabilityRegistry()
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
        val registry = OrionCapabilityRegistry()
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
