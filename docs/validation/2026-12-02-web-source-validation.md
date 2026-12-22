# ORION — validation des sources de recherche Web

Date : 2026-12-02

## Périmètre
Renforcement du point d'entrée de `OrionUnifiedSearchEngine`, qui alimente les références transmises au CORE et les éléments susceptibles d'être persistés dans la base de connaissances.

## Modifications
- Rejette les résultats sans source.
- Rejette les sources malformées, sans hôte, ou utilisant un schéma autre que HTTP/HTTPS.
- Canonicalise les URL pour la déduplication : casse du schéma/hôte, ports HTTP/HTTPS par défaut et fragments ne créent plus de doublons.
- Conserve les autres étapes de classement, cache et tolérance aux erreurs fournisseur.
- Ajoute deux tests unitaires : rejet des sources invalides et déduplication des URL équivalentes.

## Raccordement
La validation est exécutée dans `rankAndDeduplicate`, au sein du moteur réellement appelé par le port `OrionSearchProvider`. Les résultats rejetés ne sont donc ni retournés au CORE comme références ni transmis à la persistance par le pipeline normal.

## Vérification
- Code et tests enregistrés dans la branche `integration/orion-completion-foundations-20261202`.
- Tests ajoutés : 2.
- Exécution JUnit/Gradle : NOT RUN (environnement courant sans checkout Gradle/Android SDK et dépendances du projet).
- Build APK et validation sur Infinix X6725 : NOT TESTED.
- Cette validation syntaxique d'URL ne prouve ni l'existence de la page, ni l'identité de l'éditeur, ni la véracité du contenu. Le vérificateur de preuves reste une étape distincte.

## Commits
- `25aadae01e43c53794fd18e2d93296bb592f2a96` — validation des sources dans le moteur.
- `bf370acb9f9dca41fcedf5ee27a9acc008b0fc4c` — tests de validation et canonicalisation.
- `e628c783fb74939f57e2d673e10b68b9f4e8cdd4` — correction de la forme Kotlin du validateur.

## Limites
Ce sous-ensemble « validation et déduplication des références Web » est implémenté et raccordé au moteur. Il n'est pas déclaré entièrement validé tant que les tests automatisés et le build Android n'ont pas été exécutés.
