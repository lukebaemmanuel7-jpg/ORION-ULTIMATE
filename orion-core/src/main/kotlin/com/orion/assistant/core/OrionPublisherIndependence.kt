package com.orion.assistant.core

/** Conservative registrable-domain grouping for common multi-label public suffixes. */
object OrionPublisherIndependence {
    private val multiLabelSuffixes = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "com.au", "net.au", "org.au", "edu.au", "gov.au",
        "co.nz", "org.nz", "ac.nz", "govt.nz",
        "co.jp", "ne.jp", "or.jp",
        "com.br", "org.br", "com.cn", "com.sg",
        "co.in", "firm.in", "net.in", "org.in",
        "gouv.fr", "edu.fr"
    )

    fun group(host: String): String {
        val normalized = host.trim().lowercase().removePrefix("www.").trimEnd('.')
        require(normalized.isNotBlank() && normalized.length <= 253)
        val labels = normalized.split('.').filter(String::isNotBlank)
        require(labels.size >= 2 && labels.all {
            it.length <= 63 && it.matches(Regex("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?"))
        }) { "Nom d'hôte invalide pour le regroupement éditorial." }
        val suffix = labels.takeLast(2).joinToString(".")
        val count = if (suffix in multiLabelSuffixes) 3 else 2
        return labels.takeLast(minOf(count, labels.size)).joinToString(".")
    }
}
