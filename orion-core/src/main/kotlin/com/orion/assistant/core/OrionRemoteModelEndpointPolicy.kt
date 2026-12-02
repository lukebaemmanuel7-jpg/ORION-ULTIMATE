package com.orion.assistant.core

import java.net.URI
import java.util.Locale

/** HTTPS-only endpoint validation for explicitly configured OpenAI-compatible remote gateways. */
object OrionRemoteModelEndpointPolicy {
    fun normalize(raw: String): String {
        val uri = URI(raw.trim()).normalize()
        require(uri.scheme?.lowercase(Locale.ROOT) == "https") { "Le fournisseur distant doit utiliser HTTPS." }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "URL distante invalide ou contenant des données interdites."
        }
        require(uri.port == -1 || uri.port in 1..65535) { "Port HTTPS invalide." }
        val path = uri.path.orEmpty().trimEnd('/')
        require(path.isEmpty() || path.endsWith("/v1")) { "Utilisez la racine API ou le chemin /v1." }
        val host = uri.host.lowercase(Locale.ROOT)
        return "https://" + host + (if (uri.port == -1) "" else ":${uri.port}") + path
    }
}