package com.orion.assistant.core

import android.net.Uri
import android.text.Html
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset

/** Capture le texte lisible d'une page HTTPS publique partagée volontairement par l'utilisateur. */
class WebPageDownloader {
    data class Page(val url: String, val title: String, val text: String)
    companion object {
        private const val MAX_BYTES = 2 * 1024 * 1024
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
    }

    fun download(rawUrl: String): Page {
        var current = URL(rawUrl)
        for (attempt in 0..4) {
            validatePublicHttps(current)
            val connection = (current.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9")
            }
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: error("Redirection web invalide.")
                    current = URL(current, location)
                    continue
                }
                require(code in 200..299) { "Le site a répondu avec le code HTTP $code." }
                val contentType = connection.contentType.orEmpty().lowercase()
                require(contentType.contains("text/html") || contentType.contains("application/xhtml+xml") || contentType.contains("text/plain")) {
                    "Ce type de fichier n'est pas une page web lisible. Importe plutôt un document texte."
                }
                require(connection.contentLengthLong <= MAX_BYTES) { "La page dépasse la limite de téléchargement de 2 Mo." }
                val bytes = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_BYTES) { "La page dépasse la limite de téléchargement de 2 Mo." }
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
                val charsetName = Regex("charset=([^;]+)", RegexOption.IGNORE_CASE)
                    .find(contentType)?.groupValues?.getOrNull(1)?.trim()?.removeSurrounding("\"")
                val charset = runCatching { Charset.forName(charsetName ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
                val raw = String(bytes, charset)
                val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(raw)?.groupValues?.getOrNull(1)
                    ?.let(::htmlToText).orEmpty().trim().take(180).ifBlank { current.host.orEmpty() }
                val body = if (contentType.contains("text/plain")) raw else extractReadableText(raw)
                require(body.length >= 80) { "Le site n'a fourni presque aucun texte. La page est peut-être dynamique, protégée ou nécessite une connexion." }
                return Page(current.toString(), title, body.take(100_000))
            } finally {
                connection.disconnect()
            }
        }
        error("Trop de redirections : téléchargement interrompu.")
    }

    private fun validatePublicHttps(url: URL) {
        val uri = Uri.parse(url.toString())
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme.equals("https", true)) { "Pour protéger la connexion, ORION n'enregistre que les pages HTTPS." }
        require(host.isNotBlank() && uri.userInfo == null) { "Adresse web invalide." }
        require(host != "localhost" && !host.endsWith(".local") && !host.matches(Regex("[0-9.]+")) && !host.contains(":")) {
            "Cette adresse locale ou IP n'est pas autorisée."
        }
    }

    private fun extractReadableText(html: String): String {
        val clean = html.replace(Regex("(?is)<!--.*?-->"), " ")
            .replace(Regex("(?is)<script[^>]*>.*?</script>|<style[^>]*>.*?</style>|<noscript[^>]*>.*?</noscript>|<svg[^>]*>.*?</svg>|<nav[^>]*>.*?</nav>|<footer[^>]*>.*?</footer>|<header[^>]*>.*?</header>|<aside[^>]*>.*?</aside>|<form[^>]*>.*?</form>|<button[^>]*>.*?</button>"), " ")
        val main = Regex("(?is)<main[^>]*>(.*?)</main>").find(clean)?.groupValues?.get(1)
            ?: Regex("(?is)<article[^>]*>(.*?)</article>").find(clean)?.groupValues?.get(1)
            ?: Regex("(?is)<body[^>]*>(.*?)</body>").find(clean)?.groupValues?.get(1) ?: clean
        return htmlToText(main).replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\\n").replace(Regex("\\n{3,}"), "\\n\\n").trim()
    }

    private fun htmlToText(value: String): String = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString()
}
