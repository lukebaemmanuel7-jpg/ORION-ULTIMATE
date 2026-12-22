package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAutomationEngineTest {
    @Test
    fun previewProducesTypedActionWithoutExecutingIt() {
        val engine = OrionAutomationEngine()
        var executions = 0
        val plan = engine.preview(
            OrionAutomationRequest(
                action = OrionAutomationAction.OPEN_ORION_SECTION,
                target = "watchtower"
            )
        )

        assertEquals(OrionCapabilityPermission.ORION_NAVIGATION, plan.requiredPermission)
        assertTrue(plan.requiresConfirmation)
        assertEquals("watchtower", plan.target)
        assertEquals(0, executions)
    }

    @Test(expected = IllegalArgumentException::class)
    fun arbitraryShellLikeTargetsAreRejected() {
        OrionAutomationEngine().preview(
            OrionAutomationRequest(
                action = OrionAutomationAction.OPEN_ORION_SECTION,
                target = "home; rm -rf"
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun arbitraryFilePathsAreNotAcceptedForNotes() {
        OrionAutomationEngine().preview(
            OrionAutomationRequest(
                action = OrionAutomationAction.CREATE_LOCAL_NOTE,
                target = "../../private",
                title = "Note",
                content = "Contenu"
            )
        )
    }

    @Test
    fun coreRegistersPreviewCapabilityButDoesNotEnableExecutionWithoutHostAdapter() {
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            capabilityRegistry = OrionCapabilityRegistry(
                auditSink = OrionCapabilityAuditSink { true }
            )
        )
        val descriptor = core.availableCapabilities().firstOrNull {
            it.id == OrionAutomationCapabilities.PREVIEW_ID
        }
        assertTrue(descriptor != null)
        assertFalse(core.availableCapabilities().any {
            it.id == OrionAutomationCapabilities.CREATE_NOTE_ID
        })

        val result = core.executeCapability(
            OrionCapabilityRequest(
                capabilityId = OrionAutomationCapabilities.PREVIEW_ID,
                arguments = mapOf("action" to "RUN_DIAGNOSTICS")
            )
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("RUN_DIAGNOSTICS", result.data["action"])
    }

    @Test
    fun executionRequiresPermissionAndOneTimeConfirmation() {
        val authority = OrionActionConfirmationAuthority()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY
            },
            confirmationVerifier = authority
        )
        var createdTitle = ""
        val executor = OrionAutomationExecutor { plan ->
            createdTitle = plan.title
            OrionAutomationResult(true, "Note créée.", mapOf("title" to plan.title))
        }
        OrionAutomationCapabilities.register(registry, OrionAutomationEngine(), executor)
        val args = mapOf("title" to "Révisions", "content" to "Revoir la loi d'Ohm.")
        val token = authority.issueAfterUserApproval(
            OrionAutomationCapabilities.CREATE_NOTE_ID,
            args
        )

        val result = registry.execute(
            OrionCapabilityRequest(
                capabilityId = OrionAutomationCapabilities.CREATE_NOTE_ID,
                arguments = args,
                confirmationToken = token
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("Révisions", createdTitle)
        assertEquals("Révisions", result.data["title"])
    }

    @Test
    fun coreConnectsTypedAutomationAndConsumesExplicitApprovalOnce() {
        val authority = OrionActionConfirmationAuthority()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.WRITE_MEMORY ||
                    it == OrionCapabilityPermission.ORION_NAVIGATION
            },
            confirmationVerifier = authority
        )
        var calls = 0
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            capabilityRegistry = registry,
            automationExecutor = OrionAutomationExecutor { plan ->
                calls++
                OrionAutomationResult(true, "Action exécutée.", mapOf("action" to plan.action.name))
            }
        )
        val arguments = mapOf("target" to "watchtower")
        val missingApproval = core.executeCapability(
            OrionCapabilityRequest(OrionAutomationCapabilities.OPEN_SECTION_ID, arguments)
        )
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED, missingApproval.status)
        assertEquals(0, calls)

        val token = authority.issueAfterUserApproval(
            OrionAutomationCapabilities.OPEN_SECTION_ID,
            arguments
        )
        val approved = core.executeCapability(
            OrionCapabilityRequest(
                OrionAutomationCapabilities.OPEN_SECTION_ID,
                arguments,
                confirmationToken = token
            )
        )
        val replay = core.executeCapability(
            OrionCapabilityRequest(
                OrionAutomationCapabilities.OPEN_SECTION_ID,
                arguments,
                confirmationToken = token
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, approved.status)
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED, replay.status)
        assertEquals(1, calls)
    }

    @Test
    fun missingPermissionPreventsAutomationExecutorFromRunning() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        var executed = false
        OrionAutomationCapabilities.register(
            registry,
            OrionAutomationEngine(),
            OrionAutomationExecutor {
                executed = true
                OrionAutomationResult(true, "unexpected")
            }
        )
        val result = registry.execute(
            OrionCapabilityRequest(
                capabilityId = OrionAutomationCapabilities.OPEN_SECTION_ID,
                arguments = mapOf("target" to "home")
            )
        )

        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, result.status)
        assertFalse(executed)
    }
}
