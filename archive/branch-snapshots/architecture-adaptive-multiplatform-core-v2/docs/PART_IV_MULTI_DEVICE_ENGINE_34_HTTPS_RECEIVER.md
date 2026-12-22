# Point 34 — Adaptateur HTTPS de réception et accusé signé

## Développement ajouté
Le module `termux-runtime/orion_sync_https_handler.py` connecte désormais le serveur HTTPS mTLS à la réception ORION :
1. Lit les identifiants de routage sans leur accorder de confiance.
2. Résout la clé exacte dans `JsonPeerTrustStore`.
3. Vérifie l'enveloppe ORION signée, le destinataire et l'anti-rejeu.
4. Persiste l'enveloppe dans `SQLiteSyncInboxStore` via le fournisseur AEAD déjà déverrouillé.
5. Construit un accusé ORION signé, lié au batch ID, au SHA-256 du payload, à la session et à la séquence.

L'accusé signifie uniquement « reçu et placé dans la boîte chiffrée en attente ». Il ne signifie pas « approuvé » ou « importé ». Aucun contenu n'est appliqué automatiquement.

## Tests ajoutés
`tests/test_orion_sync_https_handler.py` couvre la persistance avant ACK, la validation de l'ACK, le pair révoqué et le rejeu. Les clés/signatures de test sont des doubles déterministes, jamais des clés de production.

## État
- ADDED : adaptateur concret attendu par `create_authenticated_sync_https_server`.
- ADDED : résolution d'identité depuis le registre local approuvé.
- ADDED : ACK signé après staging chiffré.
- ADDED : tests unitaires.
- NOT TESTED : suite non exécutée ici.
- BLOCKED : certificats mTLS de production, coffre de clés/signature sur appareil, vérification de l'ACK côté émetteur et essai réel entre appareils restent nécessaires.
