package com.orion.assistant.core

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client strictement limité au service ORION Bridge local.
 * Aucun hôte distant, chemin libre ou commande shell n'est accepté.
 */
class TermuxBridgeClient(context: Context) {
    companion object {
        private const val BASE = "http://127.0.0.1:8765"
        private const val PREFS = "orion_termux_bridge"
        private const val TOKEN = "pairing_token"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val ALLOWED_TASKS = setOf("check_data_vault", "rebuild_knowledge_index")
    }
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()

    @Synchronized
    fun savePairingToken(token: String) {
        require(token.matches(Regex("[A-Za-z0-9_-]{32,160}"))) { "Jeton d'appairage invalide." }
        if (!prefs.edit().putString(TOKEN, token).commit()) {
            throw IOException("Impossible d'enregistrer le jeton d'appairage.")
        }
    }
    fun isPaired(): Boolean = !prefs.getString(TOKEN, null).isNullOrBlank()
    /** Ne supprime le jeton local qu'après confirmation de sa révocation côté serveur. */
    @Synchronized
    fun disconnect(): Boolean {
        if (prefs.getString(TOKEN, null).isNullOrBlank()) return true
        val remotelyRevoked = try {
            request("POST", "/v1/pairing/revoke", JSONObject().put("confirm", true), auth = true)
                .optBoolean("revoked", false)
        } catch (_: Exception) {
            false
        }
        // En cas de panne Termux, conserver le jeton permet de réessayer la révocation.
        if (!remotelyRevoked) return false
        return prefs.edit().remove(TOKEN).commit()
    }

    fun health(): JSONObject = request("GET", "/v1/health", null, false)
    fun capabilities(): JSONObject = request("GET", "/v1/capabilities", null)
    fun search(query: String): JSONObject {
        require(query.isNotBlank() && query.length <= 240)
        return request("POST", "/v1/search", JSONObject().put("query", query))
    }
    fun appendKnowledge(title: String, category: String, content: String, source: String? = null): JSONObject {
        require(title.isNotBlank() && content.isNotBlank() && content.length <= 100_000)
        return request("POST", "/v1/knowledge/append", JSONObject()
            .put("title", title.take(180)).put("category", category.take(48))
            .put("content", content).put("source", source ?: JSONObject.NULL))
    }
    fun inspectModels(): JSONObject = request("POST", "/v1/models/inspect", JSONObject())
    fun executeTask(taskId: String): JSONObject {
        require(taskId in ALLOWED_TASKS) { "Cette tâche n'est pas autorisée." }
        return request("POST", "/v1/tasks/execute", JSONObject().put("task_id", taskId))
    }

    private fun request(method: String, path: String, payload: JSONObject?, auth: Boolean = true): JSONObject {
        require(path in setOf(
            "/v1/health", "/v1/capabilities", "/v1/search", "/v1/knowledge/append",
            "/v1/tasks/execute", "/v1/models/inspect", "/v1/pairing/revoke"
        ) || path.matches(Regex("/v1/tasks/[A-Za-z0-9_-]{1,64}"))) { "Endpoint non autorisé." }
        val builder = Request.Builder().url(BASE + path).header("Accept", "application/json")
        if (auth) {
            val token = prefs.getString(TOKEN, null) ?: throw IOException("ORION Bridge n'est pas appairé.")
            builder.header("Authorization", "Bearer $token")
        }
        val body = payload?.toString()?.toRequestBody(JSON)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "{}".toRequestBody(JSON))
            else -> throw IOException("Méthode HTTP non autorisée.")
        }
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("ORION Bridge HTTP ${response.code}: ${raw.take(240)}")
            return JSONObject(raw)
        }
    }
}
