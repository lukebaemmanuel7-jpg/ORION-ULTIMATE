# ORION ULTIMATE — état du développement 0.6.0

Date : 6 novembre 2026

## Intégration de la version 0.5.0

- `OrionCore` devient le point d'entrée commun des messages écrits et vocaux.
- Le pipeline central utilise le même moteur llama.cpp/GGUF, la mémoire locale et la bibliothèque documentaire.
- L'historique vocal et écrit est partagé.
- La fermeture de l'écran ne décharge plus le runtime natif partagé.

## Travaux supplémentaires 0.6.0

1. Les rappels ponctuels sont persistés et restaurés après `BOOT_COMPLETED` ou mise à jour de l'application.
2. Un rappel est retiré du stockage persistant lorsqu'il est déclenché, pour éviter sa répétition au redémarrage.
3. L'affichage d'une notification est protégé si l'autorisation Android 13+ est refusée.
4. Ajout d'une recherche Web intégrée déclenchée explicitement par l'utilisateur : ORION récupère des titres, extraits et liens HTTPS, affiche les résultats dans l'application, puis ouvre la source sélectionnée.
5. La recherche indique que la requête est transmise au moteur Web; elle n'est jamais lancée automatiquement en arrière-plan.
6. Version Android : `versionName 0.6.0`, `versionCode 9`.

## Limites et validations encore nécessaires

- Le projet n'a pas été compilé avec Gradle/SDK/NDK dans l'environnement de travail.
- La recherche Web dépend d'une connexion Internet et du HTML du moteur DuckDuckGo; elle doit être testée sur réseau réel et peut échouer si le service modifie sa page ou bloque les requêtes automatisées.
- Les résultats Web sont des extraits d'orientation, pas une validation indépendante de l'exactitude des pages.
- Les rappels restent ponctuels; les récurrences et la planification calendaire ne sont pas intégrées.
- Les commandes Android avancées restent limitées; aucune action sensible ne doit être exécutée sans permission et confirmation explicite.
- L'écoute permanente dépend de la disponibilité de la reconnaissance française hors ligne et des restrictions Android/OEM.
- Le moteur GGUF, le modèle réel, l'OCR et les performances doivent encore être testés sur l'Infinix X6725.
- L'OCR reste Latin, limité aux dix premières pages des PDF scannés.

## Contrôles attendus avant APK installable

1. Exécuter les tests Python de référence.
2. Vérifier XML et YAML.
3. Compiler `:android-app:app:assembleDebug` avec Android SDK 35, NDK 27.0.12077973 et CMake 3.22.1.
4. Corriger les erreurs de compilation réelles.
5. Installer l'APK sur l'Infinix X6725 et tester : démarrage, GGUF, messages écrits/vocaux, mémoire, documents, OCR, recherche Web, rappels après reboot et stabilité.
6. Produire une version signée uniquement après validation.

**Conclusion :** les sources contiennent maintenant l'orchestration centrale, la recherche Web intégrée et la restauration des rappels. Cette version est un jalon de développement, pas un APK validé.
