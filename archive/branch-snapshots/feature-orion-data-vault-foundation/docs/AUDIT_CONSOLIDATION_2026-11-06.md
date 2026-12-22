# ORION ULTIMATE — audit et consolidation (06/11/2026)

## Base retenue
- Interface et configuration Android récente : `ORION-ULTIMATE-main`.
- Socle fonctionnel historique : `ORION_ULTIMATE_3.0.0_ALPHA03`.
- Package Android unifié pour les composants portés : `com.orion.assistant`.

## Consolidation réalisée dans cette copie de travail
- Portage de `LocalMemoryStore.kt` et `NativeOrionEngine.kt` dans le package courant.
- Portage de `VoiceService.kt` et adaptation de ses identifiants d'action.
- Fusion des permissions microphone, service de premier plan et notifications dans le manifeste.
- Désactivation de la sauvegarde Android automatique de l'application.
- Conservation de l'interface récente comme activité principale.

## À ne pas considérer comme validé
- Le moteur Kotlin historique est déterministe : ce n'est pas un LLM.
- Le pont GGUF/llama.cpp et le routage de la messagerie sont écrits dans la copie consolidée, mais ils ne sont pas encore validés par une compilation Android ni par une génération sur modèle réel.
- Les sources JNI/CMake mal imbriquées de l'archive récente ont été écartées et remplacées par une arborescence native propre dans `android-app/app/src/main/cpp/`.
- Les fonctions Internet, documents, gestion de fichiers, rappels et modules avancés Python ne sont pas automatiquement intégrés à l'APK.
- La compilation Android et le test sur téléphone n'ont pas été réalisés ici.

## Prochaines corrections indispensables
1. Corriger et tester l'arborescence Gradle Android.
2. Implémenter le vrai pont JNI et une version llama.cpp Android reproductible.
3. Relier `NativeOrionEngine` à `MainActivity`, puis substituer le backend LLM quand il est disponible.
4. Relier les commandes vocales au contrôleur de conversation et vérifier les restrictions Android.
5. Ajouter des tests instrumentés et produire l'APK depuis GitHub Actions.

## Mise à jour — intégration GGUF (travail en cours)
Le 2026-11-06, ajout du squelette complet d'intégration llama.cpp : CMake FetchContent, bibliothèque JNI C++, pont Kotlin, import privé et validation de signature GGUF, contrôles de chargement/déchargement dans l'écran Intelligence et routage asynchrone des messages vers le modèle chargé. Le moteur de secours reste explicite lorsqu'aucun modèle n'est chargé.

**Non validé** : compilation Android/NDK, API exacte de la révision llama.cpp récupérée, chargement d'un vrai GGUF, génération réelle et stabilité mémoire sur l'Infinix. CMake est maintenant épinglé sur le tag `b5600`; la compatibilité exacte de l’API JNI doit encore être confirmée par le build Android. Le template de conversation spécifique aux modèles et le streaming ne sont pas encore implémentés.


## Mise à jour — préparation de compilation GGUF
- Révision llama.cpp fixée sur le tag `b5600` au lieu de `master`.
- Configuration CMake CPU-only Android, `GGML_NATIVE=OFF`, OpenMP/Vulkan/CUDA/llamafile/OpenSSL désactivés, bibliothèques statiques.
- Batch natif ramené à 128 et nombre de threads à 3 pour limiter les pics de mémoire sur le téléphone cible.
- Workflow GitHub Actions renforcé : SDK 35, NDK 27.0.12077973, CMake 3.22.1, Gradle 8.9 et build ARM64.
- Suppression de la déclaration de permission microphone dupliquée dans le manifeste.
- Vérification locale : XML valides, délimiteurs Kotlin/C++ équilibrés, `LlamaCppBridge.kt` compilé isolément.
- Toujours non validé : build Gradle/APK, compilation JNI contre llama.cpp, chargement d'un GGUF et test sur appareil (outils Android absents localement).


## Fusion complémentaire des deux projets — 06/11/2026
- La racine active conserve le projet Android `ORION-ULTIMATE-main` et les changements récents GGUF.
- Les composants Android utiles d'Alpha03 sont portés dans le package `com.orion.assistant`.
- Les modules Python historiques non encore portés sont conservés dans `legacy/python_reference/` comme sources de migration; ils ne sont pas lancés par l'APK.
- Le prototype web historique est conservé dans `legacy/web_prototype/` comme référence.
- Les bases de données de l'utilisateur, les archives de sauvegarde et les secrets n'ont pas été recopiés dans l'arborescence active.
- Un tableau de correspondance des modules reste à établir; la présence d'un module Python historique ne signifie pas que sa fonction est déjà disponible dans Android.

## Vérifications après fusion complémentaire
- 68 fichiers Python historiques : compilation syntaxique réussie.
- Manifeste et styles XML : valides.
- Suite historique : 31 tests réussis et 4 sous-tests réussis; 2 tests portant sur les données de projets/catalogue ont été écartés, car les bases et données personnelles Alpha03 ne sont pas recopiées.
- Ces résultats ne remplacent pas un build Gradle/NDK ni un essai de génération GGUF sur téléphone.
