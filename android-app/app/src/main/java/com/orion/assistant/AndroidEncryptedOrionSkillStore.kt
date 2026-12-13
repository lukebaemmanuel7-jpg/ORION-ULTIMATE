package com.orion.assistant

import com.orion.assistant.core.OrionSkillDefinition
import com.orion.assistant.core.OrionSkillState
import com.orion.assistant.core.OrionSkillStep
import com.orion.assistant.core.OrionSkillStore
import org.json.JSONArray
import org.json.JSONObject

/** Versioned skill definitions stored inside the existing Keystore-encrypted preferences envelope. */
class AndroidEncryptedOrionSkillStore(
    private val preferences: AndroidEncryptedOrionPreferences,
    private val preferenceKey: String = "skills.registry.v1",
    private val maxDefinitions: Int = 200
) : OrionSkillStore {
    init {
        require(preferenceKey.isNotBlank() && preferenceKey.length <= 128)
        require(maxDefinitions in 1..1_000)
    }

    @Synchronized
    override fun find(id: String, version: Int): OrionSkillDefinition? =
        readDefinitions().firstOrNull { it.id == id && it.version == version }

    @Synchronized
    override fun latest(id: String): OrionSkillDefinition? =
        readDefinitions().filter { it.id == id }.maxByOrNull { it.version }

    @Synchronized
    override fun list(): List<OrionSkillDefinition> = readDefinitions()

    @Synchronized
    override fun save(definition: OrionSkillDefinition) {
        val definitions = readDefinitions().toMutableList()
        val index = definitions.indexOfFirst {
            it.id == definition.id && it.version == definition.version
        }
        if (index >= 0) {
            definitions[index] = definition
        } else {
            require(definitions.size < maxDefinitions) {
                "Le registre de compétences a atteint sa limite."
            }
            definitions += definition
        }
        writeDefinitions(definitions)
    }

    private fun readDefinitions(): List<OrionSkillDefinition> {
        val raw = preferences.getString(preferenceKey, "[]") ?: "[]"
        val array = JSONArray(raw)
        require(array.length() <= maxDefinitions) { "Le registre de compétences dépasse la limite." }
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val stepsJson = item.getJSONArray("steps")
            val steps = (0 until stepsJson.length()).map { stepIndex ->
                val step = stepsJson.getJSONObject(stepIndex)
                val argumentsJson = step.getJSONObject("arguments")
                val arguments = buildMap {
                    val keys = argumentsJson.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, argumentsJson.getString(key))
                    }
                }
                OrionSkillStep(step.getString("capabilityId"), arguments)
            }
            OrionSkillDefinition(
                id = item.getString("id"),
                version = item.getInt("version"),
                title = item.getString("title"),
                description = item.getString("description"),
                steps = steps,
                state = OrionSkillState.valueOf(item.getString("state")),
                createdAtMillis = item.getLong("createdAtMillis")
            )
        }
    }

    private fun writeDefinitions(definitions: List<OrionSkillDefinition>) {
        val array = JSONArray()
        definitions.forEach { definition ->
            val steps = JSONArray()
            definition.steps.forEach { step ->
                val arguments = JSONObject()
                step.arguments.toSortedMap().forEach { (key, value) ->
                    arguments.put(key, value)
                }
                steps.put(
                    JSONObject()
                        .put("capabilityId", step.capabilityId)
                        .put("arguments", arguments)
                )
            }
            array.put(
                JSONObject()
                    .put("id", definition.id)
                    .put("version", definition.version)
                    .put("title", definition.title)
                    .put("description", definition.description)
                    .put("state", definition.state.name)
                    .put("createdAtMillis", definition.createdAtMillis)
                    .put("steps", steps)
            )
        }
        preferences.putString(preferenceKey, array.toString())
    }
}
