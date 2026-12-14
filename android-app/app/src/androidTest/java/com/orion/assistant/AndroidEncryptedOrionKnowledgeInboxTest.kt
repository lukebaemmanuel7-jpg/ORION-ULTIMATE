package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionKnowledgeRequest
import com.orion.assistant.core.OrionKnowledgeAcquisitionStatus
import com.orion.assistant.core.OrionRepositoryKnowledgeInbox
import com.orion.assistant.core.OrionSeshatKnowledgeService
import com.orion.assistant.core.OrionSearchProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionKnowledgeInboxTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun encryptedInboxIsAgentScopedIdempotentAndNotRediscoveredBySeshat() {
        val root = File(context.cacheDir, "orion-agent-inbox-${System.nanoTime()}")
        val repository = AndroidEncryptedOrionDataRepository(
            knowledgeJournal = File(root, "knowledge/knowledge.enc"),
            historyJournal = File(root, "conversations/history.enc"),
            legacyKnowledgeJournal = File(root, "knowledge/knowledge.tsv"),
            legacyHistoryJournal = File(root, "conversations/history.tsv")
        )
        try {
            val inbox = OrionRepositoryKnowledgeInbox(repository)
            val item = OrionKnowledgeItem(
                "Loi d'Ohm",
                "La relation entre tension, résistance et courant.",
                "https://science.example/ohms-law"
            )

            assertTrue(inbox.deliver("thoth", item))
            assertTrue(inbox.deliver("thoth", item))
            assertEquals(1, inbox.read("thoth", "Loi d'Ohm", 10).size)
            assertTrue(inbox.read("sophia", "Loi d'Ohm", 10).isEmpty())

            val service = OrionSeshatKnowledgeService(
                repository = repository,
                searchProvider = object : OrionSearchProvider {
                    override fun search(query: String, limit: Int) = emptyList<OrionKnowledgeItem>()
                },
                deliveryPort = inbox,
                onlineSearchAllowed = { false }
            )
            val result = service.acquire(
                OrionKnowledgeRequest(
                    requesterAgentId = "thoth",
                    query = "Loi d'Ohm",
                    domain = "physics",
                    recipients = setOf("thoth")
                )
            )

            assertEquals(OrionKnowledgeAcquisitionStatus.NOT_FOUND, result.status)
            assertTrue(result.items.isEmpty())
            assertTrue(result.notes.contains("online_search_not_permitted"))
        } finally {
            root.deleteRecursively()
        }
    }
}
