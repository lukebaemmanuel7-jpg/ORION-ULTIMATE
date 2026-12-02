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

    /** Poll the peer's durable outbox using a signed, one-use Android Keystore authorization. */
    fun fetchPendingEnvelope(endpoint: String, authorization: OrionSyncPollAuthorization): ByteArray? {
        val uri = URI(endpoint).normalize()
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.path == "/v1/sync/outbox") {
            "Le point de retrait doit être une URL HTTPS /v1/sync/outbox valide."
        }
        val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/vnd.orion.sync+json")
            setRequestProperty("X-ORION-DEVICE-ID", authorization.deviceId)
            setRequestProperty("X-ORION-KEY-ID", authorization.keyId)
            setRequestProperty("X-ORION-RECIPIENT-ID", authorization.recipientDeviceId)
            setRequestProperty("X-ORION-NONCE", authorization.nonce)
            setRequestProperty("X-ORION-SIGNATURE", authorization.signatureBase64)
        }
        try {
            val status = connection.responseCode
            if (status == 204) return null
            require(status == HttpsURLConnection.HTTP_OK) { "Lecture de la boîte ORION : HTTP $status." }
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxResponseBytes) { "Lot ORION trop volumineux." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray().also { require(it.isNotEmpty()) { "Lot ORION vide." } }
            }
        } finally { connection.disconnect() }
    }

    /** Sends a signed ACK; the peer verifies it before removing the queued batch. */
    fun postSignedAck(endpoint: String, signedAck: ByteArray): Boolean {
        require(signedAck.isNotEmpty() && signedAck.size <= 2 * 1024 * 1024)
        val uri = URI(endpoint).normalize()
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.path == "/v1/sync/ack") {
            "Le point d'accusé doit être une URL HTTPS /v1/sync/ack valide."
        }
        val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Content-Type", "application/vnd.orion.sync+json")
            setRequestProperty("Accept", "application/vnd.orion.sync+json")
            setFixedLengthStreamingMode(signedAck.size)
        }
        try {
            connection.outputStream.use { it.write(signedAck) }
            return connection.responseCode == HttpsURLConnection.HTTP_OK
        } finally { connection.disconnect() }
    }
}
