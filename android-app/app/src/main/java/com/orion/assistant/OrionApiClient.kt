package com.orion.assistant

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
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
