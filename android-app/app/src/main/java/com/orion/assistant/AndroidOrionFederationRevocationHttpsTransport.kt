package com.orion.assistant

import com.orion.assistant.core.OrionFederationRevocationTransport
import com.orion.assistant.core.OrionFederationRevocationTransportResponse
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Android HTTPS transport for the Termux federation-revocation endpoint.
 *
 * The caller supplies a TLS socket factory with the intended trust anchors and
 * a short-lived bridge-token provider. Platform hostname verification remains
 * enabled; redirects and non-HTTPS URLs are rejected.
 */
class AndroidOrionFederationRevocationHttpsTransport(
    /** Exact host provisioned from the trusted local Termux pairing/configuration. */
    private val allowedEndpointHost: String,
    private val sslSocketFactory: SSLSocketFactory,
    private val bridgeTokenProvider: () -> String,
    private val connectTimeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS,
    private val readTimeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS
) : OrionFederationRevocationTransport {

    init {
        require(allowedEndpointHost.isNotBlank() &&
            allowedEndpointHost == allowedEndpointHost.trim() &&
            allowedEndpointHost.matches(Regex("[A-Za-z0-9.-]{1,253}")) &&
            !allowedEndpointHost.startsWith(".") &&
            !allowedEndpointHost.endsWith(".") &&
            !allowedEndpointHost.contains("..")) {
            "Hôte Termux de confiance absent ou invalide."
        }
        require(connectTimeoutMillis in 1..MAX_TIMEOUT_MILLIS)
        require(readTimeoutMillis in 1..MAX_TIMEOUT_MILLIS)
    }

    override fun exchange(
        endpoint: String,
        exactEventBytes: ByteArray
    ): OrionFederationRevocationTransportResponse {
        require(exactEventBytes.isNotEmpty() &&
            exactEventBytes.size <= MAX_EVENT_BYTES) {
            "Événement de révocation vide ou trop volumineux."
        }
        // Validate the destination before even retrieving the bearer credential.
        val uri = validateEndpoint(endpoint)
        val token = bridgeTokenProvider()
        require(token.matches(Regex("[A-Za-z0-9_-]{43}"))) {
            "Jeton bridge absent ou invalide."
        }
        val connection = (URL(uri.toASCIIString()).openConnection() as? HttpsURLConnection)
            ?: throw IOException("Endpoint de révocation non HTTPS.")
        try {
            connection.sslSocketFactory = sslSocketFactory
            connection.hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.doInput = true
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty(
                "Content-Type", "application/orion-federation-revocation+json"
            )
            connection.setRequestProperty("Accept", "application/orion-revocation-ack+json")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setFixedLengthStreamingMode(exactEventBytes.size)
            connection.outputStream.use { output ->
                output.write(exactEventBytes)
                output.flush()
            }
            val status = connection.responseCode
            val contentType = connection.contentType.orEmpty()
            val encoding = connection.getHeaderField("Content-Encoding")
                ?.trim()?.lowercase()
            if (encoding != null && encoding != "identity")
                throw IOException("Encodage de réponse non pris en charge.")
            val declaredLength = connection.getHeaderFieldLong("Content-Length", -1L)
            if (declaredLength > MAX_ACK_BYTES)
                throw IOException("ACK de révocation trop volumineux.")
            val stream = if (status == HttpsURLConnection.HTTP_OK) connection.inputStream
                else connection.errorStream
            val body = stream?.use { readBounded(it, MAX_ACK_BYTES) } ?: ByteArray(0)
            return OrionFederationRevocationTransportResponse(status, contentType, body)
        } finally {
            connection.disconnect()
        }
    }

    internal fun validateEndpoint(endpoint: String): URI {
        val uri = URI(endpoint)
        require(uri.scheme.equals("https", ignoreCase = true))
        require(!uri.host.isNullOrBlank() && uri.userInfo == null)
        require(uri.host.equals(allowedEndpointHost, ignoreCase = true)) {
            "L'endpoint ne correspond pas à l'hôte Termux approuvé."
        }
        require(uri.query == null && uri.fragment == null)
        require(uri.path == PATH)
        require(uri.port == -1 || uri.port in 1..65535)
        return uri
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(2048)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (output.size() + count > limit)
                throw IOException("Réponse de révocation trop volumineuse.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        const val PATH = "/api/federation/revocations"
        const val MAX_EVENT_BYTES = 16 * 1024
        const val MAX_ACK_BYTES = 4 * 1024
        const val DEFAULT_TIMEOUT_MILLIS = 10_000
        const val MAX_TIMEOUT_MILLIS = 30_000
    }
}
