package com.orion.assistant

import com.orion.assistant.core.OrionWatchEntry
import com.orion.assistant.core.OrionWatchSnapshot
import com.orion.assistant.core.OrionWatchtowerSnapshotProvider
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

/**
 * Bounded HTTPS reader for Watchtower.
 *
 * DNS is resolved before connecting and the TLS socket is pinned to one of the
 * validated public addresses. Redirects, proxies, non-HTTPS schemes, non-443
 * ports, non-text content and oversized responses are rejected.
 */
class OrionHttpsWatchtowerSnapshotProvider(
    private val connectTimeoutMillis: Int = 8_000,
    private val readTimeoutMillis: Int = 10_000,
    private val maxResponseBytes: Int = 512 * 1024
) : OrionWatchtowerSnapshotProvider {
    init {
        require(connectTimeoutMillis in 1_000..30_000)
        require(readTimeoutMillis in 1_000..30_000)
        require(maxResponseBytes in 4_096..2 * 1024 * 1024)
    }

    override fun fetch(entry: OrionWatchEntry): OrionWatchSnapshot {
        val uri = validatePublicHttpsUri(entry.url)
        val host = requireNotNull(uri.host)
        val connection = (uri.toURL().openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = false
            useCaches = false
            requestMethod = "GET"
            setRequestProperty("User-Agent", "ORION-Watchtower/1.0")
            setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain")
            setRequestProperty("Accept-Encoding", "identity")
            sslSocketFactory = PinnedPublicHttpsSocketFactory(host, connectTimeoutMillis)
        }

        try {
            val status = connection.responseCode
            require(status == HttpsURLConnection.HTTP_OK) {
                if (status in 300..399) "Redirection refusée pour éviter les changements de destination."
                else "La source a répondu avec le statut HTTP $status."
            }
            val mediaType = connection.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            require(mediaType in setOf("text/html", "application/xhtml+xml", "text/plain")) {
                "Type de contenu non pris en charge : ${mediaType.ifBlank { "inconnu" }}."
            }
            val declaredLength = connection.contentLengthLong
            require(declaredLength < 0 || declaredLength <= maxResponseBytes) {
                "La page dépasse la limite de téléchargement."
            }
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxResponseBytes) { "La page dépasse la limite de téléchargement." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val raw = String(bytes, Charsets.UTF_8)
            val title = extractTitle(raw).ifBlank { host }
            val readable = if (mediaType == "text/plain") raw else extractReadableText(raw)
            require(readable.isNotBlank()) { "Aucun texte exploitable n'a été trouvé sur la page." }
            return OrionWatchSnapshot(
                sourceUrl = entry.url,
                title = title.take(240),
                content = readable.take(100_000)
            )
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal fun validatePublicHttpsUri(value: String): URI {
            require(value.length in 9..2_048) { "URL invalide." }
            val uri = URI(value.trim()).normalize()
            val host = uri.host?.lowercase()
            require(uri.scheme.equals("https", ignoreCase = true) && !host.isNullOrBlank()) {
                "Seules les URL HTTPS publiques sont acceptées."
            }
            require(uri.userInfo == null && uri.rawFragment == null) {
                "Identifiants et fragments URL interdits."
            }
            require(uri.port == -1 || uri.port == 443) { "Port non standard interdit." }
            require(host.length <= 253 && host.contains('.') && !host.endsWith(".")) {
                "Nom d'hôte public invalide."
            }
            require(
                !host.equals("localhost", true) &&
                    !host.endsWith(".localhost") &&
                    !host.endsWith(".local") &&
                    !host.endsWith(".internal")
            ) {
                "Les adresses locales sont interdites."
            }
            val addresses = InetAddress.getAllByName(host)
            require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
                "La source résout vers une adresse non publique ou réservée."
            }
            return URI("https", null, host, -1, uri.path.ifBlank { "/" }, uri.query, null)
        }

        private fun isPublicAddress(address: InetAddress): Boolean {
            if (address.isAnyLocalAddress || address.isLoopbackAddress ||
                address.isLinkLocalAddress || address.isSiteLocalAddress ||
                address.isMulticastAddress
            ) return false
            val bytes = address.address.map { it.toInt() and 0xff }
            if (bytes.size == 4) {
                val a = bytes[0]; val b = bytes[1]; val c = bytes[2]
                if (a == 0 || a == 10 || a == 127 || a >= 224) return false
                if (a == 100 && b in 64..127) return false
                if (a == 169 && b == 254) return false
                if (a == 172 && b in 16..31) return false
                if (a == 192 && (b == 0 || b == 168)) return false
                if (a == 192 && b == 0 && c == 2) return false
                if (a == 198 && b in 18..19) return false
                if (a == 198 && b == 51 && c == 100) return false
                if (a == 203 && b == 0 && c == 113) return false
                return true
            }
            if (bytes.size == 16) {
                val first = bytes[0]
                if ((first and 0xfe) == 0xfc) return false // IPv6 ULA
                if (first == 0xfe && (bytes[1] and 0xc0) == 0x80) return false // link local
                if (first == 0xff) return false
                if (bytes.take(10).all { it == 0 } &&
                    bytes[10] == 0xff && bytes[11] == 0xff
                ) {
                    val mapped = InetAddress.getByAddress(bytes.takeLast(4).map { it.toByte() }.toByteArray())
                    return isPublicAddress(mapped)
                }
                if (first == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8) return false
            }
            return true
        }

        private fun extractTitle(html: String): String =
            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.let(::decodeEntities)?.let(::stripTags)?.trim().orEmpty()

        internal fun extractReadableText(html: String): String {
            val withoutHidden = html
                .replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?s)<!--.*?-->"), " ")
                .replace(Regex("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr|section|article)>"), "\\n")
            return stripTags(decodeEntities(withoutHidden))
                .replace(Regex("[\\t\\x0B\\f\\r ]+"), " ")
                .replace(Regex(" *\\n *"), "\\n")
                .replace(Regex("\\n{3,}"), "\\n\\n")
                .trim()
        }

        private fun stripTags(value: String): String = value.replace(Regex("<[^>]{0,2048}>"), " ")

        private fun decodeEntities(value: String): String = value
            .replace("&nbsp;", " ", true)
            .replace("&amp;", "&", true)
            .replace("&lt;", "<", true)
            .replace("&gt;", ">", true)
            .replace("&quot;", "\"", true)
            .replace("&#39;", "'", true)
    }

    private class PinnedPublicHttpsSocketFactory(
        private val expectedHost: String,
        private val connectTimeoutMillis: Int
    ) : SSLSocketFactory() {
        private val delegate = SSLContext.getDefault().socketFactory

        override fun createSocket(host: String, port: Int): Socket =
            connectPinned(host, port, null, 0)

        override fun createSocket(
            host: String, port: Int, localAddress: InetAddress, localPort: Int
        ): Socket = connectPinned(host, port, localAddress, localPort)

        private fun connectPinned(
            host: String, port: Int, localAddress: InetAddress?, localPort: Int
        ): Socket {
            require(host.equals(expectedHost, ignoreCase = true) && port == 443) {
                "Destination TLS inattendue."
            }
            val addresses = resolvePublicAddresses(host)
            return openPinnedSocket(host, port, addresses.first(), localAddress, localPort)
        }

        private fun resolvePublicAddresses(host: String): Array<InetAddress> {
            val addresses = InetAddress.getAllByName(host)
            require(addresses.isNotEmpty() && addresses.all(::validateResolvedAddress)) {
                "La destination DNS n'est pas publique."
            }
            return addresses
        }

        private fun connectPinnedToAddress(
            host: String,
            port: Int,
            address: InetAddress,
            localAddress: InetAddress?,
            localPort: Int
        ): Socket {
            require(host.equals(expectedHost, ignoreCase = true) && port == 443)
            val resolved = resolvePublicAddresses(host)
            require(resolved.any { it.address.contentEquals(address.address) }) {
                "L'adresse distante ne correspond pas à la résolution DNS validée."
            }
            return openPinnedSocket(host, port, address, localAddress, localPort)
        }

        private fun openPinnedSocket(
            host: String,
            port: Int,
            address: InetAddress,
            localAddress: InetAddress?,
            localPort: Int
        ): Socket {
            val raw = Socket()
            try {
                if (localAddress != null) raw.bind(InetSocketAddress(localAddress, localPort))
                raw.connect(InetSocketAddress(address, port), connectTimeoutMillis)
                return delegate.createSocket(raw, host, port, true)
            } catch (error: Exception) {
                runCatching { raw.close() }
                throw error
            }
        }

        private fun validateResolvedAddress(address: InetAddress): Boolean =
            isPublicAddress(address)

        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket {
            require(host.equals(expectedHost, ignoreCase = true) && port == 443)
            val remote = socket.inetAddress ?: throw SocketException("Socket distant non connecté.")
            val resolved = resolvePublicAddresses(host)
            require(resolved.any { it.address.contentEquals(remote.address) }) {
                "Le socket distant ne correspond pas à la résolution DNS publique."
            }
            return delegate.createSocket(socket, host, port, autoClose)
        }

        override fun createSocket(address: InetAddress, port: Int): Socket =
            connectPinnedToAddress(expectedHost, port, address, null, 0)

        override fun createSocket(
            address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int
        ): Socket = connectPinnedToAddress(expectedHost, port, address, localAddress, localPort)

        override fun createSocket(): Socket =
            throw SocketException("Socket TLS non connecté interdit.")

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
    }
}
