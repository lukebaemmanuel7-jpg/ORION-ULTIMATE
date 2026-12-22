# Point 14 — Complément d'outillage d'intégration et CI

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`

Ce complément ajoute des contrôles exécutables au registre principal
`POINT_14_INTEGRATION_AND_RELEASE_VALIDATION.md`. Il ne remplace aucune gate
et ne transforme pas un contrôle statique en validation d'exécution.

## 1. Audit structurel en lecture seule

Commande depuis la racine du dépôt :

```sh
python scripts/orion_integration_audit.py
python scripts/orion_integration_audit.py --json
```

Le script vérifie la présence des fichiers essentiels, l'inclusion du CORE,
la dépendance Android → CORE, les frontières Kotlin/JVM, les points de
raccordement Termux, l'utilisation de `ORION_DATA_ROOT`, le pont historique
opt-in et la présence des workflows.

- Il ne lit pas le dossier personnel `ORION_DATA/data`.
- Il ne lance aucune action sur le téléphone, le microphone ou le réseau.
- Il ne compile pas Kotlin/Python, n'exécute pas les tests métier et ne génère
  aucun APK.
- Les avertissements (par exemple absence du Gradle Wrapper) sont distincts
  des erreurs bloquantes.
- Un résultat PASS signifie uniquement que les relations structurelles
  vérifiées sont visibles dans les sources.

## 2. Workflow Android sans livraison APK

`.github/workflows/orion-android-compile.yml` ajoute une porte CI dédiée :
- JDK 17;
- Android SDK 35 / Build Tools 35.0.0;
- NDK 27.0.12077973;
- CMake 3.22.1;
- Gradle 8.9;
- compilation Kotlin Android et tests unitaires;
- compilation CMake/JNI séparée.

Le workflow n'exécute ni `assembleDebug`, ni `assembleRelease`, ne publie pas
d'APK et ne modifie aucune donnée utilisateur. Les tests instrumentés sur
appareil/émulateur restent une porte séparée.

## 3. Portes CI complètes

| Workflow | Couverture | Ne prouve pas |
|---|---|---|
| `orion-core-jvm.yml` | compilation et tests CORE JVM | Android, NDK, appareil |
| `orion-termux-python.yml` | syntaxe et tests Python Termux | Termux réel, Qwen, permissions Android |
| `orion-android-compile.yml` | compilation Kotlin Android, tests unitaires, CMake/JNI | APK installable, tests instrumentés, appareil physique |

Les trois workflows doivent être exécutés sur un runner disponible. Un run
qui échoue avant la première étape, avec zéro step et aucun log, est classé
BLOCKED/CI-INFRASTRUCTURE; il ne constitue pas un résultat de compilation.

## 4. Gradle Wrapper

Le dépôt ne contient pas actuellement `gradlew` ni
`gradle/wrapper/gradle-wrapper.properties`. Les workflows épinglent donc
Gradle 8.9 via setup-gradle, et les commandes locales nécessitent une
installation Gradle compatible. L'ajout d'un Wrapper exige d'abord de
confirmer la distribution officielle, son SHA-256 et les politiques de
distribution; aucun binaire wrapper non vérifié n'est ajouté.

## 5. État des validations

Au moment de l'ajout :
- audit structurel : script ajouté, exécution non confirmée;
- workflow Android : ajouté, exécution non confirmée;
- workflow CORE : run récent en échec avant toute étape (0 steps);
- workflow Python : run récent en échec avant toute étape (0 steps);
- tests source : ne pas marquer PASS tant qu'un runner n'a pas publié les
  rapports d'exécution;
- Android/NDK, Termux réel, fédération réseau et Infinix : NOT TESTED.

La PR reste en brouillon et non fusionnée. Aucun APK n'est généré par ce
complément.
