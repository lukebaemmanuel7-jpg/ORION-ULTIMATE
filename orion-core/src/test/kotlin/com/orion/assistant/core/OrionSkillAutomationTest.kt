package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OrionSkillAutomationTest {
    private fun skill(
        id: String = "status.device",
        trigger: String = "état appareil",
        risk: OrionSkillRisk = OrionSkillRisk.READ_ONLY,
        capability: OrionSkillCapability = OrionSkillCapability.DEVICE_STATUS
    ) = OrionSkillDefinition(id, 1, id, "Test skill", setOf(trigger), capability, risk)

    @Test fun mutatingCapabilityCannotDeclareReadOnlyRisk() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            OrionSkillDefinition(
                "memory.save", 1, "Save", "Save memory", setOf("save"),
                OrionSkillCapability.MEMORY_SAVE_EXPLICIT, OrionSkillRisk.READ_ONLY
            )
        }
    }

    @Test fun exactTriggerMatchesAndUnknownDoesNotGuess() {
        val registry = OrionSkillRegistry(listOf(skill()))
        assertIs<OrionSkillMatch.Unique>(registry.match("état appareil"))
        assertEquals(OrionSkillMatch.None, registry.match("quelque chose de proche"))
    }

    @Test fun duplicateTriggersAreAmbiguous() {
        val registry = OrionSkillRegistry(listOf(
            skill(id = "status.device"),
            skill(id = "status.model", capability = OrionSkillCapability.MODEL_STATUS)
        ))
        assertIs<OrionSkillMatch.Ambiguous>(registry.match("état appareil"))
    }

    @Test fun readOnlySkillRunsImmediatelyWithPermission() {
        var calls = 0
        val coordinator = OrionSkillExecutionCoordinator(
            OrionSkillRegistry(listOf(skill())),
            OrionSkillExecutor { _, _ -> calls++; OrionSkillExecution.Success("ok") },
            OrionSkillPermission { true }
        )
        val result = coordinator.request(OrionSkillInvocation("status.device"))
        assertIs<OrionSkillRequestResult.Completed>(result)
        assertEquals(1, calls)
    }

    @Test fun localChangeRequiresConfirmationAndExecutesOnlyAfterYes() {
        var calls = 0
        val coordinator = OrionSkillExecutionCoordinator(
            OrionSkillRegistry(listOf(skill(
                id = "reminder.create",
                trigger = "créer un rappel",
                risk = OrionSkillRisk.LOCAL_CHANGE,
                capability = OrionSkillCapability.REMINDER_CREATE
            ))),
            OrionSkillExecutor { _, _ -> calls++; OrionSkillExecution.Success("created") },
            OrionSkillPermission { true }
        )
        val pending = assertIs<OrionSkillRequestResult.NeedsConfirmation>(
            coordinator.request(OrionSkillInvocation("reminder.create"))
        )
        assertEquals(0, calls)
        assertIs<OrionSkillRequestResult.Rejected>(coordinator.resolveConfirmation("peut-être"))
        assertTrue(coordinator.hasPendingConfirmation())
        assertEquals(0, calls)
        assertIs<OrionSkillRequestResult.Completed>(coordinator.resolveConfirmation("je confirme"))
        assertFalse(coordinator.hasPendingConfirmation())
        assertEquals(1, calls)
        assertTrue(pending.description.isNotBlank())
    }

    @Test fun permissionIsCheckedBeforeAndAfterConfirmation() {
        var granted = true
        var calls = 0
        val coordinator = OrionSkillExecutionCoordinator(
            OrionSkillRegistry(listOf(skill(
                id = "reminder.create",
                trigger = "créer un rappel",
                risk = OrionSkillRisk.LOCAL_CHANGE,
                capability = OrionSkillCapability.REMINDER_CREATE
            ))),
            OrionSkillExecutor { _, _ -> calls++; OrionSkillExecution.Success("ok") },
            OrionSkillPermission { granted }
        )
        coordinator.request(OrionSkillInvocation("reminder.create"))
        granted = false
        assertIs<OrionSkillRequestResult.Rejected>(coordinator.resolveConfirmation("oui"))
        assertEquals(0, calls)
    }

    @Test fun permissionAdapterFailureFailsClosed() {
        var calls = 0
        val coordinator = OrionSkillExecutionCoordinator(
            OrionSkillRegistry(listOf(skill())),
            OrionSkillExecutor { _, _ -> calls++; OrionSkillExecution.Success("unexpected") },
            OrionSkillPermission { throw IllegalStateException("permission adapter failed") }
        )
        val result = coordinator.request(OrionSkillInvocation("status.device"))
        assertEquals(0, calls)
        assertEquals("PERMISSION_REQUIRED", assertIs<OrionSkillRequestResult.Rejected>(result).reason)
    }

    @Test fun duplicateRequestIdCannotExecuteTwice() {
        var calls = 0
        val coordinator = OrionSkillExecutionCoordinator(
            OrionSkillRegistry(listOf(skill())),
            OrionSkillExecutor { _, _ -> calls++; OrionSkillExecution.Success("ok") },
            OrionSkillPermission { true }
        )
        val invocation = OrionSkillInvocation("status.device", requestId = "request-0001")
        coordinator.request(invocation)
        assertIs<OrionSkillRequestResult.Rejected>(coordinator.request(invocation))
        assertEquals(1, calls)
    }

    @Test fun automaticRoutineRejectsMutatingSkills() {
        val mutating = skill(
            id = "reminder.create",
            trigger = "créer un rappel",
            risk = OrionSkillRisk.LOCAL_CHANGE,
            capability = OrionSkillCapability.REMINDER_CREATE
        )
        val rule = OrionAutomationRule("routine-1", mutating.id, true, 60, 1_000)
        assertTrue(OrionAutomationPolicy.validate(rule, mutating, 100_000).isNotEmpty())
        assertFalse(OrionAutomationPolicy.isDue(rule, mutating, 100_000))
    }

    @Test fun readOnlyRoutineBecomesDueAtBoundedInterval() {
        val readOnly = skill()
        val rule = OrionAutomationRule("routine-1", readOnly.id, true, 15, 1_000)
        assertFalse(OrionAutomationPolicy.isDue(rule, readOnly, 1_000 + 14 * 60_000))
        assertTrue(OrionAutomationPolicy.isDue(rule, readOnly, 1_000 + 15 * 60_000))
    }
    @Test fun skillArgumentCollectorGathersReminderParametersInOrder() {
        val collector = OrionSkillArgumentCollector()
        assertEquals("title", assertIs<OrionSkillArgumentProgress.NeedInput>(collector.begin("reminder.create")).field)
        assertEquals("delay_minutes", assertIs<OrionSkillArgumentProgress.NeedInput>(collector.accept("Réviser les cours")).field)
        val ready = assertIs<OrionSkillArgumentProgress.Ready>(collector.accept("45"))
        assertEquals("Réviser les cours", ready.arguments["title"])
        assertEquals("45", ready.arguments["delay_minutes"])
        assertFalse(collector.hasPending())
    }

    @Test fun skillArgumentCollectorRejectsInvalidValuesAndAllowsRetry() {
        val collector = OrionSkillArgumentCollector()
        collector.begin("reminder.create")
        collector.accept("Rappel")
        assertIs<OrionSkillArgumentProgress.NeedInput>(collector.accept("demain"))
        val ready = assertIs<OrionSkillArgumentProgress.Ready>(collector.accept("1440"))
        assertEquals("1440", ready.arguments["delay_minutes"])
    }

    @Test fun skillArgumentCollectorSupportsExplicitCancellationAndTimeout() {
        var now = 10_000L
        val collector = OrionSkillArgumentCollector(nowMillis = { now }, timeoutMillis = 1_000L)
        collector.begin("web.search")
        assertEquals(OrionSkillArgumentProgress.Cancelled, collector.accept("annule"))
        collector.begin("web.search")
        now += 1_001L
        assertEquals(OrionSkillArgumentProgress.Expired, collector.accept("télécommunications"))
    }

    @Test fun skillArgumentCollectorValidatesExactPackageAndMemoryContent() {
        val collector = OrionSkillArgumentCollector()
        collector.begin("app.open")
        assertIs<OrionSkillArgumentProgress.NeedInput>(collector.accept("application inconnue"))
        val ready = assertIs<OrionSkillArgumentProgress.Ready>(collector.accept("com.example.reader"))
        assertEquals("com.example.reader", ready.arguments["package_name"])
        collector.begin("memory.save_explicit")
        collector.accept("Projet ORION")
        val saved = assertIs<OrionSkillArgumentProgress.Ready>(collector.accept("Conserver la mémoire portable."))
        assertEquals("Conserver la mémoire portable.", saved.arguments["content"])
    }
}
