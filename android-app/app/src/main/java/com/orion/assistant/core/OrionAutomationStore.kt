package com.orion.assistant.core

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

data class OrionAutomationRunEvent(
    val timestampEpochMillis: Long,
    val ruleId: String,
    val skillId: String,
    val status: String,
    val message: String
)

data class OrionStoredAutomation(
    val id: String,
    val skillId: String,
    val intervalMinutes: Long,
    val enabled: Boolean,
    val createdAtEpochMillis: Long,
    val lastRunEpochMillis: Long? = null,
    val lastResult: String = ""
)

/** Portable local routine metadata under the app's data/ tree, written atomically. */
class OrionAutomationStore(context: Context) {
    private val app = context.applicationContext
    private val directory: File
    private val atomicFile: AtomicFile
    private val historyFile: AtomicFile

    init {
        val data = File(app.filesDir, "data")
        require(data.exists() || data.mkdir()) { "Impossible de créer data/." }
        require(Files.isDirectory(data.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(data.toPath())) {
            "data/ n'est pas un répertoire sûr."
        }
        directory = File(data, "automation")
        require(directory.exists() || directory.mkdir()) { "Impossible de créer data/automation/." }
        require(Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(directory.toPath())) {
            "data/automation/ n'est pas un répertoire sûr."
        }
        val file = File(directory, "automation-rules.json")
        require(!file.exists() || (Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file.toPath()))) {
            "Fichier de routines non sûr."
        }
        atomicFile = AtomicFile(file)
        val history = File(directory, "automation-history.json")
        require(!history.exists() || (Files.isRegularFile(history.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(history.toPath()))) {
            "Historique de routines non sûr."
        }
        historyFile = AtomicFile(history)
        if (!history.exists()) writeHistory(JSONArray()) else readHistory()
    }

    @Synchronized fun all(): List<OrionStoredAutomation> = readAll().sortedBy { it.createdAtEpochMillis }

    @Synchronized fun get(id: String): OrionStoredAutomation? = readAll().firstOrNull { it.id == id }

    @Synchronized fun create(skillId: String, intervalMinutes: Long, now: Long = System.currentTimeMillis()): OrionStoredAutomation {
        require(skillId in SCHEDULABLE_SKILLS) { "Cette compétence n'est pas autorisée en routine." }
        require(intervalMinutes in 15L..(365L * 24L * 60L)) { "Intervalle invalide." }
        require(now > 0L)
        val rule = OrionStoredAutomation(
            id = UUID.randomUUID().toString(),
            skillId = skillId,
            intervalMinutes = intervalMinutes,
            enabled = true,
            createdAtEpochMillis = now
        )
        write(readAll() + rule)
        return rule
    }

    @Synchronized fun setEnabled(id: String, enabled: Boolean): Boolean {
        val current = readAll()
        if (current.none { it.id == id }) return false
        write(current.map { if (it.id == id) it.copy(enabled = enabled) else it })
        return true
    }

    @Synchronized fun delete(id: String): Boolean {
        val current = readAll()
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return false
        write(next)
        return true
    }

    @Synchronized fun recordRun(id: String, at: Long, status: String, message: String): Boolean {
        require(at > 0L && status in setOf("completed", "failed", "blocked", "skipped"))
        val current = readAll()
        val rule = current.firstOrNull { it.id == id } ?: return false
        write(current.map {
            if (it.id == id) it.copy(lastRunEpochMillis = at, lastResult = "$status: ${message.take(450)}")
            else it
        })
        val events = readHistory()
        events.put(JSONObject().put("at", at).put("ruleId", rule.id).put("skillId", rule.skillId)
            .put("status", status).put("message", message.take(500)))
        while (events.length() > MAX_HISTORY_ROWS) events.remove(0)
        val cutoff = at - HISTORY_RETENTION_MILLIS
        val retained = JSONArray()
        for (index in 0 until events.length()) {
            val event = events.getJSONObject(index)
            if (event.optLong("at") >= cutoff) retained.put(event)
        }
        writeHistory(retained)
        return true
    }

    @Synchronized fun history(limit: Int = 100): List<OrionAutomationRunEvent> {
        require(limit in 1..500)
        val events = readHistory()
        return (maxOf(0, events.length() - limit) until events.length()).map { index ->
            val item = events.getJSONObject(index)
            OrionAutomationRunEvent(item.getLong("at"), item.getString("ruleId"), item.getString("skillId"),
                item.getString("status"), item.getString("message").take(500))
        }.reversed()
    }

    @Synchronized fun exportHistoryJsonl(limit: Int = 500): String =
        history(limit).joinToString("\\n", postfix = if (history(limit).isEmpty()) "" else "\\n") { event ->
            JSONObject().put("timestamp_ms", event.timestampEpochMillis).put("rule_id", event.ruleId)
                .put("skill_id", event.skillId).put("status", event.status).put("message", event.message).toString()
        }

    private fun readHistory(): JSONArray {
        val file = historyFile.baseFile
        if (!file.exists() && !File(file.path + ".bak").exists()) return JSONArray()
        listOf(file, File(file.path + ".bak")).filter { it.exists() }.forEach { candidate ->
            require(Files.isRegularFile(candidate.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(candidate.toPath()))
        }
        val text = historyFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        require(text.length <= MAX_HISTORY_CHARS)
        val events = JSONArray(text)
        require(events.length() <= MAX_HISTORY_ROWS)
        for (index in 0 until events.length()) {
            val item = events.getJSONObject(index)
            require(item.getLong("at") > 0L)
            require(item.getString("ruleId").matches(Regex("[a-f0-9-]{36}")))
            require(item.getString("skillId") in SCHEDULABLE_SKILLS)
            require(item.getString("status") in setOf("completed", "failed", "blocked", "skipped"))
            require(item.getString("message").length <= 500)
        }
        return events
    }

    private fun writeHistory(events: JSONArray) {
        require(events.length() <= MAX_HISTORY_ROWS)
        val output = historyFile.startWrite()
        try {
            output.write(events.toString().toByteArray(Charsets.UTF_8))
            historyFile.finishWrite(output)
        } catch (error: Exception) {
            historyFile.failWrite(output)
            throw error
        }
    }

    private fun readAll(): List<OrionStoredAutomation> {
        val file = atomicFile.baseFile
        val backup = File(file.path + ".bak")
        if (!file.exists() && !backup.exists()) return emptyList()
        listOf(file, backup).filter { it.exists() }.forEach { candidate ->
            require(Files.isRegularFile(candidate.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(candidate.toPath())) {
                "Fichier de routines non sûr."
            }
        }
        val text = atomicFile.openRead().bufferedReader(Charsets.UTF_8).use { reader ->
            val value = reader.readText()
            require(value.length <= MAX_FILE_CHARS) { "Fichier de routines trop volumineux." }
            value
        }
        val array = JSONArray(text)
        require(array.length() <= MAX_RULES) { "Trop de routines enregistrées." }
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val rule = OrionStoredAutomation(
                    id = item.getString("id"),
                    skillId = item.getString("skill"),
                    intervalMinutes = item.getLong("interval"),
                    enabled = item.getBoolean("enabled"),
                    createdAtEpochMillis = item.getLong("created"),
                    lastRunEpochMillis = if (item.isNull("lastRun")) null else item.getLong("lastRun"),
                    lastResult = item.optString("lastResult").take(500)
                )
                require(rule.id.matches(Regex("[a-f0-9-]{36}")) && rule.skillId in SCHEDULABLE_SKILLS)
                require(rule.intervalMinutes in 15L..(365L * 24L * 60L))
                require(rule.createdAtEpochMillis > 0L)
                require(rule.lastRunEpochMillis == null || rule.lastRunEpochMillis >= rule.createdAtEpochMillis)
                add(rule)
            }
        }.also { rules ->
            require(rules.map { it.id }.distinct().size == rules.size) { "Identifiants de routines dupliqués." }
        }
    }

    private fun write(rules: List<OrionStoredAutomation>) {
        require(rules.size <= MAX_RULES) { "Nombre maximal de routines atteint." }
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(JSONObject().apply {
                put("id", rule.id)
                put("skill", rule.skillId)
                put("interval", rule.intervalMinutes)
                put("enabled", rule.enabled)
                put("created", rule.createdAtEpochMillis)
                put("lastRun", rule.lastRunEpochMillis ?: JSONObject.NULL)
                put("lastResult", rule.lastResult.take(500))
            })
        }
        val output = atomicFile.startWrite()
        try {
            output.write(array.toString().toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            atomicFile.failWrite(output)
            throw error
        }
    }

    companion object {
        const val MAX_RULES = 32
        private const val MAX_FILE_CHARS = 64 * 1024
        private const val MAX_HISTORY_CHARS = 1024 * 1024
        private const val MAX_HISTORY_ROWS = 5000
        private const val HISTORY_RETENTION_MILLIS = 180L * 24 * 60 * 60 * 1000
        val SCHEDULABLE_SKILLS = setOf("device.status", "model.status")
    }
}
