package com.orion.assistant

import com.orion.assistant.core.OrionAnswerAssessment
import com.orion.assistant.core.OrionFlashcard
import com.orion.assistant.core.OrionLearningProgress
import com.orion.assistant.core.OrionLearningProgressRepository
import com.orion.assistant.core.OrionPedagogyEngine
import org.json.JSONArray
import org.json.JSONObject

private object AndroidOrionLearningStoreLock { val lock = Any() }

/** Encrypted, atomic persistence for the active revision deck and its assessments. */
class AndroidEncryptedOrionLearningStore(
    private val preferences: AndroidEncryptedOrionPreferences,
    private val maxCards: Int = 200
) : OrionLearningProgressRepository {
    init {
        require(maxCards in 1..500)
    }

    fun saveDeck(cards: List<OrionFlashcard>) = synchronized(AndroidOrionLearningStoreLock.lock) {
        require(cards.size <= maxCards) { "Le paquet de révision dépasse la limite autorisée." }
        require(cards.map { it.id }.distinct().size == cards.size) { "Identifiants de fiches dupliqués." }
        val array = JSONArray()
        cards.forEach { card ->
            require(card.id.isNotBlank() && card.id.length <= 120)
            require(card.question.isNotBlank() && card.question.length <= 4_000)
            require(card.answer.isNotBlank() && card.answer.length <= 4_000)
            require(card.source == null || card.source.length <= 2_048)
            array.put(
                JSONObject()
                    .put("id", card.id)
                    .put("question", card.question)
                    .put("answer", card.answer)
                    .put("source", card.source ?: JSONObject.NULL)
            )
        }
        val state = JSONObject()
            .put("cards", array)
            .put("assessments", JSONObject())
        preferences.putString(STATE_KEY, state.toString())
    }

    override fun loadDeck(): List<OrionFlashcard> = synchronized(AndroidOrionLearningStoreLock.lock) {
        decodeCards(readState())
    }

    override fun upsertDeck(cards: List<OrionFlashcard>) =
        synchronized(AndroidOrionLearningStoreLock.lock) {
            require(cards.size <= maxCards) { "Le paquet de révision dépasse la limite autorisée." }
            require(cards.map { it.id }.distinct().size == cards.size) {
                "Identifiants de fiches dupliqués."
            }
            val state = readState()
            val merged = linkedMapOf<String, OrionFlashcard>()
            decodeCards(state).forEach { merged[it.id] = it }
            cards.forEach { card ->
                require(card.id.isNotBlank() && card.id.length <= 120)
                require(card.question.isNotBlank() && card.question.length <= 4_000)
                require(card.answer.isNotBlank() && card.answer.length <= 4_000)
                require(card.source == null || card.source.length <= 2_048)
                merged[card.id] = card
            }
            val retained = merged.values.toList().takeLast(maxCards)
            val retainedIds = retained.mapTo(mutableSetOf()) { it.id }
            val previousAssessments = state.optJSONObject("assessments") ?: JSONObject()
            val assessments = JSONObject()
            val keys = previousAssessments.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                if (id in retainedIds) assessments.put(id, previousAssessments.get(id))
            }
            val array = JSONArray()
            retained.forEach { card ->
                array.put(
                    JSONObject()
                        .put("id", card.id)
                        .put("question", card.question)
                        .put("answer", card.answer)
                        .put("source", card.source ?: JSONObject.NULL)
                )
            }
            state.put("cards", array)
            state.put("assessments", assessments)
            preferences.putString(STATE_KEY, state.toString())
        }

    override fun saveAssessment(cardId: String, assessment: OrionAnswerAssessment) =
        synchronized(AndroidOrionLearningStoreLock.lock) {
            val state = readState()
            require(decodeCards(state).any { it.id == cardId }) {
                "Cette fiche ne fait pas partie du paquet actif."
            }
            require(assessment.scorePercent in 0..100)
            require(assessment.matchedConcepts.size <= 24 && assessment.missingConcepts.size <= 24)
            require((assessment.matchedConcepts + assessment.missingConcepts).all { it.length <= 100 })
            require(assessment.feedback.length <= 1_000)
            val assessments = state.optJSONObject("assessments") ?: JSONObject()
            assessments.put(
                cardId,
                JSONObject()
                    .put("score", assessment.scorePercent)
                    .put("matched", JSONArray(assessment.matchedConcepts))
                    .put("missing", JSONArray(assessment.missingConcepts))
                    .put("feedback", assessment.feedback)
            )
            state.put("assessments", assessments)
            preferences.putString(STATE_KEY, state.toString())
        }

    override fun loadAssessments(): Map<String, OrionAnswerAssessment> =
        synchronized(AndroidOrionLearningStoreLock.lock) {
            val state = readState()
            val validIds = decodeCards(state).mapTo(mutableSetOf()) { it.id }
            val stored = state.optJSONObject("assessments") ?: JSONObject()
            buildMap {
                val keys = stored.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    if (id !in validIds) continue
                    val item = stored.getJSONObject(id)
                    val matched = item.getJSONArray("matched").toStringList()
                    val missing = item.getJSONArray("missing").toStringList()
                    val score = item.getInt("score")
                    require(score in 0..100)
                    put(
                        id,
                        OrionAnswerAssessment(
                            scorePercent = score,
                            matchedConcepts = matched.take(24),
                            missingConcepts = missing.take(24),
                            feedback = item.getString("feedback").take(1_000)
                        )
                    )
                }
            }
        }

    fun progress(engine: OrionPedagogyEngine): OrionLearningProgress =
        engine.progress(loadDeck(), loadAssessments())

    private fun readState(): JSONObject =
        JSONObject(preferences.getString(STATE_KEY, "{}") ?: "{}")

    private fun decodeCards(state: JSONObject): List<OrionFlashcard> {
        val array = state.optJSONArray("cards") ?: JSONArray()
        require(array.length() <= maxCards) { "Le paquet de révision dépasse la limite autorisée." }
        val cards = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            OrionFlashcard(
                id = item.getString("id"),
                question = item.getString("question"),
                answer = item.getString("answer"),
                source = if (item.isNull("source")) null else item.getString("source")
            )
        }
        require(cards.map { it.id }.distinct().size == cards.size) {
            "Le paquet de révision contient des identifiants dupliqués."
        }
        return cards
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }

    private companion object {
        const val STATE_KEY = "learning.state.v1"
    }
}
