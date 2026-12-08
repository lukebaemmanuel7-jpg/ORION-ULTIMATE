# Audit d'intégration des quatre chantiers fédérés — 2026-12-09

## Périmètre et méthode

Audit statique des fichiers présents dans la branche `convergence/orion-unified-20261208`. Les statuts « présent » signifient que le code existe, pas qu'il a été compilé ou exécuté. Aucun test, build, appareil ni échange réseau réel n'a été lancé pendant cet audit.

## A — Identité cryptographique

### Présent
- `AndroidKeystoreFederationKeyStore.kt` crée des paires distinctes P-256 de signature et ECDH dans Android Keystore.
- Les clés privées sont non exportables ; les clés publiques sont X.509 SPKI.
- L'identité expose des fonctions de signature, vérification, ECDH et dérivation de clé de synchronisation.
- Les signatures sont converties DER ↔ 64 octets r||s et la génération applique la forme low-S.
- `AndroidOrionFederationIdentityService.kt` expose identité, invitation, pairage, confiance et journal.
- `OrionPairingProtocol` lie les preuves signées à l'invitation, aux nonces et aux empreintes des clés d'accord.
- Le registre Android conserve les pairs et consentements chiffrés avec une clé Android Keystore.
- Côté Termux, `orion_federation.py` définit le contrat d'identité et de pairage P-256.

### À terminer / vérifier
- Le fournisseur Termux annonce explicitement qu'il ne fait ni génération de clés ni stockage de clés privées : le provisioning logiciel sécurisé côté Termux reste à intégrer et auditer.
- Le protocole d'invitation/challenge doit être testé dans les deux sens, avec vecteurs communs et vérification d'expiration, rejeu et changement de clé.
- La disponibilité ECDH Android Keystore est explicitement limitée à Android 12+ par le code ; la politique de compatibilité doit être documentée pour minSdk 26.
- Mesurer réellement `signingKeyHardwareBacked` et `agreementKeyHardwareBacked` sur appareils cibles ; ne pas présumer StrongBox.
- Ajouter des tests négatifs sur SPKI malformée, courbe incorrecte, key ID discordant, signatures r/s hors plage et high-S.
- La rotation/révocation de clés doit avoir un parcours de récupération explicite ; ne jamais régénérer automatiquement une identité partielle.

## B — Canal de communication

### Présent
- `OrionSyncWireCipher.kt` et `orion_sync_wire_aead.py` implémentent l'enveloppe AES-256-GCM.
- `OrionSyncKeySchedule.kt` et `orion_sync_key_schedule.py` définissent la dérivation HKDF directionnelle.
- `orion_sync_transport.py` fournit un transport HTTPS/mTLS Python avec validation TLS, refus des redirections, bornes de taille et endpoint `/v1/sync`.
- `orion_sync_receiver.py` fournit une porte de réception Termux qui résout la clé épinglée, vérifie WIRE et exige un staging durable avant ACK.

### Lacunes confirmées
- Le chemin `orion-core/.../OrionSecurePeerChannel.kt` n'existe pas dans la branche auditée.
- Aucun client HTTPS Android concret raccordant l'identité, le chiffrement, le codec WIRE/ACK et le canal n'a été trouvé dans les chemins examinés.
- Le transport HTTPS/mTLS existe côté Python, mais ne prouve pas une communication Android ↔ Termux opérationnelle.
- Les certificats TLS/mTLS, leur émission, leur rotation, leur révocation et leur liaison aux identités ORION doivent être définis. TLS est une couche supplémentaire, pas un substitut à la signature ORION.
- Le codec Kotlin commun BATCH/WIRE/ACK est encore absent.

### Séquence de raccordement
1. Finaliser codec et vecteurs Kotlin/Python.
2. Définir un port CORE transport-neutral et ses erreurs typées.
3. Implémenter adaptateur Android `HttpsURLConnection` avec TLS strict, validation hostname, client certificate si mTLS retenu, refus redirections, timeouts et limites de lecture.
4. Lier la résolution de clé du pair à l'identité épinglée et aux permissions.
5. Faire passer les enveloppes par AEAD et WIRE signé ; ne jamais accepter un ACK sur le seul statut HTTP.
6. Implémenter le serveur/receiver Termux raccordé à un inbox chiffré durable.
7. Tester perte de connexion, délais, réponse trop grande, redirection, certificat incorrect, mauvais pair, enveloppe altérée et arrêt pendant transfert.

## C — Synchronisation durable

### Présent
- Consentement Android persistant par pair, permission, domaine et expiration dans `AndroidKeystorePeerTrustStore.kt`.
- Le grant exige une approbation explicite, borne les TTL et refuse domaines/permissions inconnus.
- `AndroidKeystoreSyncJournalStore.kt` chiffre un snapshot des métadonnées et l'écrit atomiquement via AtomicFile.
- `OrionSyncJournal.kt` gère PENDING, IN_FLIGHT, ACKNOWLEDGED, FAILED, retry et retrait après ACK.
- Python construit les lots et ACK signés ; le receiver n'émet un ACK qu'après callback de staging durable.

### Lacunes / risques à traiter
- Le codec ACK Kotlin et son vérificateur restent absents.
- Le journal Android stocke des métadonnées, pas le payload ; le payload doit être reconstruit et son digest comparé avant chaque envoi.
- Il faut une transaction logique stricte : persister IN_FLIGHT avant réseau ; vérifier l'ACK signé et son pair/session/séquence/batch/digest ; persister ACKNOWLEDGED ; ensuite seulement retirer l'entrée.
- Le transport HTTP 200 ne doit jamais être interprété comme un ACK.
- Il faut une stratégie claire après crash entre réception ACK et persistance locale, et entre staging distant et perte ACK.
- Le stockage de séquence anti-rejeu Android est persistant, mais son comportement combiné avec les retransmissions exactes doit être validé.
- Le verrou PROCESS_LOCK du journal est intra-processus ; garantir un seul propriétaire applicatif ou ajouter un verrou interprocessus si plusieurs processus peuvent l'ouvrir.
- Les consentements doivent être revérifiés immédiatement avant l'envoi et à la réception, pas seulement lors de la préparation du lot.

## D — Validation

### État vérifié
- Des tests Python, Kotlin JVM et instrumentés ont été ajoutés dans les étapes précédentes.
- Ils ne sont pas démontrés comme exécutés.
- Aucun build Gradle, test Android instrumenté, test interopérabilité complet ou essai Infinix n'est démontré.

### Matrice d'acceptation obligatoire
1. Python : suite complète ciblée sync, mémoire, crypto, migration, replay et receiver.
2. Kotlin/JVM : codec canonique, P-256 raw/low-S, key schedule, wire AEAD, journal state machine.
3. Android instrumenté : création/chargement clés, hardware-backed report, pairage, trust store, consentement, journal et reprise après redémarrage.
4. Interop : mêmes fixtures binaires/JSON Python et Kotlin, signatures, ACK, AEAD, dérivation de clé et cas négatifs.
5. E2E sur émulateur/deux environnements contrôlés : Android ↔ Termux, coupures et redémarrages.
6. Infinix uniquement après réussite des étapes 1–5 et autorisation explicite.

## Ordre d'exécution retenu

A1. Fermer le provisioning et les tests d'identité Termux/Android.
A2. Codec strict commun Kotlin/Python BATCH/WIRE/ACK.
B1. Port CORE + adaptateur HTTPS Android + receiver Termux et inbox durable.
C1. Orchestrateur outbox/inbox, ACK signé et transitions persistantes.
D1. Exécuter suites Python et JVM ; corriger tous les échecs.
D2. Build Android et tests instrumentés.
D3. Interop/E2E en environnement contrôlé.
D4. Seulement ensuite, validation sur Infinix.

## Conclusion

Les quatre chantiers ne sont pas terminés. Les fondations d'identité Android, de chiffrement, de confiance, de journal et de transport Termux sont présentes. Le canal Android concret, le codec Kotlin commun, l'orchestrateur de synchronisation et la validation croisée restent des travaux bloquants. Cet audit n'est pas une preuve de fonctionnement.
