# ORION — extraction de propositions Web traçables

Date : 2026-12-02

## Réalisation
- Ajout de `OrionWebClaimExtractor` dans le CORE.
- Extraction déterministe de propositions candidates à partir des extraits récupérés.
- Chaque candidat conserve l'extrait exact, le titre et une URL HTTP(S) normalisée.
- Bornes : 20 sources, 12 000 caractères par source, 40 candidats au total, 600 caractères par proposition.
- Rejet des URL sans hôte, non HTTP(S) ou contenant des identifiants intégrés.
- Tests ajoutés pour la traçabilité, les URL invalides et les limites.

## Limite essentielle
L'extraction ne prouve pas qu'un extrait soutient sémantiquement une proposition. Les candidats ne sont donc pas convertis automatiquement en `OrionEvidenceClaim`, et aucun verdict de vérité n'est produit. Le raccordement d'un évaluateur sémantique avec contrôle de l'extrait source reste nécessaire.

## Validation
Tests ajoutés mais non exécutés dans cet environnement : Gradle/JUnit et CI non disponibles au moment de ce commit. Aucune validation Android ou Infinix revendiquée.
