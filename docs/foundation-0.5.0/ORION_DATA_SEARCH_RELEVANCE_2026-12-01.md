# ORION — Amélioration de la pertinence de recherche dans DATA

Date : 2026-12-01  
Branche : `audit/foundation-0.5.0-integration-status-20261201`  
Commit code : `5ddd816e5910911c6307db6be9f278a51dfbf959`

## Audit de l'existant

Le dépôt mémoire/connaissances commun utilisait une recherche lexicale simple : 3 points par terme trouvé dans le titre et 1 point dans le contenu. Les mots-outils français pouvaient donc peser dans la requête, la couverture des termes n'était pas explicitement valorisée et les résultats de score égal dépendaient uniquement de l'ordre stable implicite.

## Changement effectué

Fichier :
- `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`

Améliorations du classement :
- normalisation commune des accents, séparateurs et espaces ;
- filtrage des mots-outils français avant le calcul de pertinence ;
- priorité renforcée aux termes présents dans le titre ;
- bonus de couverture lorsque plusieurs termes significatifs de la demande correspondent ;
- bonus de correspondance de phrase normalisée ;
- départage des scores égaux en faveur de l'entrée la plus récente.

Les interfaces `OrionMemoryRepository` et `OrionKnowledgeRepository`, les fichiers DATA et le format de stockage restent inchangés. Il s'agit toujours d'une recherche lexicale améliorée, pas d'une recherche sémantique ni d'une compréhension par modèle.

## Vérifications

- ✅ Source récupérée sur la branche de travail avant modification.
- ✅ Modification ciblée du bloc de classement et de la normalisation.
- ✅ Commit GitHub : `5ddd816e5910911c6307db6be9f278a51dfbf959`.
- ✅ Source relue après commit ; blob : `c64e64528b156e3d6439b026150fe09c74a8458e`.
- ✅ 7 contrôles statiques PASS : normalisation accents, filtrage stopwords, pondération titre, couverture, bonus phrase, tie-break récent et maintien des dépôts partagés.
- ❌ Tests Kotlin automatisés non exécutés dans cette étape.
- ❌ Compilation APK et validation sur Infinix non réalisées ; quota de compilation précédemment signalé épuisé.

## Limites

- Recherche par mots, sans synonymes, embeddings ni expansion sémantique.
- La liste de mots-outils est une liste française fixe.
- Les correspondances partielles restent possibles ; aucun seuil de confiance n'est encore exposé à l'interface.
- Le comportement doit encore être confirmé par des tests d'exécution sur un jeu de données multilingue et sur appareil.

## Résultat

Le moteur de recherche local DATA classe mieux les souvenirs et connaissances pertinents pour une requête en langage courant, sans créer de dépôt parallèle. Intégration vérifiée au niveau source uniquement.
