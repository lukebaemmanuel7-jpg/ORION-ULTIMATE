package com.orion.assistant.core

/** Bounded, in-memory multi-turn collection for the built-in typed skills. */
sealed class OrionSkillArgumentProgress {
    data class NeedInput(val skillId: String, val field: String, val question: String) : OrionSkillArgumentProgress()
    data class Ready(val skillId: String, val arguments: Map<String, String>) : OrionSkillArgumentProgress()
    data object Cancelled : OrionSkillArgumentProgress()
    data object Expired : OrionSkillArgumentProgress()
    data class Rejected(val reason: String) : OrionSkillArgumentProgress()
}

class OrionSkillArgumentCollector(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val timeoutMillis: Long = 120_000L
) {
    private data class Field(val key: String, val question: String, val validate: (String) -> Boolean)
    private data class Pending(
        val skillId: String,
        val fields: List<Field>,
        val arguments: LinkedHashMap<String, String>,
        val startedAt: Long
    )
    private var pending: Pending? = null

    @Synchronized fun hasPending(): Boolean = pending != null

    @Synchronized fun cancel() { pending = null }

    @Synchronized fun begin(skillId: String, supplied: Map<String, String> = emptyMap()): OrionSkillArgumentProgress {
        pending = null
        if (!skillId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")) || supplied.size > 16 ||
            supplied.any { (k, v) -> !k.matches(Regex("[a-z][a-z0-9_]{0,39}")) || v.length > 1200 }
        ) return OrionSkillArgumentProgress.Rejected("INVALID_ARGUMENTS")
        val fields = schema(skillId)
        if (fields == null) return OrionSkillArgumentProgress.Rejected("UNKNOWN_SKILL")
        val state = Pending(skillId, fields, LinkedHashMap(), nowMillis())
        pending = state
        for (field in fields) {
            val value = supplied[field.key]?.trim().orEmpty()
            if (value.isNotEmpty()) {
                if (!field.validate(value)) return reject("INVALID_${field.key.uppercase()}")
                state.arguments[field.key] = value
            }
        }
        return nextOrReady(state)
    }

    @Synchronized fun accept(answer: String): OrionSkillArgumentProgress {
        val state = pending ?: return OrionSkillArgumentProgress.Rejected("NO_PENDING_ARGUMENTS")
        if (nowMillis() < state.startedAt || nowMillis() - state.startedAt > timeoutMillis) {
            pending = null
            return OrionSkillArgumentProgress.Expired
        }
        val normalized = VoiceActivationPolicy.normalize(answer)
        if (normalized in setOf("annule", "annuler", "non", "stop", "cancel")) {
            pending = null
            return OrionSkillArgumentProgress.Cancelled
        }
        val field = state.fields.firstOrNull { it.key !in state.arguments }
            ?: return ready(state)
        val value = answer.trim().take(1200)
        if (value.isBlank() || !field.validate(value)) {
            return OrionSkillArgumentProgress.NeedInput(state.skillId, field.key, field.question)
        }
        state.arguments[field.key] = value
        return nextOrReady(state)
    }

    private fun nextOrReady(state: Pending): OrionSkillArgumentProgress {
        val next = state.fields.firstOrNull { it.key !in state.arguments }
        return if (next != null) OrionSkillArgumentProgress.NeedInput(state.skillId, next.key, next.question)
        else ready(state)
    }

    private fun ready(state: Pending): OrionSkillArgumentProgress {
        pending = null
        return OrionSkillArgumentProgress.Ready(state.skillId, state.arguments.toMap())
    }

    private fun reject(reason: String): OrionSkillArgumentProgress {
        pending = null
        return OrionSkillArgumentProgress.Rejected(reason)
    }

    private fun schema(skillId: String): List<Field>? {
        fun text(key: String, question: String, max: Int) =
            Field(key, question) { it.isNotBlank() && it.length <= max }
        return when (skillId) {
            "memory.search" -> listOf(text("query", "Que dois-je rechercher dans la mémoire ?", 240))
            "web.search" -> listOf(text("query", "Quel sujet dois-je rechercher sur le Web ?", 240))
            "reminder.create" -> listOf(
                text("title", "Quel est le titre du rappel ?", 180),
                Field("delay_minutes", "Dans combien de minutes dois-je te le rappeler ? (1 à 525600)", ::validDelay)
            )
            "reminder.cancel" -> listOf(
                Field("reminder_id", "Quel est l'identifiant exact du rappel à annuler ?", ::validPositiveId)
            )
            "memory.save_explicit" -> listOf(
                text("subject", "Quel est le sujet à mémoriser ?", 300),
                text("content", "Quel contenu exact dois-je enregistrer ?", 10_000)
            )
            "voice.speak" -> listOf(text("text", "Quel texte dois-je lire à voix haute ?", 2500))
            "app.open" -> listOf(
                Field("package_name", "Quel est le nom de paquet exact de l'application ?", ::validPackage)
            )
            "document.read_selected", "model.status", "device.status" -> emptyList()
            else -> null
        }
    }

    private fun validDelay(value: String): Boolean = value.toLongOrNull()?.let { it in 1L..525_600L } == true
    private fun validPositiveId(value: String): Boolean = value.toIntOrNull()?.let { it > 0 } == true
    private fun validPackage(value: String): Boolean =
        value.length <= 180 && value.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))
}
