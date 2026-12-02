/**
 * Standalone Kotlin/JVM smoke test for explicit French memory commands.
 * Mirrors the current prefix list and extraction expression in MainActivity.kt.
 * Run: kotlinc <this-file> -include-runtime -d orion-memory-smoke.jar && java -jar orion-memory-smoke.jar
 */
private val explicitMemoryPrefixes = listOf(
    "mémorise que ", "mémorise :", "souviens-toi que ", "souviens-toi de ",
    "rappelle-toi que ", "retiens que ", "garde en mémoire que ",
    "garde en memoire que ", "mets en mémoire que ", "mets en memoire que ",
    "enregistre que ", "note que "
)
private fun extractMemoryText(message: String): String? {
    val trimmed = message.trim()
    return explicitMemoryPrefixes.firstNotNullOfOrNull { prefix ->
        trimmed.takeIf { it.startsWith(prefix, ignoreCase = true) }
            ?.drop(prefix.length)?.trim()?.trimStart(':', '-', ' ')
            ?.takeIf { it.isNotEmpty() }
    }
}
private fun assertEquals(expected: String?, actual: String?, label: String) {
    check(expected == actual) { "$label: expected=<$expected>, actual=<$actual>" }
    println("PASS — $label")
}
fun main() {
    val accepted = listOf(
        "mémorise que mon projet s'appelle ORION" to "mon projet s'appelle ORION",
        "mémorise : garder le contexte" to "garder le contexte",
        "souviens-toi que je préfère le français" to "je préfère le français",
        "souviens-toi de mon choix" to "mon choix",
        "rappelle-toi que le projet est multiplateforme" to "le projet est multiplateforme",
        "retiens que le CORE est unique" to "le CORE est unique",
        "garde en mémoire que les données sont exportables" to "les données sont exportables",
        "garde en memoire que les données sont exportables" to "les données sont exportables",
        "mets en mémoire que la voix utilise le CORE" to "la voix utilise le CORE",
        "mets en memoire que la voix utilise le CORE" to "la voix utilise le CORE",
        "enregistre que la recherche doit citer ses sources" to "la recherche doit citer ses sources",
        "note que le test doit être reproductible" to "le test doit être reproductible"
    )
    accepted.forEachIndexed { i, pair -> assertEquals(pair.second, extractMemoryText(pair.first), "natural command " + (i + 1)) }
    assertEquals("une préférence", extractMemoryText("  MÉMORISE QUE une préférence  "), "case-insensitive and trim")
    assertEquals(null, extractMemoryText("mémorise que   "), "empty payload rejected")
    assertEquals(null, extractMemoryText("parle-moi de la mémoire"), "ordinary memory mention ignored")
    assertEquals(null, extractMemoryText("je veux que tu retiennes cela"), "unsupported phrasing ignored")
    assertEquals(null, extractMemoryText("note que"), "incomplete prefix rejected")
}
