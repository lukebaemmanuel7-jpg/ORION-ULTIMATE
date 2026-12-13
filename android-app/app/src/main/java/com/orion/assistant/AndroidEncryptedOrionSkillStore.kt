package com.orion.assistant

import com.orion.assistant.core.OrionManagedSkillDefinition
import com.orion.assistant.core.OrionSkillState
import com.orion.assistant.core.OrionSkillStep
import com.orion.assistant.core.OrionSkillStore
import org.json.JSONArray
import org.json.JSONObject

/** Versioned skill definitions stored inside the existing Keystore-encrypted preferences envelope. */
private object AndroidOrionSkillStoreLock { val lock = Any() }

class AndroidEncryptedOrionSkillStore(
    private val preferences: AndroidEncryptedOrionPreferences,
    private val preferenceKey: String = "skills.registry.v1",
    private val maxDefinitions: Int = 200
) : OrionSkillStore {
    init {
        require(preferenceKey.isNotBlank() && preferenceKey.length <= 128)
        require(maxDefinitions in 1..1_000)
    }

    override fun find(id: String, version: Int): OrionManagedSkillDefinition? =
        synchronized(AndroidOrionSkillStoreLock.lock) {
            readDefinitions().firstOrNull { it.id == id && it.version == version }
        }

    override fun latest(id: String): OrionManagedSkillDefinition? =
        synchronized(AndroidOrionSkillStoreLock.lock) {
            readDefinitions().filter { it.id == id }.maxByOrNull { it.version }
        }

    override fun list(): List<OrionManagedSkillDefinition> =
        synchronized(AndroidOrionSkillStoreLock.lock) { readDefinitions() }

    override fun save(definition: OrionManagedSkillDefinition) = synchronized(AndroidOrionSkillStoreLock.lock) {
        validate(definition)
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

    private fun validate(definition: OrionManagedSkillDefinition) {
        require(definition.id.matches(Regex("[a-z][a-z0-9_-]{1,47}")))
        require(definition.version > 0)
        require(definition.title.isNotBlank() && definition.title.length <= 120)
        require(definition.description.isNotBlank() && definition.description.length <= 1_000)
        require(definition.steps.size in 1..12)
        require(definition.createdAtMillis > 0L)
        require(definition.steps.all { step ->
            step.capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")) &&
                !step.capabilityId.startsWith("skills.") &&
                step.arguments.size <= 16 &&
                step.arguments.all { (key, value) ->
                    key.isNotBlank() && key.length <= 128 && value.length <= 2_048
                }
        })
    }

    private fun readDefinitions(): List<OrionManagedSkillDefinition> {
        val raw = preferences.getString(preferenceKey, "[]") ?: "[]"
        val array = JSONArray(raw)
        require(array.length() <= maxDefinitions) { "Le registre de compétences dépasse la limite." }
        val definitions = (0 until array.length()).map { index ->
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
            OrionManagedSkillDefinition(
                id = item.getString("id"),
                version = item.getInt("version"),
                title = item.getString("title"),
                description = item.getString("description"),
                steps = steps,
                state = OrionSkillState.valueOf(item.getString("state")),
                createdAtMillis = item.getLong("createdAtMillis")
            ).also(::validate)
        }
        require(definitions.map { it.id to it.version }.distinct().size == definitions.size) {
            "Le registre contient des versions dupliquées."
        }
        return definitions
    }

    private fun writeDefinitions(definitions: List<OrionManagedSkillDefinition>) {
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
        val encoded = array.toString()
        require(encoded.length <= MAX_REGISTRY_CHARACTERS) {
            "Le registre de compétences dépasse la taille autorisée."
        }
        preferences.putString(preferenceKey, encoded)
    }

    private companion object {
        const val MAX_REGISTRY_CHARACTERS = 1_000_000
    }
}
