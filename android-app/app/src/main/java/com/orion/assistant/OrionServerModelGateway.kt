package com.orion.assistant

import com.orion.assistant.core.OrionModelGateway
import com.orion.assistant.core.OrionModelRequest
import com.orion.assistant.core.OrionModelResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Base64

/** Authenticated same-device client for the portable ORION server. */
class OrionServerModelGateway(
    baseUrl: String = DEFAULT_BASE_URL,
    private val bridgeTokenProvider: () -> String? = { null },
    private val pinnedRuntimeIdProvider: () -> String? = { null },
    private val pinRuntimeId: (String) -> Unit = {}
) : OrionModelGateway {
    private val baseUrl = normalizeLocalBaseUrl(baseUrl)

    companion object {
        internal const val DEFAULT_BASE_URL = "http://127.0.0.1:8004"
        private const val CONNECT_TIMEOUT_MS = 1_800
        private const val READ_TIMEOUT_MS = 75_000
        private const val MAX_RESPONSE_BYTES = 256 * 1024
        internal const val MAX_DOCUMENT_UPLOAD_BYTES = 10 * 1024 * 1024
        private const val MAX_DOCUMENT_RESPONSE_BYTES = 2 * 1024 * 1024

        internal fun normalizeLocalBaseUrl(address: String): String {
            val parsed = runCatching { URL(address) }
                .getOrElse { throw IllegalArgumentException("URL ORION SERVER invalide.", it) }
            require(
                parsed.protocol == "http" && parsed.host == "127.0.0.1" &&
                    parsed.userInfo == null && parsed.path in setOf("", "/") &&
                    parsed.query == null && parsed.ref == null &&
                    (parsed.port == -1 || parsed.port in 1..65535)
            ) { "ORION SERVER doit rester sur http://127.0.0.1." }
            val port = if (parsed.port == -1) 80 else parsed.port
            return "http://127.0.0.1:$port"
        }
    }

    override fun generate(request: OrionModelRequest): OrionModelResult? {
        val token = bridgeTokenProvider()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{43}")) }
            ?: return null
        if (!authenticateRuntime(token)) return null
        val handshake = getJson(
            "/v1/handshake", token, mapOf("X-ORION-Client" to "android-apk")
        ) ?: return null
        if (handshake.optString("protocol") != "orion.server.v1") return null
        val clients = handshake.optJSONArray("supported_clients") ?: return null
        if ((0 until clients.length()).none { clients.optString(it) == "android-apk" }) return null
        val payload = JSONObject()
            .put("input", request.userMessage.take(1_800))
            .put("context", buildContext(request))
        val response = postJson("/v1/tasks", token, payload) ?: return null
        val capability = response.optString("capability", "server.task")
        if (response.optString("status") == "CAPABILITY_UNAVAILABLE") {
            if (capability == "language.local_model") return null
            val message = response.optString("message").ifBlank {
                "Cette capacité ORION n'est pas disponible; aucune action n'a été simulée."
            }
            return OrionModelResult(message, "ORION SERVER CORE", capability)
        }
        if (response.optString("status") != "COMPLETED") return null

        val answer = response.optString("answer").takeIf { it.isNotBlank() }
            ?: formatDeterministicResult(capability, response)
            ?: response.optJSONObject("result")?.toString(2)
            ?: return null
        return OrionModelResult(answer, "ORION SERVER CORE", capability)
    }

    /** Uses the Termux parser when the server advertises the compatible API; callers retain a local fallback. */
    fun parseDocument(fileName: String, mimeType: String?, bytes: ByteArray): String? {
        if (!isValidDocumentUpload(fileName, bytes.size)) return null
        val token = bridgeTokenProvider()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{43}")) }
            ?: return null
        if (!authenticateRuntime(token)) return null
        val handshake = getJson(
            "/v1/handshake", token, mapOf("X-ORION-Client" to "android-apk")
        ) ?: return null
        if (handshake.optString("protocol") != "orion.server.v1") return null
        val clients = handshake.optJSONArray("supported_clients") ?: return null
        if ((0 until clients.length()).none { clients.optString(it) == "android-apk" }) return null

        val payload = JSONObject()
            .put("file_name", fileName)
            .put("data_base64", Base64.getEncoder().encodeToString(bytes))
        mimeType?.takeIf { it.isNotBlank() && it.length <= 120 }?.let {
            payload.put("mime_type", it)
        }
        val response = postJson(
            "/v1/documents/parse", token, payload,
            maxResponseBytes = MAX_DOCUMENT_RESPONSE_BYTES
        ) ?: return null
        return parseDocumentResponse(response)
    }

    internal fun isValidDocumentUpload(fileName: String, byteCount: Int): Boolean =
        fileName.isNotBlank() && fileName.length <= 120 &&
            byteCount in 1..MAX_DOCUMENT_UPLOAD_BYTES

    internal fun parseDocumentResponse(response: JSONObject?): String? {
        val envelope = response ?: return null
        val parsed = envelope.optJSONObject("result") ?: return null
        return parseDocumentFields(
            responseStatus = envelope.optString("status"),
            capability = envelope.optString("capability"),
            documentStatus = parsed.optString("status"),
            text = parsed.optString("text")
        )
    }

    internal fun parseDocumentFields(
        responseStatus: String,
        capability: String,
        documentStatus: String,
        text: String
    ): String? {
        if (responseStatus != "COMPLETED" || capability != "documents.parse" ||
            documentStatus != "extracted") return null
        return text.takeIf { it.isNotBlank() && it.length <= 500_000 }
    }

    private fun authenticateRuntime(token: String): Boolean = runCatching {
        val nonceBytes = ByteArray(24).also(SecureRandom()::nextBytes)
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes)
        val challenge = getJson("/v1/auth/challenge?nonce=$nonce", null) ?: return false
        val runtimeId = challenge.optString("runtime_id", "")
        val pinned = pinnedRuntimeIdProvider()
        if (!TermuxRuntimeCoordinator.verifyIdentityProof(
                challenge.optString("protocol", ""), runtimeId,
                challenge.optString("nonce", ""), challenge.optLong("timestamp", Long.MIN_VALUE),
                challenge.optString("proof", ""), token, nonce, pinned
            )
        ) return false
        if (pinned.isNullOrBlank()) pinRuntimeId(runtimeId)
        true
    }.getOrDefault(false)

    private fun buildContext(request: OrionModelRequest): JSONObject {
        val conversation = JSONArray()
        request.conversation.takeLast(6).forEach {
            conversation.put(
                JSONObject()
                    .put("role", if (it.role.name == "USER") "USER" else "ASSISTANT")
                    .put("content", it.content.take(650))
            )
        }
        val memories = JSONArray()
        request.memories.take(3).forEach {
            memories.put(
                JSONObject().put("title", it.title.take(120)).put("content", it.content.take(350))
            )
        }
        val knowledge = JSONArray()
        request.knowledge.take(4).forEach {
            knowledge.put(
                JSONObject().put("title", it.title.take(120)).put("content", it.content.take(450))
            )
        }
        return JSONObject()
            .put("conversation", conversation)
            .put("memories", memories)
            .put("knowledge", knowledge)
    }

    private fun formatDeterministicResult(capability: String, response: JSONObject): String? {
        if (capability != "calculator.simple") return null
        val result = response.optJSONObject("result") ?: return null
        val expression = result.optString("expression")
        val value = result.optString("result")
        if (expression.isBlank() || value.isBlank()) return null
        return "$expression = $value" +
            if (response.optBoolean("verified", false)) " (résultat vérifié)." else "."
    }

    private fun getJson(
        path: String,
        bearerToken: String?,
        headers: Map<String, String> = emptyMap()
    ): JSONObject? {
        val connection = open(path, "GET", bearerToken, headers) ?: return null
        return try {
            if (connection.responseCode !in 200..299) null else readJson(connection)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun postJson(
        path: String,
        bearerToken: String,
        body: JSONObject,
        maxResponseBytes: Int = MAX_RESPONSE_BYTES
    ): JSONObject? {
        val connection = open(path, "POST", bearerToken) ?: return null
        return try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) null else readJson(connection, maxResponseBytes)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun readJson(
        connection: HttpURLConnection,
        maxBytes: Int = MAX_RESPONSE_BYTES
    ): JSONObject? {
        if (connection.contentType?.startsWith("application/json", ignoreCase = true) != true ||
            connection.contentLengthLong > maxBytes
        ) return null
        val bytes = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (bytes.size() + count > maxBytes) return null
                bytes.write(buffer, 0, count)
            }
        }
        return JSONObject(bytes.toString(Charsets.UTF_8.name()))
    }

    private fun open(
        path: String,
        method: String,
        bearerToken: String?,
        headers: Map<String, String> = emptyMap()
    ): HttpURLConnection? = runCatching {
        (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            bearerToken?.let { setRequestProperty("Authorization", "Bearer $it") }
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
    }.getOrNull()
}
