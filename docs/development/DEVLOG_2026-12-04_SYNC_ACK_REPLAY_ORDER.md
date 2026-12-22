# ORION — journal technique : validation des ACK avant anti-rejeu

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`

## Défaut corrigé

La vérification d'un accusé de synchronisation signé consommait la séquence anti-rejeu avant de valider complètement `batch_id` et `batch_digest`. Un pair de confiance pouvait donc transmettre un ACK signé mais malformé et rendre cette séquence inutilisable pour l'ACK valide correspondant.

## Modification

- Validation stricte de `batch_id` (non vide, longueur maximale 128) et de l'empreinte SHA-256 (64 caractères hexadécimaux) avant toute mutation du garde anti-rejeu.
- La séquence n'est consommée qu'après validation de l'identité, de la session, de l'horodatage, de la signature et de tous les champs de l'ACK.
- Test de régression : un ACK malformé signé est rejeté, puis un ACK valide utilisant la même séquence est accepté.

## Fichiers modifiés

- `termux-runtime/orion_sync_protocol.py`
- `termux-runtime/tests/test_orion_sync_protocol.py`

## Validation

- Test de régression ajouté.
- Exécution CI Python/JVM/Android déclenchée par les commits de code ; résultat à confirmer après la fin du workflow.
- Aucune validation Windows/Linux native ni validation physique Android n'est revendiquée.

## Limites

Cette correction renforce le traitement des ACK, mais ne finalise pas à elle seule le transport TLS, l'application bidirectionnelle au CORE, les fournisseurs cryptographiques Windows/Linux ni la rotation transactionnelle multiplateforme.
