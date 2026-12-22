package com.orion.assistant.core

import java.net.URI
import java.util.Locale

/** Security boundary for the same-device llama.cpp bridge; public/LAN hosts are rejected. */
object OrionLocalModelEndpointPolicy {
    private val allowedHosts = setOf("localhost", "127.0.0.1", "::1")
    fun normalize(raw: String): String {
        val uri = URI(raw.trim()).normalize()
        require(uri.scheme?.lowercase(Locale.ROOT) == "http") { "Le pont local doit utiliser HTTP sur loopback." }
        val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            ?: throw IllegalArgumentException("Hôte local invalide.")
        require(host in allowedHosts) { "Le pont llama.cpp doit rester sur l'appareil." }
        require(uri.port == 8080) { "Le pont local doit utiliser le port 8080." }
        require(uri.userInfo == null && uri.query == null && uri.fragment == null) { "URL locale contenant des données interdites." }
        require(uri.path.isNullOrEmpty() || uri.path == "/") { "Le chemin de base doit être la racine." }
        val formattedHost = if (host == "::1") "[::1]" else host
        return "http://" + formattedHost + ":8080"
    }
}