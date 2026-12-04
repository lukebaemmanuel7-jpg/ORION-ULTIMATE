# ORION — Liaison stricte entre usage et algorithme cryptographique

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`

## Changement réalisé

Le contrat commun des fournisseurs de clés valide désormais la compatibilité entre la finalité d'une clé et son algorithme :

- intégrité : HMAC-SHA256 ;
- chiffrement : AES-256-GCM ;
- signature : Ed25519 ou ECDSA P-256/SHA-256.

Les capacités annoncées par un fournisseur sont également contrôlées : un fournisseur ne peut plus annoncer un algorithme qui ne correspond à aucun de ses usages déclarés.

## Pourquoi

Avant ce changement, le type `KeyReference` acceptait des combinaisons sémantiquement incohérentes, par exemple une clé d'intégrité avec AES-GCM ou une clé de signature avec HMAC. Un adaptateur pouvait ensuite rejeter la référence, mais le contrat partagé laissait passer une configuration invalide.

La validation est maintenant centralisée dans le contrat commun, avant l'appel au fournisseur.

## Tests ajoutés

- rejet des couples usage/algorithme incompatibles ;
- acceptation des deux algorithmes de signature asymétrique prévus ;
- rejet d'une déclaration de capacités incohérente.

## Limites

- Les opérations de signature asymétrique ne sont pas ajoutées à Termux par ce changement.
- Les clés Termux restent logicielles et exportables en mémoire de processus.
- La rotation transactionnelle, le fournisseur PC et la synchronisation complète restent des chantiers distincts.
- Les tests doivent être confirmés par le workflow CI déclenché sur le commit final ; aucune réussite n'est présumée avant son achèvement.
