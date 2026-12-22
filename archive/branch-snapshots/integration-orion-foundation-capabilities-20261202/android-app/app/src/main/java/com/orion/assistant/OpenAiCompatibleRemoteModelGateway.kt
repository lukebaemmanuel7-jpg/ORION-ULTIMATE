package com.orion.assistant

import com.orion.assistant.core.OrionConversationTurn
import com.orion.assistant.core.OrionModelGateway
import com.orion.assistant.core.OrionModelRequest
import com.orion.assistant.core.OrionModelResult
import com.orion.assistant.core.OrionRemoteModelEndpointPolicy
import com.orion.assistant.core.OrionTurnRole
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Optional OpenAI-compatible remote adapter. Secrets are supplied just-in-time and never logged. */
class OpenAiCompatibleRemoteModelGateway(
    endpoint: String,
    private val model: String,
    private val apiKeyProvider: () -> String?
) : OrionModelGateway {
    private val baseUrl = OrionRemoteModelEndpointPolicy.normalize(endpoint)
    init { require(model.isNotBlank() && model.length <= 160) { "Nom de modèle distant invalide." } }

    override fun generate(request: OrionModelRequest): OrionModelResult? {
        val key = apiKeyProvider()?.trim()?.takeIf { it.length in 12..8_192 } ?: return null
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt(request)))
        request.conversation.takeLast(8).forEach { turn ->
            messages.put(JSONObject().put("role", if (turn.role == OrionTurnRole.USER) "user" else "assistant")
                .put("content", turn.content.take(1_200)))
        }
        messages.put(JSONObject().put("role", "user").put("content", request.userMessage.take(4_000)))
        val payload = JSONObject().put("model", model).put("messages", messages)
            .put("temperature", 0.35).put("max_tokens", 700).put("stream", false)
        val path = if (baseUrl.endsWith("/v1")) "/chat/completions" else "/v1/chat/completions"
        val connection = runCatching { (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 8_000
            readTimeout = 45_000
            useCaches = false
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $key")
        } }.getOrNull() ?: return null
        return try {
            connection.outputStream.use { output -> output.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) return null
            val response = JSONObject(readBounded(connection.inputStream, 1_048_576))
            val message = response.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return null
            val answer = message.optString("content").trim().take(12_000)
            if (answer.isBlank()) null else OrionModelResult(answer, "Remote / OpenAI-compatible", model)
        } catch (_: Exception) { null }
        finally { connection.disconnect() }
    }

    private fun systemPrompt(request: OrionModelRequest): String = buildString {
        append("Tu es O.R.I.O.N., assistant personnel numérique. Réponds en français, avec précision. ")
        append("N'invente pas de faits, de sources ni d'actions. Distingue faits, déductions et hypothèses.\n")
        request.memories.take(3).forEach { append("\n[MÉMOIRE] ").append(it.title.take(100)).append(": ").append(it.content.take(350)) }
        request.knowledge.take(5).forEach {
            append("\n[CONNAISSANCE] ").append(it.title.take(120)).append(": ").append(it.content.take(500))
            it.source?.let { source -> append(" (source : ").append(source.take(300)).append(")") }
        }
        request.instructions.take(8).forEach { append("\n[DIRECTIVE ORION] ").append(it.take(2_000)) }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): String = input.use { stream ->
        val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8_192); var total = 0
        while (true) { val count = stream.read(buffer); if (count < 0) break; total += count
            require(total <= maxBytes) { "Réponse distante trop volumineuse." }; output.write(buffer, 0, count) }
        output.toString(Charsets.UTF_8.name())
    }
}