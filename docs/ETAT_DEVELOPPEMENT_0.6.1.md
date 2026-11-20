# ORION ULTIMATE — état du développement 0.6.1

Date : 6 novembre 2026

## Correctifs de cohérence centrale

- `MainActivity` récupère désormais `GgufModelStore`, `NativeOrionEngine` et `DocumentStore` depuis l'instance singleton `OrionCore`.
- L'interface et `VoiceService` utilisent donc les mêmes objets applicatifs, et non des instances parallèles partageant seulement les mêmes fichiers de stockage.
- Les actions de mémoire, l'historique, les documents importés et le modèle GGUF sont raccordés à ces objets communs.
- Le diagnostic affiche le statut de la recherche Web intégrée.
- Le receiver de restauration des rappels est non exporté, afin de limiter sa surface d'exposition aux applications tierces.
- Version Android : `versionName 0.6.1`, `versionCode 10`.

## Vérifications réalisées dans l'environnement disponible

- Tests Python de référence et tests de cohérence Android : 41 réussis, 4 sous-tests réussis.
- `git diff --check` : aucune erreur d'espacement ou de patch.
- XML Android : Manifest et styles analysables.
- YAML : workflows GitHub Actions, extraction et Codemagic analysables.
- Compilation Kotlin ciblée de `ReminderScheduler` et `WebSearchClient` avec stubs locaux : réussie (avertissements de paramètres inutilisés dans les stubs uniquement).
- Correctif cumulatif testé à blanc et appliqué sur une copie propre de la base source.

## Blocages de validation Android

La compilation complète `:android-app:app:assembleDebug` n'a pas pu être lancée ici : Gradle, Android SDK, NDK et `adb` ne sont pas installés dans l'environnement. L'accès réseau sortant/DNS est également indisponible, empêchant de télécharger les outils et la dépendance `llama.cpp`.

En conséquence, les points suivants restent **non vérifiés** :

1. Compilation Kotlin Android complète avec les vraies API AndroidX, PDFBox, ML Kit et Jsoup.
2. Compilation C++ JNI contre llama.cpp b5600 pour ARM64.
3. Génération et installation d'un APK.
4. Inférence avec un modèle GGUF réel.
5. Essais sur Infinix X6725 : mémoire, température, voix, documents, OCR, recherche Web, notifications et redémarrage.

## État de livraison

Le code source 0.6.1 est un jalon de développement amélioré, pas un APK validé. Ne pas le présenter comme prêt à installer avant une compilation CI réussie et un test réel sur le téléphone cible.
