# JARVIS INSPIRED — Android prototype

Statut : prototype indépendant 0.1.0, non substitué à ORION.

## Objectif
Construire une application Android originale inspirée de l'esthétique et de l'expérience d'un assistant futuriste de science-fiction. Le projet n'utilise aucun logo, voix, asset, scénario ou code propriétaire Marvel/Disney.

## Première livraison
- Application Android indépendante : package `com.assistant.jarvis`.
- Tableau de bord plein écran sans barre d'action.
- Noyau circulaire animé dessiné nativement, sans dépendance graphique externe.
- Trois panneaux interactifs de démonstration.
- Mention explicite des fonctions qui ne sont pas encore raccordées : aucun faux moteur IA.

## Compilation
Depuis le dossier `jarvis` avec Gradle 8.9 et Android SDK 35 :

```sh
gradle assembleDebug
```

APK attendu : `jarvis/app/build/outputs/apk/debug/app-debug.apk`.

## Architecture cible
1. `AssistantOrchestrator` : orchestration indépendante de l'interface.
2. `LocalModelEngine` : moteur GGUF/llama.cpp.
3. `RemoteModelEngine` : fournisseur distant optionnel, clé conservée dans Android Keystore.
4. `VoiceController` : reconnaissance et synthèse vocales avec permission et état d'écoute visibles.
5. `MemoryRepository` : mémoire chiffrée, opt-in et effaçable.
6. `TaskRouter` : liste blanche d'actions Android, confirmation avant action sensible.
7. `SystemInfoRepository` : informations accessibles par les API Android.

## Priorités
- P0 : compiler et installer le shell UI.
- P1 : connecter un moteur de conversation et gérer les erreurs/annulations.
- P2 : intégrer GGUF optimisé pour les appareils modestes.
- P3 : voix, mémoire facultative, recherche et actions Android limitées.
- P4 : tests, accessibilité, consommation mémoire et sécurité.

Chaque module devra fonctionner réellement avant d'être présenté comme disponible. Les fonctions réseau nécessitent une connexion ; les fonctions locales dépendent du matériel et du modèle.
