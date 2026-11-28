package com.orion.assistant

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

class OrionApiClient(baseUrl: String) {
    private val base = baseUrl.trim().trimEnd('/')
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class Reply(val text: String, val status: Int)

    @Throws(IOException::class)
    fun login(username: String, password: String): String {
        val body = JSONObject().put("username", username).put("password", password)
        val request = Request.Builder().url("$base/auth/login")
            .post(body.toString().toRequestBody(jsonType)).build()
        http.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Connexion refusée (${response.code}).")
            return JSONObject(payload).getString("access_token")
        }
    }

    @Throws(IOException::class)
    fun chat(token: String, message: String): Reply {
        val body = JSONObject().put("message", message).put("client", "android-3.0")
        val request = Request.Builder().url("$base/chat")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody(jsonType)).build()
        http.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw IOException(json.optString("error", "Erreur serveur (${response.code})."))
            return Reply(json.optString("reply", "Réponse vide du serveur."), response.code)
        }
    }


    /** Export authentifié des souvenirs personnels Termux (sans historique de chat). */
    @Throws(IOException::class)
    fun exportMemories(token: String, limit: Int = 500): JSONArray {
        val body = JSONObject().put("limit", limit.coerceIn(1, 500))
        val request = Request.Builder().url("$base/memory/export")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody(jsonType)).build()
        http.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw IOException(json.optString("error", "Export mémoire refusé (${response.code})."))
            return json.optJSONArray("memories") ?: JSONArray()
        }
    }

    /** Importe par petits lots pour respecter la limite JSON de l'API locale. */
    @Throws(IOException::class)
    fun importMemories(token: String, memories: JSONArray): Int {
        var processed = 0
        var offset = 0
        while (offset < memories.length()) {
            val batch = JSONArray()
            val end = minOf(offset + 8, memories.length())
            for (index in offset until end) batch.put(memories.getJSONObject(index))
            val body = JSONObject().put("memories", batch)
            val request = Request.Builder().url("$base/memory/import")
                .header("Authorization", "Bearer $token")
                .post(body.toString().toRequestBody(jsonType)).build()
            http.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
                if (!response.isSuccessful) {
                    throw IOException(json.optString("error", "Import mémoire refusé (${response.code})."))
                }
                processed += json.optInt("processed", batch.length())
            }
            offset = end
        }
        return processed
    }


    /** Export authentifié de la base de connaissances Termux. */
    @Throws(IOException::class)
    fun exportKnowledge(token: String, limit: Int = 500): JSONArray {
        val body = JSONObject().put("limit", limit.coerceIn(1, 500))
        val request = Request.Builder().url("$base/knowledge/export")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody(jsonType)).build()
        http.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw IOException(json.optString("error", "Export connaissances refusé (${response.code})."))
            return json.optJSONArray("knowledge") ?: JSONArray()
        }
    }

    /** Fusionne les connaissances par lots de huit pour rester sous la limite API. */
    @Throws(IOException::class)
    fun importKnowledge(token: String, knowledge: JSONArray): Int {
        var processed = 0
        var offset = 0
        while (offset < knowledge.length()) {
            val batch = JSONArray()
            val end = minOf(offset + 8, knowledge.length())
            for (index in offset until end) batch.put(knowledge.getJSONObject(index))
            val body = JSONObject().put("knowledge", batch)
            val request = Request.Builder().url("$base/knowledge/import")
                .header("Authorization", "Bearer $token")
                .post(body.toString().toRequestBody(jsonType)).build()
            http.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
                if (!response.isSuccessful) {
                    throw IOException(json.optString("error", "Import connaissances refusé (${response.code})."))
                }
                processed += json.optInt("processed", batch.length())
            }
            offset = end
        }
        return processed
    }

    @Throws(IOException::class)
    fun health(): JSONObject {
        val request = Request.Builder().url("$base/health").get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Serveur indisponible (${response.code}).")
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    @Throws(IOException::class)
    fun logout(token: String) {
        val request = Request.Builder().url("$base/auth/logout")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonType)).build()
        http.newCall(request).execute().use { response ->
            // Lire le corps avant de fermer la socket évite le BrokenPipe côté serveur.
            response.body?.string()
            if (!response.isSuccessful && response.code != 401) {
                throw IOException("Déconnexion incomplète (${response.code}).")
            }
        }
    }
}
