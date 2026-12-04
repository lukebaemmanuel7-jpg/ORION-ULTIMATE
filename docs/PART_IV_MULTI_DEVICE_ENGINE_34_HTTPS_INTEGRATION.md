# Point 34 — Liaison HTTPS ↔ réception chiffrée ↔ accusé signé

## Étape ajoutée

Le module `orion_sync_https_handler.py` fournit maintenant le gestionnaire directement injectable dans `OrionSyncHttpsServer`.

Flux de réception :
1. Lit les identifiants de routage sans leur faire confiance.
2. Résout l'appareil uniquement dans le registre des clés publiques épinglées, avec correspondance exacte de l'empreinte.
3. Vérifie le format canonique, le destinataire, le hash, la signature Ed25519 via le vérificateur injecté et la fenêtre anti-rejeu.
4. Stocke l'enveloppe complète dans `SQLiteSyncInboxStore`, qui chiffre le wire avec l'AEAD configuré.
5. Construit un accusé ORION signé, lié au batch, au hash exact du payload, à la session et à la séquence.
6. Retourne cet accusé au transport HTTPS seulement après le staging durable.

Aucune mémoire n'est appliquée à la réception. L'importation reste une action d'approbation séparée.

## Registre de confiance
`JsonPeerTrustStore.get_trusted_device(device_id, key_id)` retourne désormais l'identité publique épinglée uniquement si l'empreinte de clé correspond exactement. Une nouvelle clé pour le même identifiant ne passe pas.

## Tests ajoutés
- staging avant accusé ;
- vérification de l'accusé signé ;
- refus d'un pair non approuvé ;
- absence d'accusé lorsque l'écriture durable échoue.

Les tests utilisent un codec non cryptographique uniquement comme double de test. La production doit conserver le chiffrement AES-GCM et les clés protégées.

## État
- ADDED : gestionnaire HTTPS intégré à la réception chiffrée et à l'ACK signé.
- ADDED : résolution d'identité publique exacte.
- NOT TESTED : tests non exécutés ici.
- BLOCKED : certificat mTLS, CA, clé TLS, clé Ed25519 locale et résolveur protégé doivent être fournis par l'hôte ; test réel entre appareils Android/Termux restant à faire.


## Durcissement — anti-rejeu persistant

Le garde anti-rejeu purement mémoire ne survivait pas au redémarrage du processus. Le lot suivant ajoute `SQLiteReplayGuard`, adossé à la même base SQLite durable que la boîte de réception :

- table `replay_sequences`, indexée par appareil émetteur et session ;
- mise à jour transactionnelle sous `BEGIN IMMEDIATE` ;
- refus des séquences répétées, régressives, négatives ou de type booléen ;
- conservation du plus haut numéro accepté après fermeture et réouverture de la base.

Le gestionnaire HTTPS accepte ce garde car il implémente le contrat `ReplayGuard`. Les tests de redémarrage utilisent toujours un codec de test non cryptographique ; ils vérifient la persistance anti-rejeu, pas la configuration cryptographique de production.

Limites restantes : le registre des pairs et la garde persistante doivent être instanciés par l'hôte de production ; la protection cryptographique de la base SQLite elle-même, la conservation/rotation des clés, le TLS/mTLS et le test réel entre appareils restent à valider.
