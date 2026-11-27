# ORION — plan d'intégration progressive

## Principe
Le projet Android existant reste l'application hôte. Les fonctionnalités déjà présentes dans son interface classique (accueil, thèmes, messagerie, voix, mémoire, modules et paramètres) sont conservées. Les nouveaux moteurs sont ajoutés dans le package `com.orion.assistant.core` pour éviter de casser le package historique.

## Modules ajoutés
- `OrionBrainOrchestrator` : point d'entrée commun, réponses locales de secours et routage des intentions.
- `OrionMemoryEngine` : historique JSON et faits mémorisés dans `filesDir/ORION_DATA`.
- `OrionCommandEngine` : interprétation limitée des intentions connues ; aucune commande shell arbitraire.
- `OrionModelManager` : inventaire des modèles GGUF et vérification des fichiers ; ne lance pas encore l'inférence native.

## Ce qui n'est pas encore connecté
- Runtime GGUF/llama.cpp : le gestionnaire prépare les fichiers, mais aucune génération locale n'est prétendue active.
- Recherche web automatique : le navigateur peut être ouvert par demande explicite, mais aucun scraping ni apprentissage web en arrière-plan n'est effectué.
- Pont Termux : non démarré automatiquement ; son intégration nécessite les autorisations Termux côté appareil.
- Import PDF/documents : à ajouter avec Storage Access Framework.
- Authentification renforcée : à relier à Android BiometricPrompt/Keystore.
- Tests et compilation Android : doivent être exécutés sur un runner Gradle.

## Données
Les fichiers sont stockés dans l'espace privé de l'application sous `filesDir/ORION_DATA`. Ils ne sont pas inclus dans l'APK. Une fonction d'export vers un dossier partagé choisi par l'utilisateur reste à développer.

## Étape suivante
Brancher `OrionBrainOrchestrator.process()` à `MainActivity.processMessage()`, puis relier les actions d'interface aux intentions. Ensuite ajouter les tests unitaires et lancer `assembleDebug`.
