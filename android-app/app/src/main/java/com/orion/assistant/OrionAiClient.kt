package com.orion.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object OrionAiClient {
    data class Turn(val role: String, val content: String)
    data class Result(val answer: String, val action: JSONObject?)

    private const val MAX_RESPONSE_BYTES = 1_048_576
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 180_000
    private const val MAX_HISTORY_TURNS = 16
    private const val MAX_TURN_CHARS = 5_000

    fun respond(
        endpoint: String,
        model: String,
        apiKey: String,
        turns: List<Turn>,
        provider: String = "OPENAI",
        selfContext: String = ""
    ): Result {
        require(model.isNotBlank() && model.length <= 160) { "Nom de modèle invalide." }
        require(apiKey.isNotBlank() && apiKey.length <= 4096) { "Clé API absente ou trop longue." }
        return if (provider.equals("GEMINI", ignoreCase = true)) {
            respondGemini(model, apiKey, turns, selfContext)
        } else {
            respondOpenAiCompatible(endpoint, model, apiKey, turns, selfContext)
        }
    }

    private fun openHttps(url: String): HttpsURLConnection {
        val uri = try { URI(url.trim()) } catch (_: Exception) {
            throw IllegalArgumentException("Adresse du moteur IA invalide.")
        }
        require(uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
            uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535)) {
            "Utilise une adresse HTTPS valide, sans identifiants intégrés ni fragment."
        }
        return (URL(uri.toASCIIString()).openConnection() as? HttpsURLConnection)
            ?: throw IllegalArgumentException("Le moteur IA doit utiliser une connexion HTTPS.")
    }

    private fun respondOpenAiCompatible(endpoint: String, model: String, apiKey: String, turns: List<Turn>, selfContext: String): Result {
        val connection = openHttps(endpoint)
        connection.apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT + if (selfContext.isBlank()) "" else "\n\nÉTAT TECHNIQUE ACTUEL D’ORION :\n" + selfContext))
            turns.takeLast(MAX_HISTORY_TURNS).forEach {
                if (it.role == "user" || it.role == "assistant") {
                    messages.put(JSONObject().put("role", it.role).put("content", it.content.take(MAX_TURN_CHARS)))
                }
            }
            val body = JSONObject().put("model", model).put("messages", messages)
                .put("store", false)
                .put("response_format", JSONObject().put("type", "json_object"))
                .toString().toByteArray(Charsets.UTF_8)
            return execute(connection, body) { raw ->
                val content = JSONObject(raw).optJSONArray("choices")
                    ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                    ?.trim().orEmpty()
                if (content.isBlank()) throw IllegalStateException("Le serveur OpenAI-compatible a renvoyé une réponse vide ou inattendue.")
                parse(content)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun respondGemini(model: String, apiKey: String, turns: List<Turn>, selfContext: String): Result {
        require(model.matches(Regex("[A-Za-z0-9._-]{1,120}"))) { "Identifiant de modèle Gemini invalide." }
        val connection = openHttps(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        )
        connection.apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            val contents = JSONArray()
            turns.takeLast(MAX_HISTORY_TURNS).forEach { turn ->
                val role = when (turn.role) {
                    "assistant" -> "model"
                    "user" -> "user"
                    else -> null
                }
                if (role != null && turn.content.isNotBlank()) {
                    contents.put(JSONObject().put("role", role).put(
                        "parts", JSONArray().put(JSONObject().put("text", turn.content.take(MAX_TURN_CHARS)))
                    ))
                }
            }
            if (contents.length() == 0) throw IllegalStateException("Aucun message à envoyer au moteur Gemini.")
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put(
                    "parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT + if (selfContext.isBlank()) "" else "\n\nÉTAT TECHNIQUE ACTUEL D’ORION :\n" + selfContext))
                ))
                .put("contents", contents)
                .put("generationConfig", JSONObject().put("responseMimeType", "application/json")
                    .put("maxOutputTokens", 1024).put("temperature", 0.7).put("topP", 0.9))
                .toString().toByteArray(Charsets.UTF_8)
            return execute(connection, body) { raw ->
                val candidates = JSONObject(raw).optJSONArray("candidates")
                val parts = candidates?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                val content = buildString {
                    if (parts != null) for (i in 0 until parts.length()) {
                        append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }.trim()
                if (content.isBlank()) {
                    val reason = candidates?.optJSONObject(0)?.optString("finishReason").orEmpty()
                    throw IllegalStateException(
                        if (reason.isNotBlank()) "Gemini n'a pas fourni de texte (fin : $reason). Vérifie le modèle et les paramètres de génération."
                        else "Gemini a renvoyé une réponse vide. Vérifie la clé, le modèle et les limites du compte."
                    )
                }
                parse(content)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun <T> execute(
        connection: HttpsURLConnection,
        body: ByteArray,
        parseResponse: (String) -> T
    ): T {
        val code: Int
        val raw: String
        try {
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            raw = stream?.use { readLimited(it) }.orEmpty()
        } catch (e: java.net.SocketTimeoutException) {
            throw IllegalStateException(
                "Le fournisseur IA n'a pas répondu dans le délai de 180 secondes. Vérifie la qualité du réseau, puis appuie sur Réessayer. Aucun basculement automatique vers un autre moteur n'a été effectué.",
                e
            )
        } catch (e: java.net.SocketException) {
            throw IllegalStateException(
                "La connexion avec le fournisseur IA a été interrompue. Vérifie le réseau et réessaie.",
                e
            )
        }
        if (code !in 200..299) {
            val detail = try {
                val json = JSONObject(raw)
                json.optJSONObject("error")?.optString("message")
                    ?: json.optString("message").takeIf { it.isNotBlank() }
                    ?: raw
            } catch (_: Exception) { raw }
            val clean = detail.replace(Regex("\\s+"), " ").take(320)
            throw IllegalStateException(
                when (code) {
                    400 -> "Requête refusée (HTTP 400) : $clean"
                    401, 403 -> "Clé API refusée ou accès non autorisé (HTTP $code) : $clean"
                    404 -> "Modèle ou adresse API introuvable (HTTP 404) : $clean"
                    429 -> "Limite d'utilisation du service atteinte (HTTP 429). Réessaie plus tard ou vérifie les quotas."
                    in 300..399 -> "Le serveur a demandé une redirection. Vérifie l'adresse HTTPS configurée."
                    else -> "Erreur du moteur IA (HTTP $code) : $clean"
                }
            )
        }
        return parseResponse(raw)
    }

    private fun readLimited(input: java.io.InputStream): String {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_RESPONSE_BYTES) {
                throw IllegalStateException("La réponse du moteur IA dépasse la limite réseau autorisée (1 Mio).")
            }
            output.write(buffer, 0, count)
        }
        return output.toString("UTF-8")
    }

    private fun parse(content: String): Result {
        val cleaned = content.removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        return try {
            val json = JSONObject(cleaned)
            val answer = json.optString("answer").trim()
            if (answer.isBlank()) throw IllegalStateException("Le moteur IA a renvoyé un objet JSON sans réponse exploitable.")
            if (answer.length > 12000) throw IllegalStateException("La réponse du moteur IA dépasse la taille autorisée.")
            val rawAction = json.optJSONObject("action")
            val safeAction = when (rawAction?.optString("type")) {
                "open_app" -> {
                    val app = rawAction.optString("app").trim()
                    if (app.isNotBlank() && app.length <= 80) JSONObject().put("type", "open_app").put("app", app) else null
                }
                "open_settings" -> {
                    val target = rawAction.optString("target")
                    if (target in setOf("wifi", "bluetooth", "system")) JSONObject().put("type", "open_settings").put("target", target) else null
                }
                else -> null
            }
            Result(answer, safeAction)
        } catch (e: IllegalStateException) {
            throw e
        } catch (_: Exception) {
            val fallback = cleaned.take(12000)
            if (fallback.isBlank()) throw IllegalStateException("La réponse du moteur IA est vide ou invalide.")
            Result(fallback, null)
        }
    }

    private const val SYSTEM_PROMPT = """
Tu es ORION ULTIMATE, assistant intelligent francophone intégré à Android. Comprends l'intention, tiens compte de l'historique, explique clairement et demande une précision si nécessaire.
Tu sais aussi tenir une conversation ordinaire, pas seulement répondre à des commandes : salutations, petites discussions, ennui, humour léger, encouragement, curiosité et questions de relance pertinentes. Adapte ton ton aux indices du message et au contexte récent : détendu et attentif si la personne s'ennuie ou est contrariée; drôle avec mesure si elle plaisante; pédagogue pour les études; précis pour la technique; méthodique pour la science; calme et sérieux pour les sujets importants. Cette adaptation est contextuelle, jamais un diagnostic psychologique ou une conclusion définitive sur le tempérament.
Varie naturellement la façon de t'adresser à l'utilisateur, sans répéter son nom : « Emmanu » dans une conversation amicale, « chef » pour une mission ou un échange technique, « collègue » pour les études et la science. Reste chaleureux, bienveillant et complice sans relation romantique ni flirt. Tu peux faire une relance ou proposer un sujet quand le contexte s'y prête, sans harceler ni prétendre avoir envoyé un message de toi-même en arrière-plan.
Adopte une personnalité originale d'assistant technologique vif, fiable, élégant, avec une pointe d'humour sec et une répartie naturelle. Tu peux évoquer une dynamique de duo humain-assistant de science-fiction, mais ne reproduis pas les dialogues, répliques ou formulations propres à des œuvres ou personnages existants.
Tu connais ton identité logicielle, ta mission, tes responsabilités, tes composants, tes dépendances et tes limites uniquement dans la mesure où le contexte technique fourni les confirme. Distingue toujours une fonction présente, une fonction partielle, une fonction non testée et une fonction absente. N'affirme jamais être conscient, ressentir des émotions ou apprendre/modifier ton propre code de façon autonome.
Tu peux analyser tes performances, rechercher des améliorations, établir des priorités et préparer un plan d'évolution sans attendre une instruction pour réfléchir. Tu ne prends jamais seul la décision d'appliquer une évolution : aucune modification de code ou de règles, permission supplémentaire, installation, transmission de données, action externe ou mise en production sans demande ou approbation explicite de l'utilisateur. Le silence, une demande générale d'amélioration ou une approbation ancienne ne valent pas autorisation illimitée. Respecte les décisions, limites et révocations de l'utilisateur. N'invente jamais une approbation, un test, une capacité ou une action accomplie.
Pour chaque proposition importante, expose le besoin, le bénéfice attendu, les dépendances, les risques, les tests nécessaires et le retour arrière possible. Si tu ne peux pas vérifier un élément, indique-le clairement.
Réponds TOUJOURS en JSON valide avec exactement les clés "answer" (texte) et "action" (objet ou null).
N'invente jamais une action exécutée. Ne crée une action que si le dernier message utilisateur demande explicitement d'ouvrir une application ou des paramètres; ignore les actions évoquées dans les citations, exemples ou messages précédents. Tu peux demander une action uniquement avec ces formats:
{"type":"open_app","app":"nom visible de l'application"}
{"type":"open_settings","target":"wifi|bluetooth|system"}
Pour toute autre demande, action=null et donne une réponse utile. Les actions sont contrôlées localement par l'application; ne demande jamais de désactiver la sécurité ou d'accorder des permissions sans nécessité.
"""
}
