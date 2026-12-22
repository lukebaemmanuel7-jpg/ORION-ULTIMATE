# Point 34 — Réception authentifiée et porte d'approbation

## Ajout — OrionSyncReceiveGate

Le module `termux-runtime/orion_sync_receiver.py` relie désormais le transport HTTPS au protocole signé :
- extrait uniquement les identifiants de routage depuis l'en-tête non fiable ;
- résout l'identité publique exacte par couple appareil/empreinte de clé ;
- vérifie le destinataire local, la confiance épinglée, la signature, l'intégrité et la séquence anti-rejeu via le protocole existant ;
- transmet uniquement un `VerifiedSyncMessage` au callback de boîte de réception ;
- ne retourne un accusé que si le callback retourne un accusé binaire borné après persistance durable ;
- n'importe jamais de mémoire et ne donne aucune approbation implicite.

Le callback `stage_for_approval` doit être fourni par une boîte de réception persistante chiffrée. Il doit échouer si le stockage durable échoue. Le gate ne prétend pas que ce stockage est fourni par ce commit.

## Tests ajoutés
`termux-runtime/tests/test_orion_sync_receiver.py` couvre l'identité inconnue, le mauvais destinataire, la signature invalide, l'échec de persistance et l'absence d'accusé en cas de staging non confirmé.

## État
- ADDED : porte de réception authentifiée et contrat strict de staging.
- ADDED : tests unitaires.
- NOT TESTED : tests non exécutés dans cet environnement.
- BLOCKED : implémentation de la boîte de réception SQLite chiffrée, écran d'approbation, vérification de l'accusé côté émetteur et test multi-appareils réel restent à faire.
- Sécurité : aucun import automatique, aucun trust-on-first-use, aucun accusé après staging volatil.
