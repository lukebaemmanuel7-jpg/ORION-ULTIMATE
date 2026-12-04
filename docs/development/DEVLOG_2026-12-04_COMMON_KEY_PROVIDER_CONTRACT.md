# DEVLOG — 2026-12-04 — Contrat commun des fournisseurs cryptographiques

## Objectif
Créer un vocabulaire et un contrat stables pour les futurs adaptateurs Android Keystore, Termux et PC, sans confondre leurs garanties de sécurité.

## Ajouts
- `termux-runtime/orion_key_provider_contract.py` : usages distincts (intégrité, chiffrement, signature), algorithmes explicites, références non secrètes et versionnées, capacités déclarées et protocole commun.
- `termux-runtime/tests/test_orion_key_provider_contract.py` : contrôles des identifiants, versions, cohérence des capacités et non-exportabilité des clés privées matérielles.

## Limites explicites
- Ce contrat n'est pas un fournisseur opérationnel.
- Les adaptateurs Android et PC ne sont pas implémentés ni raccordés par ce changement.
- Le fournisseur Termux actuel demeure logiciel et ne prend pas en charge la signature. Son adaptation complète à ce contrat reste à faire.
- La rotation transactionnelle et la migration des données ne sont pas couvertes.
- Aucune validation sur Infinix X6725 n'est réalisée ici.

## Validation
Les tests sont ajoutés mais doivent être exécutés dans l'environnement du dépôt ou par CI avant d'être déclarés réussis.
