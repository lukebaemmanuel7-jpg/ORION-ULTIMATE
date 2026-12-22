package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class OrionMcpCapabilityAdapterTest {
    @Test fun approvedToolsAreRegisteredThroughTheCoreCapabilityBoundary() {
        val events = mutableListOf<OrionCapabilityAuditEvent>()
        val calls = mutableListOf<String>()
        val registry = OrionCapabilityRegistry(
            permissionChecker = OrionCapabilityPermissionChecker {
                it == OrionCapabilityPermission.NETWORK
            },
            auditSink = OrionCapabilityAuditSink { events += it; true }
        )
        val adapter = OrionMcpCapabilityAdapter(
            registry,
            OrionMcpTransport { server, tool, args, deadline ->
                calls += "$server/$tool"
                assertTrue(deadline > 0)
                mapOf("result" to (args["query"] ?: "empty"))
            },
            nowEpochMillis = { 1_000L }
        )

        val result = adapter.registerApprovedServer(
            OrionMcpServerDefinition(
                "research",
                listOf(OrionMcpToolDefinition(
                    "search",
                    "Recherche",
                    setOf(OrionCapabilityPermission.NETWORK)
                ))
            )
        )

        assertEquals(listOf("mcp.research.search"), result.registeredCapabilityIds)
        assertTrue(result.rejectedToolNames.isEmpty())
        val execution = registry.execute(
            OrionCapabilityRequest("mcp.research.search", mapOf("query" to "ORION"))
        )
        assertEquals(OrionCapabilityStatus.SUCCESS, execution.status)
        assertEquals("ORION", execution.data["result"])
        assertEquals(listOf("research/search"), calls)
        assertEquals(
            listOf(OrionCapabilityAuditEvent.Phase.STARTED, OrionCapabilityAuditEvent.Phase.FINISHED),
            events.map { it.phase }
        )
    }

    @Test fun destructiveMcpToolRequiresSingleUseActionBoundConfirmation() {
        val authority = OrionActionConfirmationAuthority()
        var calls = 0
        val registry = OrionCapabilityRegistry(
            confirmationVerifier = authority,
            auditSink = OrionCapabilityAuditSink { true }
        )
        val adapter = OrionMcpCapabilityAdapter(
            registry,
            OrionMcpTransport { _, _, _, _ -> calls++; emptyMap() }
        )
        adapter.registerApprovedServer(
            OrionMcpServerDefinition(
                "workspace",
                listOf(OrionMcpToolDefinition("delete", "Supprimer", destructive = true))
            )
        )
        val args = mapOf("item" to "draft-1")
        assertEquals(
            OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(OrionCapabilityRequest("mcp.workspace.delete", args)).status
        )
        assertEquals(0, calls)
        val token = authority.issueAfterUserApproval("mcp.workspace.delete", args)
        assertEquals(
            OrionCapabilityStatus.SUCCESS,
            registry.execute(
                OrionCapabilityRequest("mcp.workspace.delete", args, confirmationToken = token)
            ).status
        )
        assertEquals(1, calls)
        assertEquals(
            OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            registry.execute(
                OrionCapabilityRequest("mcp.workspace.delete", args, confirmationToken = token)
            ).status
        )
        assertEquals(1, calls)
    }

    @Test fun invalidServerAndDuplicateToolNamesAreRejected() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        val adapter = OrionMcpCapabilityAdapter(
            registry,
            OrionMcpTransport { _, _, _, _ -> emptyMap() }
        )
        val invalidServer = adapter.registerApprovedServer(
            OrionMcpServerDefinition("../remote", listOf(OrionMcpToolDefinition("read", "Lire")))
        )
        assertTrue(invalidServer.registeredCapabilityIds.isEmpty())
        assertEquals(listOf("read"), invalidServer.rejectedToolNames)

        val duplicates = adapter.registerApprovedServer(
            OrionMcpServerDefinition(
                "local",
                listOf(
                    OrionMcpToolDefinition("read", "Lire"),
                    OrionMcpToolDefinition("READ", "Lire encore")
                )
            )
        )
        assertEquals(listOf("mcp.local.read"), duplicates.registeredCapabilityIds)
        assertEquals(listOf("READ"), duplicates.rejectedToolNames)
    }

    @Test fun oversizedServerCatalogIsRejectedAsAWhole() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        val adapter = OrionMcpCapabilityAdapter(
            registry,
            OrionMcpTransport { _, _, _, _ -> emptyMap() },
            maxToolsPerServer = 1
        )
        val result = adapter.registerApprovedServer(
            OrionMcpServerDefinition(
                "catalog",
                listOf(
                    OrionMcpToolDefinition("one", "Un"),
                    OrionMcpToolDefinition("two", "Deux")
                )
            )
        )
        assertTrue(result.registeredCapabilityIds.isEmpty())
        assertEquals(listOf("one", "two"), result.rejectedToolNames)
        assertFalse(registry.available().any { it.id.startsWith("mcp.catalog.") })
    }

    @Test fun transportFailureIsContainedByCoreCapabilityRegistry() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        val adapter = OrionMcpCapabilityAdapter(
            registry,
            OrionMcpTransport { _, _, _, _ -> error("transport unavailable") }
        )
        adapter.registerApprovedServer(
            OrionMcpServerDefinition("local", listOf(OrionMcpToolDefinition("status", "État")))
        )
        assertEquals(
            OrionCapabilityStatus.EXECUTION_ERROR,
            registry.execute(OrionCapabilityRequest("mcp.local.status")).status
        )
    }
    @Test fun transportDeadlineIsEnforcedByTheAdapter() {
        val registry = OrionCapabilityRegistry(auditSink = OrionCapabilityAuditSink { true })
        val adapter = OrionMcpCapabilityAdapter(
            registry,
            OrionMcpTransport { _, _, _, _ -> Thread.sleep(5_000); mapOf("result" to "late") },
            callTimeoutMillis = 100L
        )
        adapter.registerApprovedServer(OrionMcpServerDefinition("slow", listOf(OrionMcpToolDefinition("wait", "Attendre"))))
        val started = System.nanoTime()
        val result = registry.execute(OrionCapabilityRequest("mcp.slow.wait"))
        val elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, result.status)
        assertTrue("MCP call should be bounded, elapsed=" + elapsedMillis + "ms", elapsedMillis < 1_500L)
    }

}
