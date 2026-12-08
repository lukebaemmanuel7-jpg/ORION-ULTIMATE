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
        val registry = OrionCapabilityRegistry(permissionChecker = OrionCapabilityPermissionChecker {
            it == OrionCapabilityPermission.READ_FILES && allowRead
        })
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
        val registry = OrionCapabilityRegistry(confirmationVerifier = authority)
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

    @Test fun handlerFailureIsContainedAndReported() {
        val registry = OrionCapabilityRegistry()
        registry.register(OrionCapabilityDescriptor("network.lookup", "Recherche")) { error("simulated failure") }
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR,
            registry.execute(OrionCapabilityRequest("network.lookup")).status)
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
