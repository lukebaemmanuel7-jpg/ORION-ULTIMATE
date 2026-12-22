# ORION — poursuite des travaux accessibles sans validation sur appareil
Date : 2026-12-01
Branche : audit/foundation-0.5.0-integration-status-20261201
Base vérifiée avant ajout : a1e40efb292412a6708b8f0eec3a9f1227258932

## Consigne de validation
La validation sur Infinix est reportée à la toute dernière phase, conformément à la consigne de l'utilisateur. Les travaux de code, d'architecture, d'intégration et les tests réalisables hors appareil doivent continuer sans attendre cette validation.

## Reconnaissance technique supplémentaire

### Configuration Gradle
- `settings.gradle.kts` ne déclare que `:android-app:app`.
- Le dossier `orion-core` existe, mais ne contient dans l'arborescence vérifiée qu'un fichier Kotlin : `src/main/kotlin/com/orion/assistant/core/PortableDataFileSystemStore.kt`.
- Aucun `orion-core/build.gradle.kts` n'a été trouvé.
- Le fichier `PortableDataFileSystemStore.kt` référence plusieurs contrats/types absents de ce répertoire visible : `PortableDataStagingStore`, `PortableDataStagingSession`, `PortableDataPayload`, `PortableDataConflictPolicy`, `PortableDataPath` et `PortableDataPathPolicy`.
- En conséquence, ajouter simplement `:orion-core` à Gradle rendrait le projet incomplet/non compilable ; ne pas effectuer cette modification sans récupérer les contrats correspondants ou reconstruire leur API à partir de la fondation.

### Configuration Android et CI
- `android-app/app/build.gradle.kts` configure namespace/applicationId `com.orion.assistant`, compileSdk 35, minSdk 26, targetSdk 35, Java/Kotlin 17.
- `android-app/app/src/main/AndroidManifest.xml` déclare RECORD_AUDIO, INTERNET et ACCESS_NETWORK_STATE, et une activité launcher.
- `codemagic.yaml` décrit une chaîne de compilation Android 35/NDK 27/CMake 3.22.1 et une commande `gradle :android-app:app:assembleDebug`.
- La configuration CI est une procédure déclarée, pas une preuve de compilation réussie. Aucun build n'a été lancé ni validé dans ce travail.

### Anomalies à résoudre avant intégration
1. Le CORE Kotlin n'est pas déclaré dans les paramètres Gradle.
2. Le dossier `orion-core` est incomplet dans l'arborescence visible et ne peut pas être intégré de manière sûre.
3. Le README ne documente pas l'architecture ni la procédure réelle de build.
4. La présence de deux structures Android (`android-app/app` et une autre structure `app` repérée dans l'arborescence Git) nécessite de confirmer laquelle est canonique avant toute fusion ou suppression.
5. Les ZIP 0.6.2 et 0.7.0 sont présents comme blobs Git, mais leur extraction n'a pas été réalisée ; leur contenu ne doit pas être supposé.

## Changements effectués
- Inspection en lecture seule des arbres Git, des configurations Gradle, du manifeste Android, du fichier CI et du seul fichier Kotlin de `orion-core`.
- Aucun code applicatif modifié.
- Aucun fichier source supprimé ou déplacé.
- Aucun test de compilation ou test runtime exécuté.
- Aucun test sur Infinix exécuté (volontairement reporté à la fin).

## État
- Configuration Android : partiellement documentée, cohérence globale non validée.
- CORE : présent sous forme d'un fichier isolé, intégration Gradle bloquée par contrats manquants.
- Catégorie 2.6 : moteur unifié non démontré comme intégré.
- Catégorie 2.7 : artefacts sources non retrouvés dans les éléments inspectés.
- Fondation 0.5.0 complète : toujours nécessaire pour reconstituer et intégrer les éléments sans inventer de contrats.
- Validation sur appareil : reportée à la phase finale.

## Prochaine règle d'exécution
Poursuivre les analyses et corrections qui peuvent être justifiées par les sources réellement disponibles. Avant toute modification structurelle, établir la structure canonique et les dépendances exactes. Ne jamais intégrer un module incomplet uniquement pour faire disparaître un blocage de configuration.