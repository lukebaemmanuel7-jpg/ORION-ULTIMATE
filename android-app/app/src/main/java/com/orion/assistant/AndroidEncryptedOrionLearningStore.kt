package com.orion.assistant

import com.orion.assistant.core.OrionAnswerAssessment
import com.orion.assistant.core.OrionFlashcard
import com.orion.assistant.core.OrionLearningProgress
import org.json.JSONArray
import org.json.JSONObject

private object AndroidOrionLearningStoreLock { val lock = Any() }

/** Encrypted persistence for the current revision deck and its answer assessments. */
class AndroidEncryptedOrionLearningStore(
    private val preferences: AndroidEncryptedOrionPreferences,
    private val maxCards: Int = 200
) {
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
        preferences.putString(CARDS_KEY, array.toString())
        preferences.putString(ASSESSMENTS_KEY, "{}")
    }

    fun loadDeck(): List<OrionFlashcard> = synchronized(AndroidOrionLearningStoreLock.lock) {
        val array = JSONArray(preferences.getString(CARDS_KEY, "[]") ?: "[]")
        require(array.length() <= maxCards) { "Le paquet de révision dépasse la limite autorisée." }
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            OrionFlashcard(
                id = item.getString("id"),
                question = item.getString("question"),
                answer = item.getString("answer"),
                source = if (item.isNull("source")) null else item.getString("source")
            )
        }
    }

    fun saveAssessment(cardId: String, assessment: OrionAnswerAssessment) =
        synchronized(AndroidOrionLearningStoreLock.lock) {
            require(loadDeck().any { it.id == cardId }) { "Cette fiche ne fait pas partie du paquet actif." }
            require(assessment.scorePercent in 0..100)
            require(assessment.matchedConcepts.size <= 24 && assessment.missingConcepts.size <= 24)
            require((assessment.matchedConcepts + assessment.missingConcepts).all { it.length <= 100 })
            require(assessment.feedback.length <= 1_000)
            val assessments = JSONObject(preferences.getString(ASSESSMENTS_KEY, "{}") ?: "{}")
            assessments.put(
                cardId,
                JSONObject()
                    .put("score", assessment.scorePercent)
                    .put("matched", JSONArray(assessment.matchedConcepts))
                    .put("missing", JSONArray(assessment.missingConcepts))
                    .put("feedback", assessment.feedback)
            )
            preferences.putString(ASSESSMENTS_KEY, assessments.toString())
        }

    fun loadAssessments(): Map<String, OrionAnswerAssessment> =
        synchronized(AndroidOrionLearningStoreLock.lock) {
            val validIds = loadDeck().mapTo(mutableSetOf()) { it.id }
            val stored = JSONObject(preferences.getString(ASSESSMENTS_KEY, "{}") ?: "{}")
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

    fun progress(engine: com.orion.assistant.core.OrionPedagogyEngine): OrionLearningProgress =
        engine.progress(loadDeck(), loadAssessments())

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }

    private companion object {
        const val CARDS_KEY = "learning.deck.v1"
        const val ASSESSMENTS_KEY = "learning.assessments.v1"
    }
}
