package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionKnowledgeGapSignal
import com.orion.assistant.core.OrionKnowledgePriority
import com.orion.assistant.core.OrionWeeklyKnowledgeAuditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionKnowledgeGapStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun duplicateUrgentRequestsMergeInEncryptedQueue() {
        val file = File(context.cacheDir, "orion-seshat-gaps-dedup/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val store = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            val first = com.orion.assistant.core.OrionKnowledgeGapRequestRecord(
                requestId = "a".repeat(64),
                agentId = "thoth",
                query = "Équations différentielles",
                domain = "mathematics",
                need = "Méthode indisponible.",
                priority = OrionKnowledgePriority.HIGH,
                missionIds = setOf("mission-1"),
                createdAtMillis = 100L
            )
            store.saveRequest(first)
            store.saveRequest(
                first.copy(
                    requestId = "b".repeat(64),
                    query = "equations differentielles",
                    need = "Résolution numérique requise.",
                    priority = OrionKnowledgePriority.CRITICAL,
                    missionIds = setOf("mission-2"),
                    createdAtMillis = 200L
                )
            )

            val reloaded = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            val pending = reloaded.pendingRequests()
            assertEquals(1, pending.size)
            assertEquals(OrionKnowledgePriority.CRITICAL, pending.single().priority)
            assertEquals(setOf("mission-1", "mission-2"), pending.single().missionIds)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun urgentMissionBudgetSurvivesEncryptedStoreRecreationAndExpires() {
        val file = File(context.cacheDir, "orion-seshat-budget/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val now = System.currentTimeMillis()
            val first = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            assertTrue(first.reserveUrgentBudget("mission-urgent", "thoth", now, 2, 600_000L))

            val restored = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            assertTrue(restored.reserveUrgentBudget("mission-urgent", "thoth", now + 1, 2, 600_000L))
            val afterLimit = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            assertFalse(afterLimit.reserveUrgentBudget("mission-urgent", "thoth", now + 2, 2, 600_000L))
            assertTrue(afterLimit.reserveUrgentBudget("mission-urgent", "athena", now + 2, 2, 600_000L))
            assertTrue(afterLimit.reserveUrgentBudget("mission-urgent", "thoth", now + 600_002L, 2, 600_000L))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun evidenceAndWeeklyRequestsSurviveRecreationEncrypted() {
        val file = File(context.cacheDir, "orion-seshat-gaps/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val first = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            val now = System.currentTimeMillis()
            val signal = OrionKnowledgeGapSignal(
                "Équations différentielles",
                "mathematics",
                "Le solveur ne couvre pas cette méthode."
            )
            first.record("thoth", "mission-1", signal, now - 2_000L)
            first.record("thoth", "mission-1", signal, now - 1_000L)
            first.record("thoth", "mission-2", signal.copy(query = "equations differentielles"), now)

            val created = OrionWeeklyKnowledgeAuditor(first).audit(setOf("thoth"), now)
            assertEquals(1, created.size)
            assertEquals(OrionKnowledgePriority.NORMAL, created.single().priority)

            val reloaded = AndroidEncryptedOrionKnowledgeGapStore(AndroidEncryptedOrionPreferences(file))
            assertEquals(2, reloaded.evidenceSince(now - 10_000L).size)
            assertEquals(1, reloaded.pendingRequests().size)
            assertTrue(reloaded.markFulfilled(created.single().requestId))
            assertTrue(reloaded.pendingRequests().isEmpty())
            assertTrue(!String(file.readBytes(), Charsets.UTF_8).contains("Équations différentielles"))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}
