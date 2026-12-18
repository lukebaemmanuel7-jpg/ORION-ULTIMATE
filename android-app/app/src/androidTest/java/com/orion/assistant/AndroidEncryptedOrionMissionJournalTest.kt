package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionMissionJournalTest {
    @Test
    fun missionSnapshotsSurviveRepositoryRecreationAndRemainIsolated() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-journal-${System.nanoTime()}")
        try {
            val firstJournal = AndroidEncryptedOrionMissionJournal(root)
            val now = System.currentTimeMillis()
            val mission = OrionMissionCheckpoint(
                missionId = "mission_alpha",
                objective = "Auditer la continuité du CORE",
                state = OrionMissionState.PAUSED,
                tasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "inspect_core",
                        agentId = "athena",
                        state = OrionMissionTaskState.SUCCESS,
                        attempts = 1,
                        result = "Audit terminé",
                        updatedAtEpochMillis = now,
                        instruction = "Auditer le CORE",
                        artifacts = listOf(
                            OrionKnowledgeItem("Rapport", "Rapport intermédiaire", "orion://mission/report")
                        )
                    ),
                    OrionMissionTaskCheckpoint(
                        taskId = "persist_checkpoint",
                        agentId = "mnemosyne",
                        state = OrionMissionTaskState.FAILED,
                        attempts = 1,
                        errorCode = "retry_pending_confirmation",
                        retryable = true,
                        updatedAtEpochMillis = now,
                        instruction = "Enregistrer le checkpoint"
                    )
                ),
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                planningPolicyVersion = "core-sequential-v1",
                decisions = listOf(
                    OrionMissionDecisionCheckpoint(
                        sequence = 1,
                        decisionId = "initial_route",
                        summary = "CORE valide le premier enchaînement",
                        taskIds = listOf("inspect_core"),
                        createdAtEpochMillis = now
                    )
                )
            )
            val other = mission.copy(
                missionId = "mission_beta",
                objective = "Autre mission",
                tasks = mission.tasks,
                updatedAtEpochMillis = now + 1
            )

            assertTrue(firstJournal.save(mission))
            assertTrue(firstJournal.save(other))
            val restored = AndroidEncryptedOrionMissionJournal(root)
            assertEquals(mission, restored.load("mission_alpha"))
            assertEquals(other, restored.load("mission_beta"))
            assertEquals(
                listOf("mission_beta", "mission_alpha"),
                restored.list(10).map { it.missionId }
            )
            assertTrue(restored.delete("mission_alpha"))
            assertNull(restored.load("mission_alpha"))
            assertEquals(listOf("mission_beta"), restored.list(10).map { it.missionId })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun versionOneMissionCheckpointLoadsAsLegacyAndCanBeUpgradedOnNextSave() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-v1-migration-${System.nanoTime()}")
        try {
            val now = System.currentTimeMillis()
            val legacyJson = """{"version":1,"id":"legacy_mission","objective":"Ancien checkpoint","state":"PAUSED","tasks":[{"id":"legacy_task","agent":"athena","state":"PENDING","attempts":0,"retryable":false,"result":null,"error":null,"updated":$now,"instruction":"Reprendre sans réinterpréter","dependsOn":[],"artifacts":[]}],"created":$now,"updated":$now,"error":null}"""
            AndroidEncryptedOrionPreferences(File(root, "mission-legacy_mission.enc"))
                .putString("mission.v1.checkpoint", legacyJson)

            val journal = AndroidEncryptedOrionMissionJournal(root)
            val restored = journal.load("legacy_mission")
            assertNotNull(restored)
            assertEquals("legacy-static-plan-v1", restored?.planningPolicyVersion)
            assertTrue(restored?.decisions.orEmpty().isEmpty())

            assertTrue(journal.save(requireNotNull(restored)))
            val persisted = AndroidEncryptedOrionPreferences(File(root, "mission-legacy_mission.enc"))
                .getString("mission.v1.checkpoint")
            assertEquals(2, org.json.JSONObject(requireNotNull(persisted)).getInt("version"))
            val upgraded = AndroidEncryptedOrionMissionJournal(root).load("legacy_mission")
            assertEquals(restored, upgraded)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun listRecoversAuthenticatedMissionRecordsWhenIndexIsMissing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-recovery-${System.nanoTime()}")
        try {
            val journal = AndroidEncryptedOrionMissionJournal(root)
            val now = System.currentTimeMillis()
            val checkpoint = OrionMissionCheckpoint(
                missionId = "orphan_mission",
                objective = "Récupérer un checkpoint non indexé",
                state = OrionMissionState.PAUSED,
                tasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "recovery_task",
                        agentId = "mnemosyne",
                        state = OrionMissionTaskState.PENDING,
                        updatedAtEpochMillis = now,
                        instruction = "Restaurer l'index"
                    )
                ),
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            )
            assertTrue(journal.save(checkpoint))
            assertTrue(File(root, "index.enc").delete())

            val recovered = AndroidEncryptedOrionMissionJournal(root)
            assertEquals(listOf(checkpoint), recovered.list(20))
            assertEquals(checkpoint, recovered.load("orphan_mission"))
            assertTrue(File(root, "index.enc").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun coreTransitionRejectsStaleSnapshotAndPersistsDecisionWithNewTask() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-transition-${System.nanoTime()}")
        try {
            val journal = AndroidEncryptedOrionMissionJournal(root)
            val now = System.currentTimeMillis()
            val initial = OrionMissionCheckpoint(
                missionId = "transition_mission",
                objective = "Continue one controlled step at a time",
                state = OrionMissionState.PAUSED,
                tasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "first",
                        agentId = "athena",
                        state = OrionMissionTaskState.SUCCESS,
                        attempts = 1,
                        result = "Analysis complete",
                        updatedAtEpochMillis = now,
                        instruction = "Analyze"
                    )
                ),
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            )
            assertTrue(journal.save(initial))
            val newer = initial.copy(updatedAtEpochMillis = now + 1, lastErrorCode = "reviewed")
            assertTrue(journal.save(newer))
            val decision = OrionMissionDecisionCheckpoint(
                sequence = 1,
                decisionId = "stale_decision",
                summary = "Must not overwrite the newer snapshot",
                taskIds = listOf("second"),
                createdAtEpochMillis = now + 2
            )
            val nextTask = OrionMissionTaskCheckpoint(
                taskId = "second",
                agentId = "seshat",
                state = OrionMissionTaskState.PENDING,
                updatedAtEpochMillis = now + 2,
                instruction = "Retrieve one missing source",
                dependsOn = setOf("first")
            )
            assertFalse(journal.saveCoreTransition(initial, decision, listOf(nextTask), now + 2))
            assertEquals(newer, journal.load(initial.missionId))
            val currentDecision = decision.copy(decisionId = "current_decision")
            assertTrue(journal.saveCoreTransition(newer, currentDecision, listOf(nextTask), now + 2))
            val persisted = requireNotNull(journal.load(initial.missionId))
            assertEquals(listOf("first", "second"), persisted.tasks.map { it.taskId })
            assertEquals(listOf(currentDecision), persisted.decisions)
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun durableMissionSaveSucceedsWhenRecoverableIndexIsCorrupted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-corrupt-index-${System.nanoTime()}")
        try {
            assertTrue(root.mkdirs())
            File(root, "index.enc").writeBytes(byteArrayOf(1, 2, 3, 4))
            val journal = AndroidEncryptedOrionMissionJournal(root)
            val now = System.currentTimeMillis()
            val checkpoint = OrionMissionCheckpoint(
                missionId = "durable_without_index",
                objective = "Persist the mission before its recoverable index",
                state = OrionMissionState.PAUSED,
                tasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "completed",
                        agentId = "athena",
                        state = OrionMissionTaskState.SUCCESS,
                        attempts = 1,
                        result = "Saved",
                        updatedAtEpochMillis = now,
                        instruction = "Complete the bounded step"
                    )
                ),
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            )

            assertTrue(journal.save(checkpoint))
            assertEquals(checkpoint, journal.load(checkpoint.missionId))
            assertEquals(listOf(checkpoint), journal.list(10))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missionJournalRejectsCoreDecisionWithoutTaskReferences() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-empty-decision-${System.nanoTime()}")
        try {
            val journal = AndroidEncryptedOrionMissionJournal(root)
            val now = System.currentTimeMillis()
            val checkpoint = OrionMissionCheckpoint(
                missionId = "empty_decision_mission",
                objective = "Validate CORE decision integrity",
                state = OrionMissionState.PAUSED,
                tasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "completed",
                        agentId = "athena",
                        state = OrionMissionTaskState.SUCCESS,
                        attempts = 1,
                        result = "Completed",
                        updatedAtEpochMillis = now,
                        instruction = "Analyze"
                    )
                ),
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                decisions = listOf(
                    OrionMissionDecisionCheckpoint(
                        sequence = 1,
                        decisionId = "empty_reference",
                        summary = "Malformed decision",
                        taskIds = emptyList(),
                        createdAtEpochMillis = now
                    )
                )
            )

            assertFalse(journal.save(checkpoint))
            assertNull(journal.load(checkpoint.missionId))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missionJournalIgnoresOversizedEncryptedPreferenceFilesBeforeReadingThem() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-oversized-file-${System.nanoTime()}")
        try {
            assertTrue(root.mkdirs())
            File(root, "mission-suspicious.enc").writeBytes(ByteArray(1_048_577))
            val journal = AndroidEncryptedOrionMissionJournal(root)
            assertNull(journal.load("suspicious"))
            assertTrue(journal.list(20).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missionJournalRejectsMalformedAndOversizedSnapshots() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "orion-mission-invalid-${System.nanoTime()}")
        try {
            val journal = AndroidEncryptedOrionMissionJournal(root)
            val now = System.currentTimeMillis()
            val base = OrionMissionCheckpoint(
                missionId = "mission_valid",
                objective = "Objectif",
                state = OrionMissionState.PLANNED,
                tasks = listOf(
                    OrionMissionTaskCheckpoint(
                        taskId = "task_valid",
                        agentId = "athena",
                        state = OrionMissionTaskState.PENDING,
                        updatedAtEpochMillis = now,
                        instruction = "Tâche valide"
                    )
                ),
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            )
            assertFalse(journal.save(base.copy(missionId = "../invalid")))
            assertFalse(journal.save(base.copy(objective = " ")))
            assertFalse(journal.save(base.copy(tasks = (1..33).map {
                OrionMissionTaskCheckpoint(
                    taskId = "task_$it",
                    agentId = "athena",
                    state = OrionMissionTaskState.PENDING,
                    updatedAtEpochMillis = now,
                    instruction = "Tâche $it"
                )
            })))
            assertNull(journal.load("../invalid"))
        } finally {
            root.deleteRecursively()
        }
    }
}
