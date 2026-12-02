package com.orion.assistant

import java.net.URI
import javax.net.ssl.HttpsURLConnection

/** HTTPS-only transport. Payload signing and peer approval remain protocol-layer duties. */
class OrionSyncHttpsClient(
    private val connectTimeoutMillis: Int = 8_000,
    private val readTimeoutMillis: Int = 15_000,
    private val maxResponseBytes: Int = 2 * 1024 * 1024
) {
    init {
        require(connectTimeoutMillis in 1_000..30_000)
        require(readTimeoutMillis in 1_000..60_000)
        require(maxResponseBytes in 1..2 * 1024 * 1024)
    }

    fun postSignedEnvelope(endpoint: String, envelope: ByteArray): ByteArray {
        require(envelope.isNotEmpty() && envelope.size <= 2 * 1024 * 1024) {
            "Enveloppe ORION vide ou trop volumineuse."
        }
        val uri = URI(endpoint).normalize()
        require(uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null &&
            uri.query == null && uri.fragment == null &&
            (uri.path == "/v1/sync/inbox" || uri.path == "/v1/sync/inbox/")) {
            "Le point de synchronisation doit être une URL HTTPS /v1/sync/inbox valide."
        }
        val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Content-Type", "application/vnd.orion.sync+json")
            setRequestProperty("Accept", "application/vnd.orion.sync+json")
            setFixedLengthStreamingMode(envelope.size)
        }
        try {
            connection.outputStream.use { it.write(envelope) }
            val status = connection.responseCode
            require(status == HttpsURLConnection.HTTP_OK) {
                "Le pair ORION a répondu HTTP $status."
            }
            val response = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxResponseBytes) { "Accusé ORION trop volumineux." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            require(response.isNotEmpty()) { "Accusé ORION vide." }
            return response
        } finally {
            connection.disconnect()
        }
    }
}
