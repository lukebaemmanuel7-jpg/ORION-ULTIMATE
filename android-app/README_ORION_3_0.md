# ORION ULTIMATE 3.0 — Android

## Application
- Le modèle conversationnel est exécuté côté serveur Termux via `brain.py` et le serveur local compatible OpenAI attendu sur `127.0.0.1:8080`. L'APK est le client Android natif ; elle ne prétend pas embarquer `libllama` ni le modèle GGUF.
- Le paquet serveur Termux doit être installé séparément ; l'APK seule ne peut pas répondre si le serveur ORION/Qwen n'est pas démarré.
- Android natif, package `com.orion.assistant`.
- Interface Jarvis par défaut, avec les thèmes Futuriste, Minimaliste et Personnalisé conservés.
- Connexion au serveur Termux par défaut sur `http://127.0.0.1:8001`.
- Connexion authentifiée par `/auth/login`; jeton conservé dans `EncryptedSharedPreferences`.
- Conversations transmises au serveur par `POST /chat`.

## Voix hors ligne
- Vosk Android embarqué dans l'APK.
- Modèle français `vosk-model-small-fr-0.22`.
- Modèle anglais `vosk-model-small-en-us-0.15`.
- La langue est sélectionnable dans l'écran vocal.
- Le microphone et la reconnaissance fonctionnent localement ; seuls les textes finaux sont envoyés au serveur.
- Synthèse vocale Android avec sélection FR/EN.
- Service vocal au premier plan avec permission microphone.

## Compilation
GitHub Actions télécharge les deux modèles Vosk pendant la préparation Gradle, compile `:android-app:app:assembleDebug` et publie l'APK comme artefact `ORION-ULTIMATE-3.0-APK-FR-EN`.

## Serveur Termux
Le serveur doit être démarré sur le même téléphone et écouter sur `127.0.0.1:8001`. L'APK ne lance pas automatiquement Termux et ne démarre pas le serveur à distance. Le premier compte serveur doit être initialisé avec `ORION_ADMIN_PASSWORD`; aucun mot de passe par défaut n'est fourni.

## Limites
- Le runtime llama.cpp et le modèle GGUF ne sont pas inclus dans l'APK 3.0 actuelle ; ils restent côté Termux. Le serveur Termux appelle `brain.py`, qui attend llama.cpp server sur `127.0.0.1:8080`.
- Le serveur Termux n'est pas démarré automatiquement par Android : il faut l'installer et le lancer séparément.
- L'utilisateur doit ouvrir l'application et activer le service vocal ; ce n'est pas une écoute permanente lorsque l'application est fermée.
- La détection FR/EN est sélectionnée manuellement, pas une reconnaissance automatique de phrases mélangeant les deux langues.
- Une compilation réussie ne remplace pas un essai sur le téléphone réel.
