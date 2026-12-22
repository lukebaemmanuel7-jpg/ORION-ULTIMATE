# ORION ULTIMATE 3.0.0-alpha01 — première étape de migration native

## Objectif permanent
ORION doit fonctionner depuis son APK Android, sans Python, Termux, serveur local externe ni connexion loopback. Cette version alpha commence cette migration ; elle ne prétend pas encore fournir toutes les capacités historiques.

## Réalisé dans cette étape
- Ajout de `NativeOrionEngine`, moteur Kotlin embarqué dans l'application.
- L'interface texte appelle directement le moteur Kotlin.
- Le service vocal appelle directement le même moteur Kotlin.
- Suppression des appels HTTP vers `127.0.0.1:8001` dans l'application Android.
- Suppression de la permission Android `INTERNET` devenue inutile pour ces fonctions natives de base.
- Ajout de `LocalMemoryStore`, une mémoire SQLite locale à l'APK.
- Commandes natives initiales : salutations, présentation, aide, heure, date, diagnostic matériel, mémorisation et rappel de faits.
- Version Android portée à `3.0.0-alpha01`.

## Ce qui n'est PAS encore réalisé
- Le moteur conversationnel avancé / LLM local n'est pas encore intégré.
- La recherche Internet n'est pas encore migrée vers les API Android.
- La migration des anciennes mémoires Python vers SQLite Android n'est pas encore disponible.
- Vision, synchronisation multi-appareils et contrôle distant réel restent à développer.
- La reconnaissance vocale dépend toujours du service de reconnaissance hors ligne fourni par Android et disponible sur l'appareil.
- Le fonctionnement permanent en arrière-plan reste soumis aux restrictions Android et aux choix de l'utilisateur.

## Compilation
Le projet Android est dans `android-app/`. La compilation debug est définie dans `.github/workflows/android-apk.yml` et peut être lancée via GitHub Actions. Aucun APK n'est déclaré validé tant que cette compilation et un test sur le Infinix X6725 n'ont pas été réalisés.

## Données
La nouvelle mémoire SQLite est stockée dans l'espace privé de l'application (`orion_native_memory.db`). La désinstallation de l'application peut supprimer ces données : prévoir une fonction d'export/import avant usage important.
