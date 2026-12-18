package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionKnowledgeCapabilitiesTest {
    private class MemoryKnowledgeRepository : OrionKnowledgeRepository {
        val items = mutableListOf<OrionKnowledgeItem>()
        override fun search(query: String, limit: Int): List<OrionKnowledgeItem> =
            items.filter { (it.title + " " + it.content).contains(query, ignoreCase = true) }.take(limit)
        override fun save(item: OrionKnowledgeItem): Boolean {
            if (items.any { it.title.equals(item.title, true) && it.content == item.content }) return false
            items += item
            return true
        }
    }

    private fun registry(
        repository: OrionKnowledgeRepository,
        confirmationVerifier: OrionActionConfirmationVerifier = OrionActionConfirmationVerifier { _, _, _ -> false }
    ): OrionCapabilityRegistry {
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker { permission ->
                permission == OrionCapabilityPermission.READ_KNOWLEDGE ||
                    permission == OrionCapabilityPermission.WRITE_KNOWLEDGE
            },
            confirmationVerifier = confirmationVerifier
        )
        val registered = OrionKnowledgeCapabilities.register(registry, repository)
        assertTrue(registered.first)
        assertTrue(registered.second)
        return registry
    }

    @Test
    fun searchUsesConnectedRepositoryThroughCore() {
        val repository = MemoryKnowledgeRepository().apply {
            items += OrionKnowledgeItem("ORION CORE", "Architecture conversationnelle", "local:data")
        }
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            knowledgeRepository = repository,
            capabilityRegistry = registry(repository)
        )

        val result = core.executeCapability(
            OrionCapabilityRequest(
                OrionKnowledgeCapabilities.SEARCH_ID,
                mapOf("query" to "architecture", "limit" to "3")
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("1", result.data["count"])
        assertEquals("ORION CORE", result.data["item_0_title"])
        assertEquals("local:data", result.data["item_0_source"])
    }

    @Test
    fun genericKnowledgeSearchExcludesAgentPrivateInboxEntries() {
        val repository = MemoryKnowledgeRepository().apply {
            items += OrionKnowledgeItem(
                "ORION CORE privé Thoth",
                "Contenu réservé à Thoth.",
                "orion://inbox/thoth/private-item"
            )
            items += OrionKnowledgeItem(
                "ORION CORE partagé",
                "Documentation commune.",
                "library://orion/core"
            )
        }
        val registry = registry(repository)

        val result = registry.execute(
            OrionCapabilityRequest(
                OrionKnowledgeCapabilities.SEARCH_ID,
                mapOf("query" to "ORION CORE", "limit" to "1")
            )
        )

        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("1", result.data["count"])
        assertEquals("ORION CORE partagé", result.data["item_0_title"])
        assertEquals("library://orion/core", result.data["item_0_source"])
    }

    @Test
    fun persistentKnowledgeWriteRequiresConfirmationAndPersists() {
        val repository = MemoryKnowledgeRepository()
        val confirmationAuthority = OrionActionConfirmationAuthority()
        val core = OrionCore(
            modelGateway = UnavailableOrionModelGateway,
            knowledgeRepository = repository,
            capabilityRegistry = registry(repository, confirmationAuthority)
        )
        val request = OrionCapabilityRequest(
            OrionKnowledgeCapabilities.SAVE_ID,
            mapOf("title" to "Référence ORION", "content" to "CORE et mémoire partagée", "source" to "user")
        )

        assertEquals(
            OrionCapabilityStatus.CONFIRMATION_REQUIRED,
            core.executeCapability(request).status
        )
        assertTrue(repository.items.isEmpty())

        val token = confirmationAuthority.issueAfterUserApproval(
            OrionKnowledgeCapabilities.SAVE_ID, request.arguments
        )
        val confirmed = core.executeCapability(request.copy(confirmationToken = token))
        assertEquals(OrionCapabilityStatus.SUCCESS, confirmed.status)
        assertEquals(1, repository.items.size)
        assertEquals("Référence ORION", repository.items.single().title)
    }

    @Test
    fun missingReadPermissionDeniesKnowledgeSearch() {
        val repository = MemoryKnowledgeRepository()
        val registry = OrionCapabilityRegistry(
            auditSink = OrionCapabilityAuditSink { true },
            permissionChecker = OrionCapabilityPermissionChecker { false }
        )
        OrionKnowledgeCapabilities.register(registry, repository)

        val result = registry.execute(
            OrionCapabilityRequest(
                OrionKnowledgeCapabilities.SEARCH_ID,
                mapOf("query" to "ORION")
            )
        )
        assertEquals(OrionCapabilityStatus.PERMISSION_DENIED, result.status)
    }

    @Test
    fun invalidLimitsAndOversizedFieldsAreRejected() {
        val repository = MemoryKnowledgeRepository()
        val registry = registry(repository)

        val badLimit = registry.execute(
            OrionCapabilityRequest(
                OrionKnowledgeCapabilities.SEARCH_ID,
                mapOf("query" to "ORION", "limit" to "999")
            )
        )
        assertEquals(OrionCapabilityStatus.EXECUTION_ERROR, badLimit.status)

        val badSave = registry.execute(
            OrionCapabilityRequest(
                OrionKnowledgeCapabilities.SAVE_ID,
                mapOf("title" to "x".repeat(9_000), "content" to "body"),
                confirmed = true
            )
        )
        assertEquals(OrionCapabilityStatus.INVALID_REQUEST, badSave.status)
        assertFalse(repository.items.isNotEmpty())
    }


    @Test
    fun genericSearchScansTheFullSupportedRepositoryCapacityBeforeFilteringInbox() {
        var requestedScanLimit = 0
        val repository = object : OrionKnowledgeRepository {
            override fun search(query: String, limit: Int): List<OrionKnowledgeItem> {
                requestedScanLimit = limit
                return buildList {
                    repeat(4_999) { index ->
                        add(
                            OrionKnowledgeItem(
                                "Private inbox $index",
                                "ORION CORE private knowledge",
                                "orion://inbox/thoth/item-$index"
                            )
                        )
                    }
                    add(
                        OrionKnowledgeItem(
                            "Shared knowledge at capacity boundary",
                            "ORION CORE shared documentation",
                            "library://orion/shared-boundary"
                        )
                    )
                }.take(limit)
            }

            override fun save(item: OrionKnowledgeItem): Boolean = false
        }
        val registry = registry(repository)

        val result = registry.execute(
            OrionCapabilityRequest(
                OrionKnowledgeCapabilities.SEARCH_ID,
                mapOf("query" to "ORION CORE", "limit" to "1")
            )
        )

        assertEquals(5_000, requestedScanLimit)
        assertEquals(OrionCapabilityStatus.SUCCESS, result.status)
        assertEquals("1", result.data["count"])
        assertEquals("Shared knowledge at capacity boundary", result.data["item_0_title"])
        assertEquals("library://orion/shared-boundary", result.data["item_0_source"])
    }
}
