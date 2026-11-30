# ORION — Point 34 : boîte de réception de synchronisation et approbation

Date : 30 novembre 2026

## Ajout — inbox chiffrée

- Nouveau module `termux-runtime/orion_sync_approval_inbox.py`.
- SQLite durable, WAL, `synchronous=FULL`, `secure_delete=ON`, permissions 0600 et répertoire 0700.
- Le contenu complet (wire signé, identité du pair, identifiant de clé, date de réception et état) est chiffré par un fournisseur AEAD injecté; seules l'empreinte SHA-256 du wire et la version de clé restent visibles.
- Le magasin refuse les chemins symboliques, impose une capacité maximale et authentifie/déchiffre toutes les lignes à l'ouverture.
- `stage_verified` accepte uniquement un `VerifiedSyncMessage` obtenu après vérification protocolaire par l'appelant; les doublons sont idempotents.
- `list_pending` n'expose que les métadonnées de revue; `read_wire_for_review` fournit le wire uniquement tant que l'état est PENDING.
- `decide` permet une transition unique PENDING → APPROVED ou REJECTED, chiffrée et persistée. Aucune décision n'importe automatiquement des données.

## Limites et sécurité

- L'inbox est un composant de stockage, pas un vérificateur de signature. L'appelant doit d'abord appeler `verify_signed_sync_message` avec l'identité exacte épinglée, le magasin de confiance et un ReplayGuard persistant.
- Une décision APPROVED est un enregistrement d'approbation, pas une autorisation d'appliquer sans nouvelle vérification du wire et contrôle des conflits.
- Le ReplayGuard existant est en mémoire; sa persistance anti-rejeu après redémarrage reste à développer.
- Le raccordement à l'interface utilisateur et au gestionnaire de certificats TLS/mTLS reste à faire.
- La clé AEAD doit provenir du trousseau Termux déverrouillé ou d'un fournisseur protégé; aucun fallback en clair n'existe.
- Les tests sont ajoutés mais non exécutés.

## Validation

| Contrôle | Statut |
|---|---|
| Module inbox SQLite chiffrée | ADDED |
| Tests ciblés | ADDED / NOT RUN |
| Vérification protocolaire + staging dans un handler réseau réel | NOT WIRED |
| Approbation depuis UI et import contrôlé | NOT WIRED |
| ReplayGuard persistant | NOT IMPLEMENTED |
| Exécution tests Python / CI | NOT RUN |
| Appareil Android/Infinix | NOT TESTED |
