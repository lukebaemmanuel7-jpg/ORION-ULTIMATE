# ORION — Automatisation des tests JVM du CORE (2026-12-02)

## Travail effectué

Le scénario de persistance/récupération des connaissances n'était auparavant qu'un programme Kotlin autonome avec `main()`. Gradle ne l'aurait pas détecté comme test unitaire.

Modifications :
- `android-app/app/src/test/java/com/orion/assistant/core/OrionCoreKnowledgePersistenceSmokeTest.kt` : conversion en classe de test JUnit 4 avec méthode annotée `@Test`.
- `android-app/app/build.gradle.kts` : ajout de `testImplementation("junit:junit:4.13.2")`.

Le scénario couvre dix vérifications portant sur la déduplication, les entrées invalides, la persistance, les limites, la casse des URL et le déclenchement de la recherche Web lorsque les résultats locaux sont invalides.

## Exécution

**NOT RUN** dans cette session : Gradle, wrapper et Android SDK ne sont pas disponibles dans l'environnement local. Aucun résultat PASS n'est revendiqué pour la nouvelle version JUnit.

Commande attendue lorsque l'environnement Gradle/SDK sera disponible :
`./gradlew :android-app:app:testDebugUnitTest`

APK : NOT BUILT. Téléphone : NOT TESTED. Aucune compilation APK lancée.

## Références Git

- Conversion JUnit : `3e2a59d53125fdfe84ede433acedad5f5e97a0f0`
- Dépendance JUnit : `41eab5ef0a3297dbcbba267473436f6aaa95d299`

Les fichiers modifiés ont été relus depuis la branche après commit.
