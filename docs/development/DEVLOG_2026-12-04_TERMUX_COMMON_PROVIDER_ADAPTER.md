# Adaptateur du fournisseur de clés Termux — 2026-12-04

## Travail réalisé
- Ajout de `orion_termux_key_provider_adapter.py`, adaptateur réel du contrat commun vers le stockage logiciel Termux existant.
- Prise en charge explicite des références HMAC-SHA256 pour l'intégrité et AES-256-GCM pour le chiffrement.
- Vérification des identifiants fournisseur, des usages et des couples usage/algorithme.
- MAC HMAC pour les données d'intégrité avec comparaison en temps constant.
- Rotation versionnée qui crée la nouvelle clé sans écraser l'ancienne.

## Limites de sécurité maintenues
- Fournisseur logiciel Termux : clés symétriques exportables en mémoire, non matériellement protégées.
- Aucune signature asymétrique Ed25519/ECDSA n'est prétendue ou simulée.
- La migration transactionnelle des données, la révocation coordonnée et la destruction de l'ancienne version restent du ressort du coordinateur de rotation.
- Cet adaptateur ne constitue pas à lui seul un système TLS/mTLS ni une synchronisation bidirectionnelle complète.

## Tests ajoutés
- Capacités et classification de sécurité.
- Persistance et vérification HMAC.
- Séparation des clés d'intégrité et de chiffrement.
- Rotation versionnée.
- Refus des fournisseurs/algorithmes incompatibles et de la signature asymétrique.

Les tests sont ajoutés au dépôt. Leur réussite n'est pas déclarée tant que leur exécution effective (locale ou CI) n'a pas été observée.
