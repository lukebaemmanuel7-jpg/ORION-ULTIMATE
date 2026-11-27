# Audit de l'intégration native GGUF — 27 novembre 2026

## Constat vérifié sur la branche d'intégration

Le module Android actif est `:android-app:app`, avec les sources Kotlin sous `android-app/app/src/main/java`.

Les fichiers natifs trouvés sont rangés sous un chemin imbriqué anormal :
- `android-app/app/src/main/android-app/app/src/main/cpp/CMakeLists.txt`
- `android-app/app/src/main/android-app/app/src/main/cpp/android-app/app/src/main/cpp/native-lib.cpp`
- `android-app/app/src/main/android-app/app/src/main/cpp/android-app/app/src/main/java/com/orion/assistant/LlamaBridge.kt`

Le CMakeLists présent appelle `add_subdirectory(llama.cpp)`, mais aucun dossier `llama.cpp` n'est présent à côté de ce fichier dans le répertoire natif vérifié. Le module `app/build.gradle.kts` ne configure pas non plus `externalNativeBuild` ni CMake.

Le pont Kotlin ne déclare actuellement qu'une méthode `nativeStatus()`. Le code C++ renvoie une chaîne de statut statique ; il ne charge pas de modèle GGUF et ne génère aucun texte.

## Décision

Ne pas déplacer ni brancher ces fichiers en l'état : cela donnerait une fausse impression d'inférence active et risquerait de casser la compilation Android. Les sources natives sont conservées comme éléments de travail à réconcilier.

## Étapes nécessaires avant activation de llama.cpp

1. Récupérer une version source llama.cpp explicitement choisie et compatible avec Android/NDK.
2. Replacer le CMakeLists et les sources JNI sous le vrai dossier `android-app/app/src/main/cpp`.
3. Configurer `externalNativeBuild`, CMake et les ABI ciblées, en priorité `arm64-v8a` pour l'Infinix X6725.
4. Étendre le pont JNI pour ouvrir un modèle depuis le dossier de données ORION, gérer le contexte, générer en flux et libérer correctement les ressources.
5. Limiter threads, contexte et mémoire pour le SoC/RAM du téléphone.
6. Compiler et tester sur l'appareil avant de déclarer le moteur opérationnel.

## Limite de validation

Aucune compilation ni exécution native n'a été effectuée dans cet audit.