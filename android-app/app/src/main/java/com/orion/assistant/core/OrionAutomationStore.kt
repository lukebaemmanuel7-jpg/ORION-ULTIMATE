package com.orion.assistant.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class OrionStoredAutomation(
    val id: String,
    val skillId: String,
    val intervalMinutes: Long,
    val enabled: Boolean,
    val createdAtEpochMillis: Long,
    val lastRunEpochMillis: Long? = null,
    val lastResult: String = ""
)

/** Small durable local store. Only the two built-in, read-only status skills are schedulable. */
class OrionAutomationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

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

    @Synchronized fun recordRun(id: String, at: Long, result: String): Boolean {
        val current = readAll()
        if (current.none { it.id == id }) return false
        write(current.map {
            if (it.id == id) it.copy(lastRunEpochMillis = at, lastResult = result.take(500))
            else it
        })
        return true
    }

    private fun readAll(): List<OrionStoredAutomation> = runCatching {
        val array = JSONArray(prefs.getString(KEY_RULES, "[]") ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val rule = OrionStoredAutomation(
                    id = item.optString("id"),
                    skillId = item.optString("skill"),
                    intervalMinutes = item.optLong("interval"),
                    enabled = item.optBoolean("enabled"),
                    createdAtEpochMillis = item.optLong("created"),
                    lastRunEpochMillis = if (item.isNull("lastRun")) null else item.optLong("lastRun"),
                    lastResult = item.optString("lastResult").take(500)
                )
                if (rule.id.isNotBlank() && rule.skillId in SCHEDULABLE_SKILLS &&
                    rule.intervalMinutes in 15L..(365L * 24L * 60L) &&
                    rule.createdAtEpochMillis > 0L
                ) add(rule)
            }
        }.distinctBy { it.id }.take(MAX_RULES)
    }.getOrDefault(emptyList())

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
        check(prefs.edit().putString(KEY_RULES, array.toString()).commit()) {
            "Impossible d'enregistrer les routines ORION."
        }
    }

    companion object {
        const val PREFS = "orion_automation_store"
        const val KEY_RULES = "rules"
        const val MAX_RULES = 32
        val SCHEDULABLE_SKILLS = setOf("device.status", "model.status")
    }
}
