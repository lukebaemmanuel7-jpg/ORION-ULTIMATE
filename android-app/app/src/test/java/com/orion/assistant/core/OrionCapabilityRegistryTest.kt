package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionCapabilityRegistryTest {
    @Test
    fun capabilityIsUnavailableUntilRegistered() {
        val registry = OrionCapabilityRegistry()
        assertEquals(
            OrionCapabilityStatus.NOT_FOUND,
            registry.execute(OrionCapabilityRequest("files.read")).status
        )
    }

    @Test
    fun requiredPermissionsAreCheckedAtExecutionTime() {
        var allowRead = false
        val registry = OrionCapabilityRegistry(permissionChecker = OrionCapabilityPermissionChecker {
            it == OrionCapabilityPermission.READ_FILES && allowRead
        })
        assertTrue(registry.register(
            OrionCapabilityDescriptor(
                id = "files.read",
                title = "Lire un fichier",
                requiredPermissions = setOf(OrionCapabilityPermission.READ_FILES)
            )
        ) { mapOf("result" to "ok") })

        assertEquals(
            OrionCapabilityStatus.PERMISSION_DENIED,
            registry.execute(OrionCapabilityRequest("files.read")).status
        )
        allowRead = true
        assertEquals(
            OrionCapabilityStatus.SUCCESS,
            registry.execute(OrionCapabilityRequest("files.read")).status
        )
    }

    @Test
    fun destructiveActionRequiresSeparateConfirmation() {
        val registry = OrionCapabilityRegistry()
        var executed = false
        registry.register(
            OrionCapabilityDescriptor("device.reset", "Réinitialiser", destructive = true)
        ) {
            executed = true
            emptyMap()
        }

        assertEquals(
            OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(OrionCapabilityRequest("device.reset")).status
        )
        assertFalse(executed)
        assertEquals(
            OrionCapabilityStatus.SUCCESS,
            registry.execute(OrionCapabilityRequest("device.reset", confirmed = true)).status
        )
        assertTrue(executed)
    }

    @Test
    fun handlerFailureIsContainedAndReported() {
        val registry = OrionCapabilityRegistry()
        registry.register(OrionCapabilityDescriptor("network.lookup", "Recherche")) {
            error("simulated failure")
        }

        assertEquals(
            OrionCapabilityStatus.EXECUTION_ERROR,
            registry.execute(OrionCapabilityRequest("network.lookup")).status
        )
    }
    @Test
    fun permissionProviderFailureFailsClosed() {
        var executed = false
        val registry = OrionCapabilityRegistry(
            permissionChecker = OrionCapabilityPermissionChecker {
                throw IllegalStateException("permission service unavailable")
            }
        )
        assertTrue(registry.register(
            OrionCapabilityDescriptor(
                id = "files.read.secure",
                title = "Lire un fichier sécurisé",
                requiredPermissions = setOf(OrionCapabilityPermission.READ_FILES)
            )
        ) {
            executed = true
            emptyMap()
        })

        assertEquals(
            OrionCapabilityStatus.PERMISSION_DENIED,
            registry.execute(OrionCapabilityRequest("files.read.secure")).status
        )
        assertFalse(executed)
    }

}
