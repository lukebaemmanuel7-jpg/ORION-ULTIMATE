# Journal de développement — fondations du protocole de synchronisation

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`  
Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`

## Défaut initial constaté

Le gestionnaire `termux-runtime/orion_sync_https_handler.py` importait trois modules absents du dépôt (`orion_federation`, `orion_sync_protocol`, `orion_sync_inbox`). Le handler ne pouvait donc pas être importé ni testé. La CI ne lançait par ailleurs aucun test Python.

## Implémentations ajoutées

- `orion_federation.py` :
  - identité d'appareil et empreinte d'identifiant de clé publique ;
  - registre de confiance en mémoire avec approbation/révocation ;
  - garde anti-rejeu par appareil/session et séquence monotone.
- `orion_sync_protocol.py` :
  - enveloppes JSON canoniques et bornées ;
  - vérification de l'émetteur, du destinataire, de l'horodatage, de la session et de la séquence ;
  - signature et vérification déléguées à des fournisseurs injectés ;
  - accusés de réception signés liés à l'identifiant et à l'empreinte du lot.
- `orion_sync_inbox.py` :
  - staging SQLite durable ;
  - chiffrement/déchiffrement obligatoirement injectés, sans repli en clair ;
  - déduplication par SHA-256 du message signé ;
  - contrôle d'intégrité après lecture.
- `orion_sync_https_handler.py` :
  - le numéro de séquence n'est consommé qu'après staging durable ;
  - un échec disque ne bloque pas une nouvelle tentative ;
  - une répétition strictement identique déjà en attente reçoit un ACK idempotent ;
  - les messages rejoués différents sont rejetés.

## Tests ajoutés

- signatures valides, message altéré, mauvais destinataire ;
- appareil non approuvé ;
- rejeu et séquence ;
- vérification d'ACK ;
- staging durable et déduplication ;
- suppression d'un élément en attente ;
- échec d'écriture puis reprise ;
- ACK idempotent après perte de réponse.

Les codecs HMAC et le codec réversible utilisés par les tests sont des fixtures de test uniquement. Ils ne constituent pas des mécanismes de sécurité de production.

## CI

Le workflow `.github/workflows/orion-validation.yml` exécute maintenant les tests Python du protocole de synchronisation avant les tests JVM et la compilation Android.

## Limites de sécurité et d'intégration — non résolues

- Aucun fournisseur de signature asymétrique de production (par exemple Ed25519) n'est encore relié à une clé protégée.
- Le `PeerTrustStore` actuel est en mémoire ; l'approbation et la révocation ne survivent pas à un redémarrage.
- Aucun codec AEAD de production n'est fourni par ce lot ; le stockage refuse le mode sans codec mais ne prouve pas que le codec injecté est authentique.
- Le handler est une fonction de réception ; il ne constitue pas à lui seul un serveur HTTPS exposé et durci.
- Aucun client d'émission Android/PC, protocole de résolution de conflits, application approuvée des lots ou synchronisation bidirectionnelle complète n'est raccordé.
- Les tests Python valident les contrats et le comportement du staging, pas la sécurité cryptographique réelle ni la communication sur réseau réel.

Ce lot répare des dépendances manquantes et rend testable une partie du protocole. Il ne permet pas de déclarer la synchronisation multiplateforme sécurisée ou achevée.

## Fichiers

- `termux-runtime/orion_federation.py`
- `termux-runtime/orion_sync_protocol.py`
- `termux-runtime/orion_sync_inbox.py`
- `termux-runtime/orion_sync_https_handler.py`
- `termux-runtime/tests/test_orion_sync_protocol.py`
- `termux-runtime/tests/test_orion_sync_inbox.py`
- `termux-runtime/tests/test_orion_sync_https_handler.py`
- `.github/workflows/orion-validation.yml`
- `docs/development/DEVLOG_2026-12-04_SYNC_PROTOCOL_FOUNDATION.md`

## Prochaine étape

Valider la CI sur la dernière tête de branche. Ensuite, fournir un vrai backend de clés et AEAD, persister le registre de confiance, construire le serveur/client de transport et raccorder Android/PC avant toute validation de synchronisation.

## Extension — persistance du registre de confiance et de l'anti-rejeu

- Ajout de `SQLitePeerTrustStore` : épinglage, lecture et révocation persistants des clés publiques approuvées ; le fichier de base est créé avec permissions propriétaire uniquement (`0600`).
- Ajout de `SQLiteReplayGuard` adossé à `SQLiteSyncInboxStore` : les séquences acceptées sont écrites transactionnellement et survivent à la fermeture/réouverture de la base.
- Tests supplémentaires : conservation de l'approbation après redémarrage, révocation, rejet d'identités invalides, séquences anti-rejeu persistantes.

Fichiers supplémentaires :
- `termux-runtime/orion_federation.py`
- `termux-runtime/orion_sync_inbox.py`
- `termux-runtime/tests/test_orion_sync_federation.py`
- `termux-runtime/tests/test_orion_sync_inbox.py`

Limites : la base de confiance conserve des clés publiques et son intégrité dépend des permissions du système de fichiers et du répertoire privé choisi par l'hôte. Ce n'est pas un coffre matériel ni un mécanisme de signature. Les clés privées, le codec AEAD de production et les clients/serveurs réseau restent à raccorder.
