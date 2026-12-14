package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCapabilityRegistryTest {
    @Test fun capabilityIsUnavailableUntilRegistered() {
        val registry = OrionCapabilityRegistry()
        assertEquals(OrionCapabilityStatus.NOT_FOUND, registry.execute(OrionCapabilityRequest("files.read")).status)
    }

    @Test fun requiredPermissionsAreCheckedAtExecutionTime() {
        var allowRead = false
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.READ_FILES && allowRead
            }
        )
        assertTrue(registry.register(OrionCapabilityDescriptor(
            id = "files.read", title = "Lire un fichier",
            requiredPermissions = setOf(OrionCapabilityPermission.READ_FILES)
        )) { mapOf("result" to "ok") })
        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, registry.execute(OrionCapabilityRequest("files.read")).status)
        allowRead = true
        assertEquals(OrionCapabilityStatus.SUCCESS, registry.execute(OrionCapabilityRequest("files.read")).status)
    }

    @Test fun destructiveActionRequiresActionBoundOneTimeApproval() {
        val authority = OrionActionConfirmationAuthority()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            confirmationVerifier = authority
        )
        var executed = false
        registry.register(OrionCapabilityDescriptor("device.reset", "Réinitialiser", destructive = true)) {
            executed = true
            emptyMap()
        }
        val args = mapOf("target" to "phone")
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(OrionCapabilityRequest("device.reset", args, confirmed = true)).status)
        assertFalse(executed)
        val token = authority.issueAfterUserApproval("device.reset", args)
        assertEquals(OrionCapabilityStatus.SUCCESS,
            registry.execute(OrionCapabilityRequest("device.reset", args, confirmationToken = token)).status)
        assertTrue(executed)
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(OrionCapabilityRequest("device.reset", args, confirmationToken = token)).status)
    }

    @Test fun confirmationCannotBeReusedForChangedArguments() {
        val authority = OrionActionConfirmationAuthority()
        val registry = OrionCapabilityRegistry(confirmationVerifier = authority)
        registry.register(OrionCapabilityDescriptor("files.delete", "Supprimer", destructive = true)) { emptyMap() }
        val token = authority.issueAfterUserApproval("files.delete", mapOf("path" to "/safe/file"))
        assertEquals(OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(OrionCapabilityRequest("files.delete", mapOf("path" to "/other/file"), confirmationToken = token)).status)
    }

    @Test fun missingDurableAuditSinkBlocksCapabilityExecutionByDefault() {
        var executed = false
        val registry = OrionCapabilityRegistry()
        registry.register(OrionCapabilityDescriptor("files.read.secure", "Lire")) {
            executed = true
            emptyMap()
        }
        assertEquals(
            OrionCapabilityStatus.EXECUTION_ERROR,
            registry.execute(OrionCapabilityRequest("files.read.secure")).status
        )
        assertFalse(executed)
    }

    @Test fun auditMustPersistBeforeCapabilityHandlerRuns() {
        var executed = false
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { false }
        )
        registry.register(OrionCapabilityDescriptor("files.read.secure", "Lire")) {
            executed = true
            emptyMap()
        }
        val result = registry.execute(OrionCapabilityRequest("files.read.secure"))
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, result.status)
        assertFalse(executed)
        assertTrue(result.message.contains("audit", ignoreCase = true))
    }

    @Test fun capabilityExecutionWritesStartAndFinishAuditEventsWithoutRawArguments() {
        val events = mutableListOf<OrionCapabilityAuditEvent>()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { event -> events += event; true },
            nowEpochMillis = { 1234L }
        )
        registry.register(OrionCapabilityDescriptor("network.lookup", "Recherche")) {
            mapOf("result" to "ok")
        }
        val result = registry.execute(
            OrionCapabilityRequest("network.lookup", mapOf("query" to "private phrase"))
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals(2, events.size)
        assertEquals(OrionCapabilityAuditEvent.Phase.STARTED, events[0].phase)
        assertEquals(OrionCapabilityAuditEvent.Phase.FINISHED, events[1].phase)
        assertEquals("success", events[1].outcome)
        assertEquals(64, events[0].argumentsSha256.length)
        assertFalse(events.toString().contains("private phrase"))
    }

    @Test fun permissionAndConfirmationDenialsAreRecordedWithoutRunningHandlers() {
        val events = mutableListOf<OrionCapabilityAuditEvent>()
        var executed = false
        val registry = OrionCapabilityRegistry(
            permissionChecker = OrionCapabilityPermissionChecker { false },
            auditSink = OrionCapabilityAuditSink { event -> events += event; true }
        )
        registry.register(OrionCapabilityDescriptor(
            "files.write.secure",
            "Écrire",
            requiredPermissions = setOf(OrionCapabilityPermission.WRITE_FILES)
        )) {
            executed = true
            emptyMap()
        }
        registry.register(OrionCapabilityDescriptor(
            "device.reset.secure",
            "Réinitialiser",
            destructive = true
        )) {
            executed = true
            emptyMap()
        }

        assertEquals(
            OrionCapabilityStatus.PERMISSION_DENIED,
            registry.execute(OrionCapabilityRequest("files.write.secure")).status
        )
        assertEquals(
            OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(OrionCapabilityRequest("device.reset.secure")).status
        )
        assertFalse(executed)
        assertEquals(
            listOf("permission_denied", "confirmation_missing_or_invalid"),
            events.map { it.outcome }
        )
        assertTrue(events.all { it.phase == OrionCapabilityAuditEvent.Phase.REJECTED })
    }

    @Test fun auditCompletionFailureIsNotReportedAsFullySuccessful() {
        var calls = 0
        var executed = false
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { ++calls == 1 }
        )
        registry.register(OrionCapabilityDescriptor("device.action", "Action")) {
            executed = true
            emptyMap()
        }
        val result = registry.execute(OrionCapabilityRequest("device.action"))
        assertTrue(executed)
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, result.status)
        assertTrue(result.message.contains("clôture d'audit"))
    }

    @Test fun handlerFailureIsContainedAndReported() {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true }
        )
        registry.register(OrionCapabilityDescriptor("network.lookup", "Recherche")) { error("simulated failure") }
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR,
            registry.execute(OrionCapabilityRequest("network.lookup")).status)
    }

    @Test fun malformedRequestsAreAuditedWithBoundedNonSensitiveMetadata() {
        val events = mutableListOf<OrionCapabilityAuditEvent>()
        var executed = false
        val registry = OrionCapabilityRegistry(
            maxArguments = 1,
            maxValueCharacters = 4,
            auditSink = OrionCapabilityAuditSink { event -> events += event; true }
        )
        registry.register(OrionCapabilityDescriptor("files.read.secure", "Lire")) {
            executed = true
            emptyMap()
        }

        assertEquals(
            OrionCapabilityStatus.INVALID_REQUEST,
            registry.execute(OrionCapabilityRequest("")).status
        )
        assertEquals(
            OrionCapabilityStatus.INVALID_REQUEST,
            registry.execute(OrionCapabilityRequest("files.read.secure", mapOf("a" to "1", "b" to "2"))).status
        )
        assertEquals(
            OrionCapabilityStatus.INVALID_REQUEST,
            registry.execute(OrionCapabilityRequest("files.read.secure", mapOf("secret" to "oversized-private-value"))).status
        )

        assertFalse(executed)
        assertEquals(
            listOf("invalid_capability_id", "too_many_arguments", "invalid_argument"),
            events.map { it.outcome }
        )
        assertTrue(events.all { it.phase == OrionCapabilityAuditEvent.Phase.REJECTED })
        assertTrue(events.all { it.capabilityId == "invalid_request" })
        assertTrue(events.all {
            it.argumentsSha256 == "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        })
        assertFalse(events.toString().contains("oversized-private-value"))
    }

    @Test fun permissionProviderFailureFailsClosed() {
        var executed = false
        val registry = OrionCapabilityRegistry(permissionChecker = OrionCapabilityPermissionChecker {
            throw IllegalStateException("permission service unavailable")
        })
        registry.register(OrionCapabilityDescriptor(
            id = "files.read.secure", title = "Lire un fichier sécurisé",
            requiredPermissions = setOf(OrionCapabilityPermission.READ_FILES)
        )) {
            executed = true
            emptyMap()
        }
        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED,
            registry.execute(OrionCapabilityRequest("files.read.secure")).status)
        assertFalse(executed)
    }
}
