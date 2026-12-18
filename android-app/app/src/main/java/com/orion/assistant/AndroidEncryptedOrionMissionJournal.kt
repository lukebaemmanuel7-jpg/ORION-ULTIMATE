package com.orion.assistant

import com.orion.assistant.core.*
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keystore-encrypted, bounded mission journal. Each mission has its own encrypted
 * snapshot file and the bounded encrypted index is stored separately.
 */
private object AndroidOrionMissionJournalLock { val lock = Any() }

class AndroidEncryptedOrionMissionJournal(
    private val directory: File
) : OrionMissionJournal {
    private fun indexPreferences() =
        AndroidEncryptedOrionPreferences(File(directory, "index.enc"))

    private fun missionPreferences(missionId: String) =
        AndroidEncryptedOrionPreferences(File(directory, "mission-$missionId.enc"))
    override fun save(checkpoint: OrionMissionCheckpoint): Boolean =
        synchronized(AndroidOrionMissionJournalLock.lock) {
            runCatching {
                validateCheckpoint(checkpoint)
                val json = encode(checkpoint)
                require(json.length <= MAX_RECORD_CHARS)
                // The encrypted mission snapshot is the source of truth. The index
                // is recoverable metadata: an index read/write failure must not turn
                // an already durable mission record into a reported save failure.
                missionPreferences(checkpoint.missionId).putString(RECORD_KEY, json)
                val index = indexPreferences()
                val indexedIds = runCatching { index.getString(INDEX_KEY).orEmpty() }
                    .getOrDefault("")
                    .split(',').filter { validId(it) }.distinct()
                if (checkpoint.missionId !in indexedIds) {
                    val allIds = indexedIds + checkpoint.missionId
                    val retained = allIds.takeLast(MAX_MISSIONS)
                    val indexWritten = runCatching {
                        index.putString(INDEX_KEY, retained.joinToString(","))
                        true
                    }.getOrDefault(false)
                    // Eviction is safe only after the replacement index is durable.
                    if (indexWritten) {
                        allIds.dropLast(MAX_MISSIONS).forEach { evicted ->
                            File(directory, "mission-$evicted.enc").delete()
                        }
                    }
                }
                true
            }.getOrDefault(false)
        }

    /**
     * Compare the caller's snapshot with the latest authenticated record and persist
     * the decision plus new tasks under the same journal lock. A stale CORE snapshot
     * cannot overwrite a newer mission state.
     */
    override fun saveCoreTransition(
        current: OrionMissionCheckpoint,
        decision: OrionMissionDecisionCheckpoint,
        newTasks: List<OrionMissionTaskCheckpoint>,
        updatedAtEpochMillis: Long
    ): Boolean = synchronized(AndroidOrionMissionJournalLock.lock) {
        runCatching {
            val latest = load(current.missionId) ?: return@synchronized false
            if (latest != current) return@synchronized false
            val next = current.withCoreDecision(decision, newTasks, updatedAtEpochMillis)
            save(next)
        }.getOrDefault(false)
    }

    override fun load(missionId: String): OrionMissionCheckpoint? =
        synchronized(AndroidOrionMissionJournalLock.lock) {
            if (!validId(missionId)) return@synchronized null
            val raw = runCatching {
                missionPreferences(missionId).getString(RECORD_KEY)
            }.getOrNull() ?: return@synchronized null
            if (raw.length > MAX_RECORD_CHARS) return@synchronized null
            runCatching { decode(raw, missionId) }.getOrNull()
        }

    override fun list(limit: Int): List<OrionMissionCheckpoint> =
        synchronized(AndroidOrionMissionJournalLock.lock) {
            if (limit <= 0) return@synchronized emptyList()
            recoverIndexedMissions().take(limit)
        }

    /**
     * The record and index are separate encrypted files. A process death after
     * writing a record but before updating the index leaves an orphan snapshot.
     * Rebuild the bounded index from authenticated records instead of silently
     * losing those missions. Never delete evicted records unless the new index
     * has been durably written.
     */
    private fun recoverIndexedMissions(): List<OrionMissionCheckpoint> {
        val candidates = directory.listFiles()
            .orEmpty()
            .mapNotNull { file ->
                val id = file.name.removePrefix("mission-").removeSuffix(".enc")
                if (file.name == "mission-$id.enc" && validId(id)) id else null
            }
            .distinct()
            .mapNotNull(::load)
            .sortedByDescending { it.updatedAtEpochMillis }

        val retained = candidates.take(MAX_MISSIONS)
        val retainedIds = retained.map { it.missionId }
        val currentIds = runCatching {
            indexPreferences().getString(INDEX_KEY).orEmpty()
                .split(',').filter { validId(it) }.distinct()
        }.getOrDefault(emptyList())

        if (currentIds != retainedIds) {
            val indexWritten = runCatching {
                indexPreferences().putString(INDEX_KEY, retainedIds.joinToString(","))
                true
            }.getOrDefault(false)
            if (indexWritten) {
                candidates.drop(MAX_MISSIONS).forEach { evicted ->
                    File(directory, "mission-${evicted.missionId}.enc").delete()
                }
            }
        }
        return retained
    }

    override fun delete(missionId: String): Boolean =
        synchronized(AndroidOrionMissionJournalLock.lock) {
            if (!validId(missionId)) return@synchronized false
            val existing = load(missionId) ?: return@synchronized false
            runCatching {
                // Delete the durable record first. If the process stops before
                // the index update, recovery drops the now-stale index entry;
                // the reverse order could resurrect a deleted orphan record.
                val file = File(directory, "mission-$missionId.enc")
                if (file.exists() && !file.delete()) {
                    false
                } else {
                    val ids = indexPreferences().getString(INDEX_KEY).orEmpty()
                        .split(',').filter { validId(it) && it != missionId }.distinct()
                    indexPreferences().putString(INDEX_KEY, ids.joinToString(","))
                    existing.missionId == missionId
                }
            }.getOrDefault(false)
        }

    private fun encode(value: OrionMissionCheckpoint): String {
        val tasks = JSONArray()
        value.tasks.forEach { task ->
            tasks.put(JSONObject().apply {
                put("id", task.taskId)
                put("agent", task.agentId)
                put("state", task.state.name)
                put("attempts", task.attempts)
                put("retryable", task.retryable)
                put("result", task.result ?: JSONObject.NULL)
                put("error", task.errorCode ?: JSONObject.NULL)
                put("updated", task.updatedAtEpochMillis)
                put("instruction", task.instruction)
                put("dependsOn", JSONArray(task.dependsOn.toList()))
                put("artifacts", JSONArray().apply {
                    task.artifacts.forEach { artifact ->
                        put(JSONObject().apply {
                            put("title", artifact.title)
                            put("content", artifact.content)
                            put("source", artifact.source ?: JSONObject.NULL)
                        })
                    }
                })
            })
        }
        return JSONObject().apply {
            put("version", FORMAT_VERSION)
            put("id", value.missionId)
            put("objective", value.objective)
            put("state", value.state.name)
            put("tasks", tasks)
            put("created", value.createdAtEpochMillis)
            put("updated", value.updatedAtEpochMillis)
            put("error", value.lastErrorCode ?: JSONObject.NULL)
            put("planningPolicyVersion", value.planningPolicyVersion)
            put("decisions", JSONArray().apply {
                value.decisions.forEach { decision ->
                    put(JSONObject().apply {
                        put("sequence", decision.sequence)
                        put("id", decision.decisionId)
                        put("summary", decision.summary)
                        put("taskIds", JSONArray(decision.taskIds))
                        put("created", decision.createdAtEpochMillis)
                    })
                }
            })
        }.toString()
    }

    private fun decode(raw: String, expectedId: String): OrionMissionCheckpoint {
        val json = JSONObject(raw)
        val storedVersion = json.getInt("version")
        require(storedVersion in MIN_READABLE_FORMAT_VERSION..FORMAT_VERSION)
        require(json.getString("id") == expectedId)
        val tasksJson = json.getJSONArray("tasks")
        require(tasksJson.length() <= MAX_TASKS)
        val tasks = (0 until tasksJson.length()).map { index ->
            val item = tasksJson.getJSONObject(index)
            OrionMissionTaskCheckpoint(
                taskId = item.getString("id"),
                agentId = item.getString("agent"),
                state = OrionMissionTaskState.valueOf(item.getString("state")),
                attempts = item.getInt("attempts"),
                retryable = item.optBoolean("retryable", false),
                result = item.optString("result").takeUnless { it == "null" },
                errorCode = item.optString("error").takeUnless { it == "null" },
                updatedAtEpochMillis = item.getLong("updated"),
                instruction = item.optString("instruction"),
                dependsOn = (item.optJSONArray("dependsOn") ?: JSONArray()).let { dependencies ->
                    (0 until dependencies.length()).map { dependencies.getString(it) }.toSet()
                },
                artifacts = (item.optJSONArray("artifacts") ?: JSONArray()).let { artifacts ->
                    require(artifacts.length() <= MAX_ARTIFACTS)
                    (0 until artifacts.length()).map { artifactIndex ->
                        val artifact = artifacts.getJSONObject(artifactIndex)
                        OrionKnowledgeItem(
                            title = artifact.getString("title"),
                            content = artifact.getString("content"),
                            source = artifact.optString("source").takeUnless { it == "null" }
                        )
                    }
                }
            )
        }
        return OrionMissionCheckpoint(
            missionId = expectedId,
            objective = json.getString("objective"),
            state = OrionMissionState.valueOf(json.getString("state")),
            tasks = tasks,
            createdAtEpochMillis = json.getLong("created"),
            updatedAtEpochMillis = json.getLong("updated"),
            lastErrorCode = json.optString("error").takeUnless { it == "null" },
            planningPolicyVersion = if (storedVersion >= 2) {
                json.getString("planningPolicyVersion")
            } else {
                LEGACY_PLANNING_POLICY_VERSION
            },
            decisions = if (storedVersion >= 2) {
                val decisionsJson = json.getJSONArray("decisions")
                require(decisionsJson.length() <= MAX_DECISIONS)
                (0 until decisionsJson.length()).map { decisionIndex ->
                    val decision = decisionsJson.getJSONObject(decisionIndex)
                    val taskIds = decision.getJSONArray("taskIds")
                    OrionMissionDecisionCheckpoint(
                        sequence = decision.getInt("sequence"),
                        decisionId = decision.getString("id"),
                        summary = decision.getString("summary"),
                        taskIds = (0 until taskIds.length()).map { taskIds.getString(it) },
                        createdAtEpochMillis = decision.getLong("created")
                    )
                }
            } else emptyList()
        ).also(::validateCheckpoint)
    }

    private fun validateCheckpoint(value: OrionMissionCheckpoint) {
        require(validId(value.missionId))
        require(value.objective.isNotBlank() && value.objective.length <= MAX_TEXT)
        require(value.tasks.size in 1..MAX_TASKS)
        require(value.createdAtEpochMillis > 0L)
        require(value.updatedAtEpochMillis >= value.createdAtEpochMillis)
        require(value.lastErrorCode == null || value.lastErrorCode.length <= 128)
        require(value.planningPolicyVersion.matches(POLICY_VERSION))
        require(value.decisions.size <= MAX_DECISIONS)
        val ids = value.tasks.map { it.taskId }
        require(ids.distinct().size == ids.size)
        val idSet = ids.toSet()
        require(value.decisions.map { it.sequence } == (1..value.decisions.size).toList())
        require(value.decisions.map { it.decisionId }.distinct().size == value.decisions.size)
        require(value.decisions.all { decision ->
            decision.sequence > 0 && decision.decisionId.matches(DECISION_ID) &&
                decision.summary.isNotBlank() && decision.summary.length <= MAX_TEXT &&
                decision.taskIds.isNotEmpty() && decision.taskIds.size <= MAX_TASKS &&
                decision.taskIds.distinct().size == decision.taskIds.size &&
                decision.taskIds.all { it in idSet } &&
                decision.createdAtEpochMillis in value.createdAtEpochMillis..value.updatedAtEpochMillis
        })
        require(value.tasks.all { task ->
            task.taskId.matches(TASK_ID) && task.agentId.matches(AGENT_ID) &&
                task.attempts in 0..5 &&
                (task.state != OrionMissionTaskState.SUCCESS || !task.retryable) &&
                (!task.retryable || task.state in setOf(
                    OrionMissionTaskState.RUNNING,
                    OrionMissionTaskState.FAILED,
                    OrionMissionTaskState.NEEDS_CONFIRMATION
                )) &&
                (task.result == null || (task.result.isNotBlank() && task.result.length <= MAX_TEXT)) &&
                (task.errorCode == null || task.errorCode.length <= 128) &&
                task.instruction.isNotBlank() && task.instruction.length <= MAX_TEXT &&
                task.updatedAtEpochMillis in value.createdAtEpochMillis..value.updatedAtEpochMillis &&
                task.dependsOn.size <= MAX_TASKS &&
                task.taskId !in task.dependsOn &&
                task.dependsOn.all { it in idSet } &&
                task.artifacts.size <= MAX_ARTIFACTS &&
                task.artifacts.all { artifact ->
                    artifact.title.isNotBlank() && artifact.title.length <= MAX_TEXT &&
                        artifact.content.isNotBlank() && artifact.content.length <= MAX_TEXT &&
                        (artifact.source == null || artifact.source.length <= MAX_TEXT)
                }
        })
        val unresolved = value.tasks.toMutableList()
        val resolved = mutableSetOf<String>()
        while (unresolved.isNotEmpty()) {
            val ready = unresolved.filter { task -> task.dependsOn.all { it in resolved } }
            require(ready.isNotEmpty()) { "Mission dependency graph contains a cycle." }
            ready.forEach { task ->
                resolved += task.taskId
                unresolved.remove(task)
            }
        }
        if (value.state == OrionMissionState.COMPLETED) {
            require(value.tasks.all { it.state == OrionMissionTaskState.SUCCESS })
        }
    }

    private fun validId(id: String) = id.matches(MISSION_ID)

    private companion object {
        const val FORMAT_VERSION = 2
        const val MIN_READABLE_FORMAT_VERSION = 1
        const val LEGACY_PLANNING_POLICY_VERSION = "legacy-static-plan-v1"
        const val MAX_MISSIONS = 20
        const val MAX_TASKS = 32
        const val MAX_ARTIFACTS = 32
        const val MAX_DECISIONS = 128
        const val MAX_TEXT = 16_384
        const val MAX_RECORD_CHARS = 600_000
        const val INDEX_KEY = "mission.v1.index"
        const val RECORD_KEY = "mission.v1.checkpoint"
        val MISSION_ID = Regex("[A-Za-z0-9_-]{1,64}")
        val TASK_ID = Regex("[A-Za-z0-9_-]{1,64}")
        val AGENT_ID = Regex("[A-Za-z0-9_-]{1,64}")
        val DECISION_ID = Regex("[A-Za-z0-9_-]{1,64}")
        val POLICY_VERSION = Regex("[A-Za-z0-9_.-]{1,64}")
    }
}
