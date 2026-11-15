# ORION ULTIMATE 3.0 — Android

## Application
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
- L'utilisateur doit ouvrir l'application et activer le service vocal ; ce n'est pas une écoute permanente lorsque l'application est fermée.
- La détection FR/EN est sélectionnée manuellement, pas une reconnaissance automatique de phrases mélangeant les deux langues.
- Une compilation réussie ne remplace pas un essai sur le téléphone réel.
