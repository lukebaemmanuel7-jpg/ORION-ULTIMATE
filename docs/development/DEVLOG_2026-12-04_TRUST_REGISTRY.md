# ORION — registre de confiance authentifié (2026-12-04)

## Implémentation ajoutée

- `termux-runtime/orion_trust_registry.py` fournit un registre SQLite versionné.
- Chaque enregistrement d'appareil est authentifié par HMAC-SHA-256, avec une clé injectée par un fournisseur de plateforme. L'absence d'une clé d'au moins 256 bits bloque l'ouverture du registre.
- Les événements d'enrôlement et de révocation sont conservés dans une chaîne d'audit liée par empreintes et MAC.
- L'enrôlement utilise un défi à usage unique et à durée limitée. Il exige à la fois une approbation signée par l'administrateur et une preuve de possession de la clé privée du nouvel appareil.
- Les autorisations sont limitées dans le temps et contrôlées à chaque appel.
- La révocation est immédiate pour `is_trusted`, `get_trusted_device` et `authorize`.
- Les mises à jour et révocations utilisent un numéro de version attendu (compare-and-swap) dans une transaction SQLite `BEGIN IMMEDIATE`.
- Les clés privées ne sont ni générées ni exportées par le registre.

## Tests ajoutés

`termux-runtime/tests/test_orion_sync_trust_registry.py` couvre l'approbation administrateur, la preuve de possession, les défis expirés/à usage unique, l'expiration des droits, la révocation, les conflits de version, la persistance après redémarrage, l'altération d'un enregistrement et l'indisponibilité d'une clé d'intégrité.

Les signatures HMAC des tests sont exclusivement des substituts déterministes de test. Elles ne constituent pas le fournisseur de signature cryptographique de production.

## État et limites explicites

- Le registre est compatible avec l'interface `is_trusted` / `get_trusted_device` attendue par le récepteur de synchronisation, mais le démarrage de chaque environnement n'a pas encore été raccordé à un fournisseur de clé de production.
- Les fournisseurs Android Keystore, Termux et PC, la rotation complète des clés, le protocole de transfert portable, le serveur TLS/mTLS et les échanges bidirectionnels de bout en bout restent à intégrer et valider.
- Le HMAC du registre protège l'intégrité contre une modification sans la clé. Il ne chiffre pas les clés publiques (qui ne sont pas secrètes) et ne remplace pas les permissions du système de fichiers, le contrôle d'accès de l'OS ni la protection du fournisseur de clé.
- Aucun résultat de CI n'est attribué à ce lot tant que le workflow associé au HEAD exact n'est pas terminé avec succès.

## Historique Git

- `927bef9` — ajout du registre authentifié et versionné.
- `3a37ec4` — tests du registre.
- `a6854ed` — correction du test de clé d'intégrité incorrecte.
- `e1e624a` — correction du test Kotlin de l'ancienne API désactivée après diagnostic CI.

Branche de travail : `integration/master-agent-orion-20261204`. La branche principale n'a pas été modifiée ni fusionnée.
