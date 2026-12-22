package com.orion.assistant

import com.orion.assistant.core.OrionSyncPeerTransport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Android HTTPS adapter for ORION's opaque sync envelope transport.
 *
 * The supplied SSLSocketFactory must be configured by the caller with the
 * intended trust anchors and, when enabled, the ORION client certificate.
 * Hostname verification is never disabled. This class does not treat HTTP 200
 * as an authenticated ACK; the caller must decode and verify the response.
 */
class AndroidOrionSyncHttpsTransport(
    private val sslSocketFactory: SSLSocketFactory,
    private val connectTimeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS,
    private val readTimeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS
) : OrionSyncPeerTransport {

    init {
        require(connectTimeoutMillis in 1..MAX_TIMEOUT_MILLIS)
        require(readTimeoutMillis in 1..MAX_TIMEOUT_MILLIS)
    }

    override fun exchange(endpoint: String, encryptedEnvelope: ByteArray): ByteArray {
        require(encryptedEnvelope.isNotEmpty() && encryptedEnvelope.size <= MAX_ENVELOPE_BYTES) {
            "ORION sync envelope is empty or exceeds the size limit"
        }
        val uri = validateEndpoint(endpoint)
        val connection = (URL(uri.toASCIIString()).openConnection() as? HttpsURLConnection)
            ?: throw IOException("ORION sync endpoint is not HTTPS")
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
            connection.setRequestProperty("Content-Type", contentType(encryptedEnvelope))
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setFixedLengthStreamingMode(encryptedEnvelope.size)

            connection.outputStream.use { output ->
                output.write(encryptedEnvelope)
                output.flush()
            }

            val status = connection.responseCode
            if (status != HttpsURLConnection.HTTP_OK) {
                throw IOException("ORION sync peer returned HTTP $status")
            }
            val responseType = connection.contentType?.substringBefore(';')?.trim()?.lowercase()
            if (responseType != "application/octet-stream") {
                throw IOException("ORION sync peer returned an unexpected content type")
            }
            val contentEncoding = connection.getHeaderField("Content-Encoding")
                ?.trim()?.lowercase()
            if (contentEncoding != null && contentEncoding != "identity") {
                throw IOException("ORION sync response uses an unsupported content encoding")
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength == 0L || declaredLength > MAX_ACK_ENVELOPE_BYTES) {
                throw IOException("ORION sync response is empty or exceeds the size limit")
            }
            val response = connection.inputStream.use { readBounded(it, MAX_ACK_ENVELOPE_BYTES) }
            if (response.isEmpty()) {
                throw IOException("ORION sync peer returned an empty response")
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun validateEndpoint(endpoint: String): URI {
        val uri = try {
            URI(endpoint)
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid ORION sync endpoint", error)
        }
        require(uri.scheme.equals("https", ignoreCase = true))
        require(!uri.host.isNullOrBlank() && uri.userInfo == null)
        require(uri.query == null && uri.fragment == null)
        require(uri.path.isNullOrEmpty() || uri.path == SYNC_PATH)
        require(uri.port == -1 || uri.port in 1..65535)
        return if (uri.path.isNullOrEmpty()) URI(
            "https", null, uri.host, uri.port, SYNC_PATH, null, null
        ) else uri
    }

    private fun contentType(envelope: ByteArray): String {
        val magic = "ORION-SYNC-AEAD".toByteArray(Charsets.US_ASCII)
        val encrypted = envelope.size >= magic.size &&
            magic.indices.all { envelope[it] == magic[it] }
        return if (encrypted) "application/orion-sync-aead" else "application/orion-sync+json"
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (output.size() + count > limit) {
                throw IOException("ORION sync response exceeds the size limit")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        const val SYNC_PATH = "/v1/sync"
        const val MAX_ENVELOPE_BYTES = 6 * 1024 * 1024
        const val MAX_ACK_ENVELOPE_BYTES = 16 * 1024 + 256
        const val DEFAULT_TIMEOUT_MILLIS = 10_000
        const val MAX_TIMEOUT_MILLIS = 30_000
    }
}
