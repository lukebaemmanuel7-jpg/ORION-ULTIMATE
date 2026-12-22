# ORION — continuité du développement et synchronisation du dépôt

Date : 2026-11-09  
Branche : `integration/orion-knowledge-response-1.13`

## Règle de développement

Toute évolution future doit être préparée dans le code source versionné, accompagnée de tests et documentée dans le dépôt. Une archive ZIP seule ne constitue pas une intégration du code.

## État vérifié du dépôt avant synchronisation

Le dépôt GitHub `lukebaemmanuel7-jpg/ORION-ULTIMATE` contient plusieurs lignes de développement historiques. La branche `rebuild/orion-ai-assistant-v1` présente une application Android sous `android-app/`, avec une version déclarée 0.7.2 (versionCode 16).

La source de travail locale retrouvée dans l'archive ORION 1.13.0 utilise une structure différente, notamment `app/` à la racine, et des composants qui ne sont pas encore tous présents dans la branche Android historique. Une copie isolée de quelques fichiers Kotlin serait donc susceptible de casser la compilation ou de laisser des références manquantes.

## Décision d'intégration

Cette branche de synchronisation est créée depuis `rebuild/orion-ai-assistant-v1` afin de préserver la ligne existante sans modifier `main`.

Avant de fusionner le code 1.13.0 dans l'application Android historique, il faut :
1. comparer les manifestes, modules Gradle, packages et dépendances ;
2. établir une correspondance complète entre les sources `app/` et `android-app/app/` ;
3. porter les composants de réponse et leurs réglages persistants vers les API réellement présentes ;
4. intégrer les tests Kotlin et JavaScript ;
5. exécuter la compilation Android sur GitHub Actions ;
6. vérifier l'APK généré avant toute livraison.

## Fonctionnalités attendues dans le portage

- Profils de réponse par domaine, avec niveau concis/développé/approfondi.
- Appellations personnalisables par domaine, persistées localement.
- Catalogue de commandes extensible, sans exécuter automatiquement du contenu appris.
- Recherche documentaire locale avant recours à un moteur génératif.
- Apprentissage en ligne soumis à autorisation explicite, avec provenance et limites de sécurité.
- Dictionnaire et traduction hors ligne, avec indication honnête de leur couverture.
- Tests vérifiant le routage local, la persistance et la compatibilité Android.

## Politique de validation

Ne pas annoncer une compilation APK ou un test appareil tant que le résultat correspondant n'a pas été obtenu. Ne pas fusionner dans `main` sans revue du portage et compilation réussie.
