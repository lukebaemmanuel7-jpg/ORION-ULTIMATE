# ORION — raccordement du CORE aux dépôts DATA

Date : 2026-12-01  
Branche : `audit/foundation-0.5.0-integration-status-20261201`

## Changements effectués

- Ajout de `OrionFileDataStore` dans le source set Android existant, sans créer un second CORE ni un nouveau module Gradle.
- Deux dépôts distincts exposés au même CORE : mémoire utilisateur et connaissances.
- Persistance locale dans des fichiers UTF-8 TSV à champs Base64URL :
  - `data/memory/memory.tsv`
  - `data/knowledge/knowledge.tsv`
- Recherche lexicale avec pondération du titre, limite de résultats et déduplication des entrées identiques.
- Raccordement des deux dépôts à l'unique instance `OrionCore` initialisée par `MainActivity`.
- Ajout de commandes explicites de mémorisation : « mémorise que… », « souviens-toi que… », « retiens que… ». Seules ces demandes explicites écrivent une nouvelle mémoire.
- Le stockage conserve une structure de dossiers séparant mémoire et connaissances. Le format est réutilisable, mais l'emplacement actuel est le répertoire privé de l'application via `filesDir/data`.

## Fichiers modifiés ou ajoutés

- `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt` (nouveau)
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `tools/orion-core-smoke/OrionCoreSmoke.kt`
- `tools/orion-core-smoke/verify.sh`
- `docs/foundation-0.5.0/ORION_CORE_DATA_INTEGRATION_2026-12-01.md` (ce rapport)

## Vérification

- Le test reproductible couvre l'écriture, la déduplication, la séparation mémoire/connaissances, la recherche, la réouverture du dépôt et la persistance.
- Le script `verify.sh` compile désormais le CORE, le dépôt DATA et les tests ensemble avec `kotlinc`.
- **Tests exécutés dans cette étape : NON** — le connecteur GitHub permet de modifier et relire les sources, mais ne fournit pas ici d'environnement Kotlin local pour lancer le script. Les tests sont ajoutés, pas déclarés PASS.
- Relecture GitHub après commit effectuée pour les cinq fichiers listés ; les contenus et SHA de blobs ont été récupérés avec succès. Cette relecture confirme l'enregistrement, pas la compilation.

## Limites et éléments non revendiqués

- Le `OrionModelGateway` reste `UnavailableOrionModelGateway` : aucun moteur GGUF/Qwen n'est connecté à l'APK à ce stade.
- Aucun import PDF/DOCX/OCR ni acquisition Web n'alimente encore le dépôt de connaissances.
- Le stockage actuel est privé à l'application, non chiffré et non synchronisé avec Termux. Ne pas y enregistrer de secrets ou de données sensibles.
- Les adaptateurs Android/Termux, l'emplacement DATA commun exportable, Keystore, synchronisation et contrôle des conflits restent à raccorder.
- La recherche est lexicale ; elle ne remplace pas la recherche sémantique du modèle.
- Aucune compilation APK, exécution Gradle ou validation sur appareil n'a été réalisée dans cette étape.
