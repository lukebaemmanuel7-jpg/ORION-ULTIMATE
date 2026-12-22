# Intégration du moteur GGUF / llama.cpp

## État de développement
- `src/main/cpp/CMakeLists.txt` récupère llama.cpp et compile une bibliothèque JNI `orion_llama` pour Android arm64-v8a.
- `native-lib.cpp` implémente le chargement/déchargement du modèle, l'initialisation du contexte, la tokenisation et la génération greedy.
- `LlamaCppBridge.kt` expose les appels JNI au code Kotlin.
- `GgufModelStore.kt` importe un fichier `.gguf` choisi via Storage Access Framework dans le stockage privé de l'application et vérifie la signature `GGUF`.
- `MainActivity` permet d'importer, charger et décharger le modèle; les messages utilisent le modèle chargé et incluent une courte mémoire et un extrait de conversation. Sans modèle chargé, le moteur de base local répond honnêtement sur ses capacités limitées.

## Paramètres conservateurs
- ABI cible : `arm64-v8a`.
- Contexte : 768 tokens.
- Batch : 128 tokens, réduit pour limiter les pics mémoire.
- Génération : 128 tokens maximum par réponse.
- Échantillonnage : greedy pour limiter le coût et garantir un comportement reproductible.

## Limites et validations indispensables
1. Le code natif est maintenant épinglé sur le tag `b5600` de llama.cpp afin de rendre la récupération reproductible. La compatibilité exacte des API JNI reste à confirmer par compilation.
2. Le workflow GitHub Actions installe JDK 17, Android SDK 35, NDK `27.0.12077973`, CMake `3.22.1` et Gradle 8.9, puis lance `:android-app:app:assembleDebug` pour ARM64.
3. Dans l'environnement local de cette session, aucun Gradle, Android SDK ou NDK n'est installé. La compilation APK n'a donc pas été exécutée ici et le workflow distant n'a pas été déclenché.
4. Aucun fichier GGUF réel n'a été chargé; l'inférence sur appareil n'est pas validée.
4. Les modèles doivent être des GGUF instruct/chat adaptés à la RAM disponible. Sur un téléphone d'environ 3,7 Gio de RAM, commencer par un petit modèle quantifié (Q4) et surveiller la mémoire; éviter les modèles volumineux.
5. Les modèles peuvent exiger un format de conversation propre à leur famille. Le prompt générique actuel n'applique pas encore automatiquement le template propre à chaque modèle.
6. La génération est synchrone dans un exécuteur de fond. Le streaming token par token, l'annulation utilisateur et la reprise après pression mémoire restent à faire.

## Procédure de validation
- Compiler depuis Android Studio / GitHub Actions avec JDK 17, Android SDK 35, NDK installé et CMake 3.22.1.
- Vérifier que `liborion_llama.so` est présent dans l'APK pour `arm64-v8a`.
- Installer sur l'Infinix X6725, importer un petit GGUF instruct, charger le modèle, tester plusieurs questions en français, puis décharger le modèle.
- Contrôler les journaux Android et la mémoire; vérifier que l'application reste utilisable après déchargement.
