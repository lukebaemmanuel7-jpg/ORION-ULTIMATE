# Point 34 — Orchestration d'émission et confirmation

## Ajout
`termux-runtime/orion_sync_delivery.py` fournit un coordinateur de livraison ponctuelle :
- refuse les paramètres invalides et les endpoints non HTTPS ;
- passe un lot éligible de PENDING/FAILED à IN_FLIGHT avant tout envoi ;
- reconstruit et signe le contenu depuis le journal et la mémoire, avec contrôle du digest déjà existant ;
- transmet via le client HTTPS/mTLS borné ;
- délègue la vérification de signature et de confiance de l'ACK au runtime ;
- exige en plus que l'ACK corresponde exactement à la session et à la séquence de l'envoi ;
- ne marque ACKNOWLEDGED qu'après vérification positive ;
- marque les erreurs transport/ACK comme FAILED afin que le backoff existant puisse reprendre.

Le runtime a été renforcé : `accept_sync_ack` accepte maintenant les valeurs attendues de session et séquence et les compare avant transition atomique. Les anciens appels restent compatibles, mais le coordinateur les fournit systématiquement.

Aucun envoi automatique ou tâche de fond n'est déclenché. L'appel doit être explicite et fournir le TLS context, les clés protégées et le replay guard durable.

## Tests ajoutés
`tests/test_orion_sync_delivery.py` vérifie le succès, l'ACK non correspondant, l'échec réseau sans ACK et le rejet d'un endpoint HTTP. Les doubles de test ne sont pas une preuve cryptographique de production.

## État
- ADDED : coordinateur d'émission HTTPS ponctuelle.
- ADDED : liaison ACK/session/séquence.
- ADDED : gestion des erreurs avec retour FAILED et backoff déjà implémenté.
- NOT TESTED : tests non exécutés dans cet environnement.
- BLOCKED : provisionnement mTLS, identité privée protégée sur appareil, tests sur deux appareils et reprise réelle après coupure réseau restent à valider.
