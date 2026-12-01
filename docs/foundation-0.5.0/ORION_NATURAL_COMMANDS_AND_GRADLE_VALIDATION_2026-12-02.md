# ORION — Validation des commandes naturelles et Gradle Android (2026-12-02)

## Portée

Validation de la détection des commandes françaises de mémorisation explicite dans `MainActivity.kt` (blob source vérifié : `8ef61049436b3f61646947092da60657afa88b4c`).

## Tests Kotlin/JVM des commandes naturelles

**Résultat : 17 PASS / 0 FAIL.**

Le test autonome reprend la liste des 12 préfixes et l'expression d'extraction présentes dans `processMessage`. Il couvre :
- les 12 formulations déclarées : `mémorise que`, `mémorise :`, `souviens-toi que`, `souviens-toi de`, `rappelle-toi que`, `retiens que`, `garde en mémoire que`, variante sans accent, `mets en mémoire que`, variante sans accent, `enregistre que`, `note que` ;
- la casse et les espaces extérieurs ;
- le rejet d'un contenu vide ;
- l'absence de capture d'une simple mention de la mémoire ;
- le rejet d'une formulation non déclarée ;
- le rejet d'un préfixe incomplet.

Compilation et exécution observées avec `kotlinc` puis `java -jar`. Le test reproductible est enregistré dans :
`docs/foundation-0.5.0/validation/ORION_NATURAL_MEMORY_COMMANDS_SMOKE_TEST_2026-12-02.kt`.

**Limite :** ce test JVM autonome reprend la logique de détection ; il n'exécute pas l'Activity Android, le stockage réel, ni un test instrumenté. Il n'est pas encore intégré à la tâche Gradle JUnit.

## Tests Gradle Android

**État : BLOQUÉ / NOT RUN.**

Tentative dans l'environnement disponible :
- `gradle --version` → commande introuvable (code 127) ;
- aucun checkout du dépôt n'est monté dans l'environnement d'exécution, donc aucun `./gradlew` utilisable ;
- `ANDROID_HOME` et `ANDROID_SDK_ROOT` absents ;
- aucun Gradle Wrapper présent aux chemins racine vérifiés (`gradlew`, `gradle/wrapper/gradle-wrapper.properties`).

Le workflow GitHub `.github/workflows/android-apk.yml` existe, mais son déclenchement automatique sur push est limité à `main`. Aucun run Gradle Android n'a donc été lancé ni revendiqué comme réussi.

## Conclusion

- Commandes naturelles : **PASS**, 17 contrôles Kotlin/JVM autonomes.
- Tests Gradle Android : **BLOQUÉ**, environnement sans Gradle, wrapper ni Android SDK.
- APK / appareil Infinix : **NOT TESTED**.
- Aucun code de production Android modifié dans cette validation.
