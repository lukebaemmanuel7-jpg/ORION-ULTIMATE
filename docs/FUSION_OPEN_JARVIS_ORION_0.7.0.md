# ORION ULTIMATE 0.7.0 — fusion Open Jarvis + ORION

## Base et composants
- Application Android identifiée `com.orion.assistant`.
- Interface d'accueil Compose inspirée de l'architecture UI de Open Jarvis, redessinée et renommée ORION.
- Modules Android Open Jarvis conservés sous `com.openjarvis.*` : agent, skills, fournisseurs LLM, Graphify, vision, accessibilité, overlay, automatisation, mémoire de tâches et MCP.
- Moteur ORION conservé sous `com.orion.assistant.core` : OrionCore, mémoire locale, import GGUF, pont JNI/llama.cpp, documents et rappels.
- Ancienne interface programmatique ORION conservée comme `LegacyOrionActivity`.
- Licence MIT du projet Open Jarvis conservée dans `LICENSE_OPEN_JARVIS_MIT`.

## Interface livrée dans cette fusion
- HUD ORION avec noyau central animé et état du moteur.
- Thèmes JARVIS, NEBULA, CYBER, MATRIX, GHOST, AURORA et PERSONNALISÉ.
- Navigation interne vers conversation, intelligence, documents, mémoire, rappels, communications, éditeur et réglages.
- Éditeur permettant de choisir un thème et d'afficher/masquer les modules sur l'accueil.
- État RAM libre et batterie.
- Communications dans un espace isolé : ouverture de l'application SMS Android, sans lecture/envoi automatique de messages.
- Import de documents et de GGUF via le sélecteur Android.
- Chat relié à `OrionCore.respond()` et rappels reliés au planificateur local.

## Sécurité et permissions
Les services d'accessibilité, d'écoute des notifications et l'overlay sont présents comme fonctions facultatives; l'utilisateur doit les activer lui-même dans Android. Le démarrage de l'application ne bloque pas sur ces autorisations. L'application n'accorde pas elle-même ces accès.

## Limites à valider
- Cette archive est une intégration de sources, pas une preuve de build réussi.
- La compilation Gradle/NDK et l'API exacte de llama.cpp b5600 restent à valider sur GitHub Actions.
- Les écrans Agent/Skills/MCP hérités de Open Jarvis sont conservés comme composants de code, mais leur orchestration complète avec OrionCore n'est pas encore unifiée.
- Le tableau de bord est fonctionnel pour les actions effectivement raccordées; l'éditeur permet actuellement les thèmes et la visibilité des modules, pas le déplacement libre/resize des widgets.
- La recherche réseau, l'écoute permanente du mot-clé « orion réveille-toi », le contrôle complet des apps et le streaming GGUF ne sont pas déclarés comme terminés.
- Aucun test réel n'a été effectué sur l'Infinix X6725 dans cet environnement.

## Compilation
Workflow GitHub Actions : `.github/workflows/android-apk.yml`. La compilation native récupère llama.cpp au tag épinglé `b5600`. En cas d'échec, utiliser le premier message d'erreur Gradle/CMake comme point de correction; ne pas considérer un simple upload d'artefact comme validation d'exécution sur téléphone.
