# ORION — Déduplication et persistance des connaissances du CORE (2026-12-02)

## Audit

Le CORE récupérait les résultats en ligne, les sauvegardait immédiatement, puis dédupliquait seulement la liste transmise au modèle. Cela pouvait persister des doublons, des entrées sans titre/contenu et des résultats qui dépassaient la limite finale.

## Correction intégrée

Fichier : `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`

- Déduplication effectuée avant sauvegarde.
- Identité URL normalisée : schéma et hôte insensibles à la casse, ports HTTP/HTTPS par défaut neutralisés, fragments retirés, chemin et paramètres conservés avec leur casse.
- Repli sur titre/contenu normalisés lorsque la source URL manque.
- Entrées sans titre ou contenu ignorées.
- Sauvegarde limitée aux résultats en ligne effectivement retenus dans la liste finale.
- Résultats déjà présents localement non ré-enregistrés.
- La même liste dédupliquée est envoyée au modèle et retournée comme références.

Le CORE, les interfaces de dépôt et la mémoire unique ne sont pas remplacés.

## Tests Kotlin/JVM

**7 PASS / 0 FAIL** dans le smoke test local :
1. doublons d'URL avec fragments et différences de casse hôte éliminés ;
2. entrées invalides écartées ;
3. seules les références retenues sauvegardées ;
4. références transmises au modèle déjà dédupliquées ;
5. une source déjà locale non sauvegardée une seconde fois ;
6. limite de récupération appliquée avant sauvegarde ;
7. casse du chemin et des paramètres URL préservée.

Le scénario reproductible est ajouté à :
`android-app/app/src/test/java/com/orion/assistant/core/OrionCoreKnowledgePersistenceSmokeTest.kt`.

**Précision de validation :** les 7 scénarios ont été compilés/exécutés en Kotlin/JVM 1.9.0 dans un harnais local reprenant la logique de la source auditée. Le fichier de test est préparé pour être compilé avec le vrai `OrionCore.kt` dans l'environnement du projet. Le test JUnit/Gradle Android complet n'a pas été exécuté.

## Limites

- Gradle Android : **NOT RUN / environnement sans Gradle, wrapper et Android SDK**.
- APK et validation sur Infinix : **NOT TESTED**.
- Aucune compilation APK lancée.

## Références Git

- Correctif initial : `a6066fc5a9833b1531d8d9aeb350ecfe78a99fab`
- Correction de préservation de casse URL : `d476ed248f9b6ca5c75216bd2feebbe617e7ddf0`
- Correction regex normalisation : `a133179f7d9eda6ecf19b8b3e76714df18dab61d`
- Test smoke ajouté : `1564fdaad3a0201a1e996a7153fe6f5a1410394b`
