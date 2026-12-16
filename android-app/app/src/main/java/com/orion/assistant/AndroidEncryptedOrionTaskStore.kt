package com.orion.assistant

import com.orion.assistant.core.OrionTask
import com.orion.assistant.core.OrionTaskPriority
import com.orion.assistant.core.OrionTaskState
import com.orion.assistant.core.OrionTaskStore
import org.json.JSONArray
import org.json.JSONObject

/** Task journal stored in the existing Android Keystore-encrypted preferences file. */
class AndroidEncryptedOrionTaskStore(
    private val preferences: AndroidEncryptedOrionPreferences
) : OrionTaskStore {
    override fun loadTasks(): List<OrionTask> {
        val raw = preferences.getString(KEY) ?: return emptyList()
        val json = JSONArray(raw)
        require(json.length() <= MAX_TASKS) { "Trop de tâches enregistrées." }
        val tasks = (0 until json.length()).map { index ->
            val row = json.getJSONObject(index)
            OrionTask(
                id = row.getString("id"),
                title = row.getString("title"),
                description = row.optString("description", ""),
                state = OrionTaskState.valueOf(row.getString("state")),
                priority = OrionTaskPriority.valueOf(row.getString("priority")),
                dueAtMillis = row.takeIf { it.has("dueAt") && !it.isNull("dueAt") }?.getLong("dueAt"),
                reminderAtMillis = row.takeIf { it.has("reminderAt") && !it.isNull("reminderAt") }?.getLong("reminderAt"),
                reminderId = row.takeIf { it.has("reminderId") && !it.isNull("reminderId") }?.getInt("reminderId"),
                createdAtMillis = row.getLong("createdAt"),
                updatedAtMillis = row.getLong("updatedAt")
            )
        }
        require(tasks.map { it.id }.distinct().size == tasks.size) { "Identifiants de tâches dupliqués." }
        return tasks
    }

    override fun saveTasks(tasks: List<OrionTask>): Boolean = runCatching {
        require(tasks.size <= MAX_TASKS && tasks.map { it.id }.distinct().size == tasks.size)
        val json = JSONArray()
        tasks.forEach { task ->
            json.put(JSONObject()
                .put("id", task.id)
                .put("title", task.title)
                .put("description", task.description)
                .put("state", task.state.name)
                .put("priority", task.priority.name)
                .put("dueAt", task.dueAtMillis ?: JSONObject.NULL)
                .put("reminderAt", task.reminderAtMillis ?: JSONObject.NULL)
                .put("reminderId", task.reminderId ?: JSONObject.NULL)
                .put("createdAt", task.createdAtMillis)
                .put("updatedAt", task.updatedAtMillis))
        }
        preferences.putString(KEY, json.toString())
        true
    }.getOrDefault(false)

    companion object {
        private const val KEY = "android.personal_tasks.v1"
        private const val MAX_TASKS = 256
    }
}
