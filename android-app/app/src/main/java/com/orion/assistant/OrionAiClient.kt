package com.orion.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object OrionAiClient {
    data class Turn(val role: String, val content: String)
    data class Result(val answer: String, val action: JSONObject?)

    fun respond(endpoint: String, model: String, apiKey: String, turns: List<Turn>): Result {
        require(endpoint.startsWith("https://") || endpoint.startsWith("http://127.0.0.1") ||
            endpoint.startsWith("http://localhost")) {
            "Utilise HTTPS. HTTP est autorisé uniquement pour un moteur local sur l'appareil."
        }
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            turns.forEach { messages.put(JSONObject().put("role", it.role).put("content", it.content)) }
            val body = JSONObject().put("model", model).put("messages", messages)
                .put("temperature", 0.35)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("Erreur HTTP $$code : $${raw.take(240)}")
            val content = JSONObject(raw).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content").trim()
            return parse(content)
        } finally { connection.disconnect() }
    }

    private fun parse(content: String): Result {
        val cleaned = content.removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        return try {
            val json = JSONObject(cleaned)
            val answer = json.optString("answer", "Action reçue.")
            val action = json.optJSONObject("action")
            Result(answer, action)
        } catch (_: Exception) { Result(content, null) }
    }

    private const val SYSTEM_PROMPT = """
Tu es ORION, assistant intelligent francophone intégré à Android. Comprends l'intention, tiens compte de l'historique, explique clairement et demande une précision si nécessaire.
Réponds TOUJOURS en JSON valide avec exactement les clés "answer" (texte) et "action" (objet ou null).
N'invente jamais une action exécutée. Tu peux demander une action uniquement avec ces formats:
{"type":"open_app","app":"nom visible de l'application"}
{"type":"open_settings","target":"wifi|bluetooth|system"}
Pour toute autre demande, action=null et donne une réponse utile. Les actions sont contrôlées localement par l'application; ne demande jamais de désactiver la sécurité ou d'accorder des permissions sans nécessité.
"""
}
