# ORION — durcissement des demandes de clarification

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Changement réalisé

Le pipeline local de compréhension demande maintenant une précision pour davantage de références conversationnelles sans antécédent exploitable :
- « Résume ça »
- « Fais pareil » / « Fais de même »
- « Compare les deux » sans éléments identifiés
- « Continue » ou « Développe davantage » sans contexte

Les formulations contenant un objet explicite restent acceptées sans clarification :
- « Explique le réseau »
- « Compare les deux téléphones »
- « Résume ce document »

Les règles sont appliquées après normalisation française (accents, casse et espaces), sans modèle distant.

## Tests ajoutés

Deux tests couvrent les formulations ambiguës et les objets explicites. Ils sont enregistrés dans `OrionIntelligencePipelineTest`, mais n'ont pas été exécutés dans cet environnement.

## Traçabilité des capacités

Cette amélioration renforce les capacités Phase 1 n°20 (« Demande de précisions lorsque nécessaire ») et Phase 2 n°12 (« Questions de clarification »), déjà classées PARTIAL. Aucun statut supérieur n'est revendiqué.

## Limites

- La clarification est fondée sur des motifs déterministes, pas sur une résolution sémantique générale.
- La pertinence d'un contexte antérieur reste dépendante de l'historique transmis au CORE.
- Pas de compilation, test JUnit exécuté, CI, APK ou validation sur appareil confirmés.
