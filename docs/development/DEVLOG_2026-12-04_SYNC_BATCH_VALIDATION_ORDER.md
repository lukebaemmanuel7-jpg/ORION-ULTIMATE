# ORION — validation des lots avant staging et anti-rejeu

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`

## Constat

Le gestionnaire de réception vérifiait la signature et l'identité du pair, puis persistait l'enveloppe et validait le numéro de séquence anti-rejeu avant de décoder et contrôler le lot applicatif. Un pair approuvé pouvait donc envoyer un message correctement signé mais dont le JSON de lot était invalide : le numéro de séquence pouvait être consommé et une enveloppe malformée conservée dans la boîte d'approbation.

## Correction

- Décodage JSON et validation de la structure du lot avant tout staging.
- Exigence d'un objet JSON, d'un `batch_id` non vide limité à 128 caractères et d'une liste `items`.
- Aucun ACK, staging ou engagement de séquence pour un lot invalide.
- Conservation de l'ordre staging durable puis engagement anti-rejeu pour les lots valides.

## Tests ajoutés

- Lot signé malformé rejeté sans staging ni consommation de séquence.
- Réutilisation de la même séquence par un lot corrigé et valide.
- Rejet des identifiants de lot vides/trop longs et d'un champ `items` de type incorrect.

## Validation

Les tests ont été ajoutés au dépôt. Leur exécution CI doit être confirmée sur le commit de tête après cette série de changements ; aucune réussite CI n'est présumée dans ce journal.

## Limites restantes

Cette correction durcit uniquement la frontière de réception et de mise en attente. Elle ne démontre pas à elle seule l'application transactionnelle des lots, le transport TLS/mTLS, ni la synchronisation bidirectionnelle complète.
