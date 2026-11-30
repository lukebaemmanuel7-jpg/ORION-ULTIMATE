package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse\nimport kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OrionPlatformEngines23To33Test {
    @Test fun pluginRegistryRejectsDuplicateIdsAndNeverGrantsUnapprovedPermissions() {
        val manifest = OrionPluginManifest("notes.viewer", "1.0.0", "1.0.0", setOf(OrionPluginPermission.MEMORY_READ), "notes.open", "ORION")
        val registry = OrionPluginRegistry(listOf(manifest))
        assertTrue(registry.grant(manifest.id, setOf(OrionPluginPermission.MEMORY_READ), false).isEmpty())
        assertTrue(registry.grant(manifest.id, setOf(OrionPluginPermission.MEMORY_WRITE_EXPLICIT), true).isEmpty())
        assertEquals(setOf(OrionPluginPermission.MEMORY_READ), registry.grant(manifest.id, setOf(OrionPluginPermission.MEMORY_READ), true))\n        assertFailsWith<IllegalArgumentException> { OrionPluginRegistry(listOf(manifest, manifest)) }
    }

    @Test fun updateEngineRequiresVerifiedSignatureCompatiblePlatformAndForwardVersion() {
        val good = OrionUpdateManifest("2.1.0", "1.0.0", "android-arm64", 1024, "a".repeat(64), true)
        assertEquals(OrionUpdateDecision.READY, OrionUpdateEngine.assess("2.0.0", "1.5.0", "android-arm64", good))
        assertEquals(OrionUpdateDecision.DOWNGRADE_BLOCKED, OrionUpdateEngine.assess("3.0.0", "1.5.0", "android-arm64", good))
        assertEquals(OrionUpdateDecision.PLATFORM_MISMATCH, OrionUpdateEngine.assess("2.0.0", "1.5.0", "linux-x64", good))
        assertEquals(OrionUpdateDecision.SIGNATURE_INVALID, OrionUpdateEngine.assess("2.0.0", "1.5.0", "android-arm64", good.copy(signatureVerified = false)))\n        assertEquals(OrionUpdateDecision.SIZE_LIMIT, OrionUpdateEngine.assess("2.0.0", "1.5.0", "android-arm64", good.copy(artifactSize = 3L * 1024 * 1024 * 1024)))
    }

    @Test fun backupPlanPreservesPinnedSnapshotsAndOnlyProposesPruning() {
        val plan = OrionBackupEngine.plan(listOf(
            OrionBackupSnapshot("old", 1, 100, true),
            OrionBackupSnapshot("new", 3, 100, true),
            OrionBackupSnapshot("pinned", 2, 50, true, pinned = true)
        ), maxCount = 2, maxBytes = 200)
        assertTrue("pinned" in plan.keepIds)
        assertTrue("new" in plan.keepIds)
        assertEquals(setOf("old"), plan.pruneCandidates)\n        val untrusted = OrionBackupEngine.plan(listOf(OrionBackupSnapshot("bad", 4, 10, false, pinned = true)), 5, 100)\n        assertEquals(setOf("bad"), untrusted.quarantineIds)\n        assertTrue(untrusted.keepIds.isEmpty() && untrusted.pruneCandidates.isEmpty())
    }

    @Test fun resourceManagerHonorsBudgetExpiryAndRelease() {
        var time = 100_000L
        val profile = RuntimeCapabilityProfile("test", "device", "1", "arm64", 4, 4L*1024*1024*1024, 2L*1024*1024*1024, false, 32L*1024*1024*1024, 10L*1024*1024*1024, null, null, "none", 80, false, "normal", 0, false, "wifi", time)
        val manager = OrionResourceManager(profile) { time }
        assertTrue(manager.reserve("lease-0001", OrionResourceKind.MODEL, 100L*1024*1024, 1000) != null)
        assertNull(manager.reserve("lease-0002", OrionResourceKind.OCR, manager.budgetBytes(), 1000))
        time += 1001
        assertTrue(manager.currentLeases().isEmpty())
        assertTrue(manager.reserve("lease-0002", OrionResourceKind.OCR, 100L*1024*1024) != null)
        assertTrue(manager.release("lease-0002"))
    }

    @Test fun notificationEngineDeduplicatesExpiresAndPrioritizes() {
        var time = 1000L
        val engine = OrionNotificationEngine({ time }, capacity = 2)
        fun n(id: String, key: String, priority: OrionNotificationPriority, expires: Long = 5000) =
            OrionNotification(id, id, "message", priority, time, expires, key)
        assertTrue(engine.enqueue(n("one", "same", OrionNotificationPriority.LOW)))
        assertFalse(engine.enqueue(n("two", "same", OrionNotificationPriority.HIGH)))
        assertTrue(engine.enqueue(n("two", "other", OrionNotificationPriority.HIGH)))
        assertEquals(listOf("two", "one"), engine.drain().map { it.id })
        assertTrue(engine.enqueue(n("expired", "expired", OrionNotificationPriority.NORMAL, 1001)))
        time = 1002
        assertTrue(engine.drain().isEmpty())
    }

    @Test fun eventEngineBoundsQueueAndCopiesAttributes() {
        val engine = OrionEventEngine(2)
        val attrs = mutableMapOf("state" to "ready")
        assertTrue(engine.publish(OrionEvent("MODEL.READY", "core", 1, "correlation-1", attrs)))
        attrs["state"] = "changed"
        assertTrue(engine.publish(OrionEvent("DEVICE.READY", "android", 2, "correlation-2")))
        assertTrue(engine.publish(OrionEvent("NETWORK.ONLINE", "network", 3, "correlation-3")))
        val events = engine.poll()
        assertEquals(listOf("DEVICE.READY", "NETWORK.ONLINE"), events.map { it.type })
    }

    @Test fun workflowEngineOrdersDependenciesAndRejectsCyclesOrUnknownCapabilities() {
        val valid = OrionWorkflowEngine.plan(listOf(
            OrionWorkflowStep("b", "MEMORY_READ", setOf("a")),
            OrionWorkflowStep("a", "DEVICE_STATUS")
        ), setOf("MEMORY_READ", "DEVICE_STATUS"))
        assertTrue(valid.valid)
        assertEquals(listOf("a", "b"), valid.orderedSteps.map { it.id })
        val cycle = OrionWorkflowEngine.plan(listOf(
            OrionWorkflowStep("a", "MEMORY_READ", setOf("b")),
            OrionWorkflowStep("b", "MEMORY_READ", setOf("a"))
        ), setOf("MEMORY_READ"))
        assertFalse(cycle.valid)
        assertFalse(OrionWorkflowEngine.plan(listOf(OrionWorkflowStep("a", "SHELL")), emptySet()).valid)
    }

    @Test fun identityRolesDoNotImplicitlyElevateGuest() {
        val guest = OrionIdentity("identity-guest-1", "Guest", OrionIdentityRole.GUEST, true, authenticated = true)
        assertTrue(OrionIdentityEngine.can(guest, OrionIdentityPermission.READ_PUBLIC))\n        assertFalse(OrionIdentityEngine.can(guest.copy(authenticated = false), OrionIdentityPermission.READ_PUBLIC))
        assertFalse(OrionIdentityEngine.can(guest, OrionIdentityPermission.READ_PERSONAL))
        assertFalse(OrionIdentityEngine.can(guest.copy(enabled = false), OrionIdentityPermission.READ_PUBLIC))
    }

    @Test fun apiGatewayRequiresIdentityBoundsPayloadAndRateLimitsPerIdentity() {
        var time = 60_000L
        val gateway = OrionApiGateway(
            listOf(OrionApiRoute("POST", "/memory/read", OrionIdentityPermission.READ_PERSONAL, 128)),
            maxRequestsPerMinute = 1
        ) { time }
        val user = OrionIdentity("identity-user-1", "User", OrionIdentityRole.STANDARD, true, authenticated = true)
        assertEquals(OrionApiDecision.AUTH_REQUIRED, gateway.authorize("POST", "/memory/read", 0, null, "correlation-01"))
        assertEquals(OrionApiDecision.BODY_TOO_LARGE, gateway.authorize("POST", "/memory/read", 129, user, "correlation-01"))
        assertEquals(OrionApiDecision.ALLOW, gateway.authorize("POST", "/memory/read", 20, user, "correlation-01"))
        assertEquals(OrionApiDecision.RATE_LIMITED, gateway.authorize("POST", "/memory/read", 20, user, "correlation-02"))
        time += 60_001
        assertEquals(OrionApiDecision.ALLOW, gateway.authorize("POST", "/memory/read", 20, user, "correlation-03"))
    }

    @Test fun recoveryNeverProposesDeletingUserData() {
        for (kind in OrionFailureKind.entries) {
            val plan = OrionRecoveryEngine.plan(kind, 0)
            assertTrue(plan.preservesUserData)
            assertFalse(plan.actions.any { it.name.contains("DELETE") })
        }
        assertTrue(OrionRecoveryEngine.plan(OrionFailureKind.STORAGE_FULL, 0).requiresUserAction)
    }

    @Test fun evaluationRequiresProvenanceAndFlagsContradictions() {
        val missing = OrionEvaluationEngine.evaluate(OrionEvaluationEvidence(false, 100, 100, 100, 0))
        assertEquals("PROVENANCE_MISSING", missing.label)
        assertTrue(missing.requiresReview)
        val conflict = OrionEvaluationEngine.evaluate(OrionEvaluationEvidence(true, 90, 90, 90, 1))
        assertEquals("CONTRADICTORY", conflict.label)
        assertTrue(conflict.requiresReview)
    }
}
