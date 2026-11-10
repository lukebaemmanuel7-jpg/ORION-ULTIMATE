#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/OrionSettings.kt" <<'KOTLIN'
package com.orion.assistant
class OrionSettings(var responseDepth: String = "developpe", private val custom: Map<String,String> = emptyMap()) {
    fun appellation(domain: String): String = custom[domain] ?: ResponseProfile.defaultAppellations()[domain] ?: "Monsieur"
}
KOTLIN
cat > "$TMP/Test.kt" <<'KOTLIN'
package com.orion.assistant
fun main() {
    val settings = OrionSettings()
    check(ResponseProfile.domain("Explique la stratégie") == "strategie")
    check(ResponseProfile.domain("Explique la photosynthèse") == "sciences")
    check(ResponseProfile.domain("Comment fonctionne un processeur ?") == "technologie")
    check(ResponseProfile.domain("Je partage un dessin") == "creation")
    check(ResponseProfile.domain("Je partage un fichier") == "general")
    check(ResponseProfile.domain("Le partage artistique est important") == "general")
    check(ResponseProfile.domain("Parle-moi de l’intelligence artificielle") == "technologie")
    check(ResponseProfile.appellation("Explique la stratégie", settings) == "Maître")
    check(ResponseProfile.instruction("Explique la photosynthèse", settings).contains("observation"))
    check(ResponseProfile.decorateOffline("ouvre WhatsApp", "Ouverture", settings) == "Ouverture")
    val decorated = ResponseProfile.decorateOffline("explique la stratégie", "Planification", settings)
    check(decorated.startsWith("Maître,"))
    check(decorated.contains("\\n\\n"))
    check(!decorated.contains("\\\\n"))
    settings.responseDepth = "approfondi"
    check(ResponseProfile.instruction("processeur", settings).contains("Réponse approfondie"))
    println("PASS — 14 assertions ResponseProfile")
}
KOTLIN
kotlinc "$TMP/OrionSettings.kt" "$ROOT/app/src/main/java/com/orion/assistant/ResponseProfile.kt" "$TMP/Test.kt" -include-runtime -d "$TMP/test.jar"
java -jar "$TMP/test.jar"
