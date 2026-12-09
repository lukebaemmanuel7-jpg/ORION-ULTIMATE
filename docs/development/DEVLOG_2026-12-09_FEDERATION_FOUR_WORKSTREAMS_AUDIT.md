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
- Le module orion_termux_federation_keystore.py existe déjà : identités P-256 distinctes signature/ECDH, clés privées chiffrées AES-GCM avec clés logicielles 0600, ID persistant, signature raw low-S et ECDH/HKDF. Il est logiciel, exportable en mémoire et non matériel. Son raccordement au parcours de démarrage restait absent lors de cet audit.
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
- Le codec Kotlin commun BATCH/WIRE/ACK n'était pas encore présent au moment de l'audit initial ; il a depuis été ajouté dans OrionSyncV1JsonCodec.kt (voir l'addendum ci-dessous).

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
- Le codec ACK Kotlin est depuis ajouté dans OrionSyncV1JsonCodec.kt. La vérification cryptographique de signature et l'intégration au transport restent à raccorder.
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


## Addendum d'exécution — 2026-12-09

L'audit initial a été suivi d'implémentations ciblées sur la même branche de convergence. Cet addendum corrige les statuts ci-dessus ; il ne transforme pas les tests ajoutés en tests exécutés.

### A1 — Provisioning Termux rendu accessible

- Le keystore orion_termux_federation_keystore.py et ses tests existaient déjà ; l'absence concernait leur entrée explicite depuis le lanceur principal.
- start_orion_termux.py expose maintenant --federation-identity initialize et --federation-identity show.
- L'initialisation reste explicite. L'identité et les clés restent dans le HOME privé Termux, et le mode show ne crée pas une identité absente.
- La commande n'appaire aucun appareil, ne lance aucun serveur et ne démarre aucune synchronisation.
- Les clés Termux restent logicielles : chiffrement local avec clés logicielles séparées, permissions 0600, mais aucune garantie de résistance à l'extraction complète du HOME ou à un processus compromis.

### A2 — Codec Kotlin/JVM commun ajouté

- Dépendances Jackson Core/Databind ajoutées à orion-core avec Maven Central déjà configuré.
- OrionSyncV1JsonCodec.kt utilise la détection stricte des clés JSON dupliquées, UTF-8 strict sans BOM, contrôle du schéma exact, ré-encodage canonique et Base64 standard canonique.
- Encodeurs et décodeurs BATCH, WIRE et ACK v1 ajoutés.
- BATCH vérifie aussi chaque charge ORION-MEMORY avec PortableMemoryRecordCodec, puis compare ID, domaine et fingerprint avec les métadonnées externes.
- WIRE vérifie le destinataire, la session, la séquence, la forme de la signature 64 octets, le digest SHA-256 et la validité du batch embarqué.
- ACK vérifie le schéma, le pair attendu, la session, la séquence, le lot, le digest et la forme de signature. La vérification cryptographique de la signature doit être faite par la couche de confiance/verifier ; le codec ne la remplace pas.
- Tests Kotlin ajoutés pour batch, canonicalisation, doublons, types numériques, domaines, Base64, WIRE, ACK et aller-retour encode/decode.

### Vérification après modifications

- Commits de code : 14c7ad3 (dépendances), 0f140fa (codec), 2c84a61 (empreintes de clés), f835078 (validation ORION-MEMORY), 60dc739 (encodeurs), 119f68d et ffafea7 (commande de provisioning et confinement du stockage).
- Commits de tests : b9447df, 5ccdbf0, 832a22a, bd6430a, e6e2c64, 9b0d3f3.
- Les fichiers ont été relus sur la branche après écriture. Aucun build Gradle ni test Python/Kotlin n'a été lancé ; aucun résultat vert n'est revendiqué.
- Le codec est maintenant dans CORE, mais il n'est pas encore consommé par un client HTTPS Android concret. Le transport, la négociation TLS/mTLS, l'orchestrateur outbox Android et le test E2E restent bloquants.


### B1 — Contrat CORE et premier transport Android

- OrionSyncPeerTransport.kt ajoute une interface CORE indépendante de la plateforme.
- AndroidOrionSyncHttpsTransport.kt ajoute un adaptateur HttpsURLConnection avec endpoint HTTPS strict (/v1/sync), vérification hostname par le verifier système, redirections désactivées, timeouts bornés, limites de corps et type de réponse contrôlé.
- L'adaptateur exige un SSLSocketFactory fourni par la couche supérieure. Il ne fabrique pas lui-même la chaîne de confiance, le certificat client ou la clé mTLS ; cette configuration reste à intégrer.
- Il retourne des octets opaques : HTTP 200 n'est jamais considéré comme un ACK authentifié. Le futur orchestrateur devra appeler le codec, vérifier signature/pair/session/séquence/batch/digest, puis seulement mettre à jour le journal.
- Les fichiers Android ont été relus sur la branche. Aucun test instrumenté, build Gradle ni échange réel n'a été exécuté.

Commits B1 : 88f8594 (contrat CORE), 6f19fca (adaptateur HTTPS Android). Avertissement de custody Termux renforcé dans a884794.


### B2 — Durcissement du transport et liaison aux identités approuvées

- Android HTTPS demande désormais explicitement une réponse sans compression, refuse tout Content-Encoding autre que identity et rejette les réponses vides, y compris lorsqu'un serveur annonce une longueur nulle.
- Le transport reste compatible avec le receiver Termux : Content-Type application/orion-sync-aead pour l'enveloppe AEAD et application/orion-sync+json pour le message JSON signé ; le receiver répond en application/octet-stream.
- AndroidOrionFederationIdentityService.deriveSyncKey vérifie maintenant que l'identité locale correspond aux clés Android Keystore présentes et que le pair distant existe dans le registre approuvé, que son approbation n'a pas expiré et que ses clés de signature et ECDH correspondent exactement aux clés épinglées.
- Cela ferme une lacune importante : le seul identifiant de signature ne suffisait pas à lier explicitement la clé ECDH utilisée à l'identité approuvée.
- Cette vérification ne remplace pas l'autorisation par domaine/permission : l'orchestrateur doit encore vérifier sync:read ou sync:write et le domaine exact avant chaque transfert.

Commits supplémentaires :
- 4cfc417 : rejet des réponses HTTP vides ou compressées.
- 773267f : dérivation ECDH conditionnée par l'identité distante épinglée et non expirée.
- 8c7b2d6 : liaison de l'identité locale aux clés Android Keystore.

Aucun build ni test n'a été exécuté après ces changements. Le transport HTTPS n'est toujours pas raccordé à un orchestrateur outbox complet, et le mTLS client n'est pas encore configuré de bout en bout.


### C0 — Point d'entrée d'autorisation de synchronisation Android

- AndroidOrionFederationIdentityService expose maintenant isPeerAuthorizedForSync(peer, permission, domain).
- La méthode accepte uniquement sync:read ou sync:write et les domaines v1 KNOWLEDGE, DOCUMENT et TASK.
- Elle revalide l'identité complète (clé de signature, clé ECDH, version de protocole), l'expiration du pair approuvé et l'autorisation persistée pour le domaine demandé.
- Toute erreur du registre de confiance/autorisation est traitée comme un refus.
- L'orchestrateur doit appeler cette méthode immédiatement avant chaque lecture/écriture distante ; l'approbation de pair seule n'accorde aucun droit de synchronisation.

Commits : fb6371a (contrôle d'autorisation par domaine), 1533010 (fail-closed sur erreur du registre).


### C1 — Persistance de l'enveloppe exacte et coordination de l'outbox

- Le journal Android existant ne stockait que les métadonnées et le digest du lot ; il ne pouvait donc pas, à lui seul, garantir une retransmission byte-for-byte après arrêt du processus.
- `OrionSyncOutboxPayloadStore` définit maintenant le contrat CORE pour conserver l'enveloppe déjà signée/chiffrée. Une répétition avec les mêmes octets est idempotente ; le remplacement par des octets différents sous le même identifiant est refusé.
- `AndroidKeystoreSyncOutboxPayloadStore` ajoute le stockage Android par entrée : AES-256-GCM avec clé Android Keystore, nonce aléatoire, digest exposé mais authentifié comme AAD avec l'identifiant, écriture AtomicFile et fsync, taille maximale de 6 MiB, contrôle des identifiants et refus des chemins symboliques.
- La lecture vérifie l'authenticité GCM puis recalcule SHA-256. Une clé manquante ou un payload altéré provoque un échec fermé ; la lecture ne crée pas silencieusement une nouvelle clé.
- `OrionSyncOutbox` coordonne les deux stockages sans prétendre à une transaction commune : payload d'abord, ligne PENDING ensuite ; état ACKNOWLEDGED durable avant suppression du payload ; suppression de la ligne journal en dernier. Les payloads orphelins sont signalés, jamais supprimés automatiquement.
- Les retries rechargent les octets persistés et ne reconstruisent ni ne re-signent l'enveloppe. Le digest du payload doit correspondre au digest du journal.
- `acknowledgeVerified` n'est qu'un point d'entrée de coordination : son appelant doit déjà avoir vérifié cryptographiquement la signature ACK, le pair, le destinataire, la session, la séquence, le lot, le digest, le replay et l'autorisation. Cette méthode ne valide pas elle-même ces éléments.

Fichiers ajoutés :
- `orion-core/src/main/kotlin/com/orion/assistant/core/OrionSyncOutboxPayloadStore.kt`
- `orion-core/src/main/kotlin/com/orion/assistant/core/OrionSyncOutbox.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/AndroidKeystoreSyncOutboxPayloadStore.kt`
- Tests ajoutés : `OrionSyncOutboxTest.kt` et `AndroidKeystoreSyncOutboxPayloadStoreTest.kt`.

Commits C1 : 44332c1 (contrat payload CORE), 70d82ce (stockage Android initial), 69f2cb6 (digest authentifié en AAD), 7c9ebc6 (échec fermé sur clé/payload corrompu), be9a0ee (test instrumenté), e42fe8a (coordination outbox), 99f7fae (test CORE).

Limites restantes : aucun orchestrateur réseau Android complet n'est encore raccordé ; la conversion/validation de signature P-256 ACK, le replay ACK côté Android, l'application de lots avec autorisation revalidée juste avant chaque écriture et la configuration mTLS restent à intégrer. Les tests ajoutés ne sont pas exécutés ; aucun build Gradle, test instrumenté ou E2E n'est revendiqué.


### C2 — ACK authentifié, anti-rejeu durable et premier orchestrateur Android

- Le codec CORE expose maintenant `ackSigningPayload`, qui reconstruit exactement le transcript JSON canonique non signé attendu par le protocole Python. La signature n'est pas calculée sur le JSON qui contient son propre champ de signature.
- `OrionSyncAckExpectation` lie un ACK à un transfert précis : session, séquence, batch ID, digest du batch et domaine.
- `AndroidOrionSyncAckVerifier` refuse tout ACK dont le pair n'est pas toujours approuvé, dont le consentement `sync:read` pour le domaine a expiré/été révoqué, dont l'identité/key ID ne correspond pas, ou dont destinataire, session, séquence, batch ID ou digest diffèrent du contexte persistant.
- La signature P-256 passe par le vérificateur Keystore existant : signature raw r||s de 64 octets, conversion DER stricte, validation de plage et rejet des signatures high-S.
- `OrionAuthenticatedReplayStore` et `AndroidKeystoreAuthenticatedReplayStore` ajoutent un registre anti-rejeu chiffré Android. Il persiste les empreintes SHA-256 des ACK par session/séquence. Une retransmission strictement identique est idempotente ; une signature différente réutilisant la même séquence est refusée. La fenêtre est bornée (64 séquences par session, 4096 sessions, 8192 empreintes au total). Une clé Keystore manquante avec fichier présent provoque un échec fermé.
- Le modèle de payload distingue désormais le digest du BATCH, qui doit correspondre à l'ACK, du digest SHA-256 de l'enveloppe signée/chiffrée exacte. Cette distinction évite de confondre le hash du JSON/WIRE ou du conteneur AEAD avec celui du lot ORION-MEMORY.
- Le contexte ACK (session, séquence, domaine) est stocké dans la même charge chiffrée que l'enveloppe. Il peut être restauré après redémarrage sans régénérer la signature ou le message.
- `OrionSyncOutbox.verifyAndAcknowledge` exige maintenant un vérificateur avant de faire évoluer le journal. La reprise après crash entre l'écriture ACKNOWLEDGED et le nettoyage payload/journal est prévue ; les opérations de nettoyage peuvent être rejouées sans retransmettre le lot.
- `AndroidOrionSyncDeliveryCoordinator` fournit le premier flux d'envoi Android : vérifie le pair et son autorisation, récupère les octets persistés, marque IN_FLIGHT, revalide le consentement juste avant l'envoi, transmet via `OrionSyncPeerTransport`, puis vérifie le ACK avant toute clôture. Une erreur réseau programme une nouvelle tentative après 60 secondes ; les tentatives restent bornées par le journal. Un ACK invalide n'est pas accepté ni automatiquement retenté.
- `AndroidOrionFederationIdentityService` expose désormais une instance partagée du journal/outbox et un accès en lecture seule à l'identifiant local provisionné ; cette lecture ne crée pas une identité absente.

Fichiers majeurs ajoutés ou étendus :
- `orion-core/.../OrionAuthenticatedReplayStore.kt`
- `orion-core/.../OrionSyncAckVerifier.kt`
- `orion-core/.../OrionSyncOutbox.kt`
- `orion-core/.../OrionSyncOutboxPayloadStore.kt`
- `orion-core/.../OrionSyncV1JsonCodec.kt`
- `android-app/.../AndroidKeystoreAuthenticatedReplayStore.kt`
- `android-app/.../AndroidOrionSyncAckVerifier.kt`
- `android-app/.../AndroidOrionSyncDeliveryCoordinator.kt`
- `android-app/.../AndroidKeystoreSyncOutboxPayloadStore.kt`
- Tests CORE et instrumentés ajoutés pour le transcript ACK, le replay exact, le stockage des métadonnées et la reprise du nettoyage après ACK.

Limites restantes :
- Le coordinateur est un composant bloquant destiné à un worker de fond ; son déclenchement WorkManager/UI n'est pas encore raccordé.
- Le `SSLSocketFactory` reste fourni par l'appelant : la configuration réelle des certificats clients mTLS, leur émission/rotation/révocation et le pinning du certificat serveur ne sont pas achevés.
- L'intégration d'enqueue depuis le producteur de lots vers `OrionSyncOutbox.enqueue(entry, envelope, expectation)` doit encore être raccordée au flux de préparation des batches.
- La réception, l'approbation explicite et l'application durable des lots distants restent séparées ; ce coordinateur n'importe aucune donnée.
- Les verrous de ces stockages sont intra-processus ; le runtime Android doit rester mono-processus pour ces composants jusqu'à l'ajout d'un verrou interprocessus.
- Aucun build Gradle, test JVM, test instrumenté, test E2E ni test sur Infinix n'a été exécuté. Les tests ajoutés ne sont pas déclarés verts.


### C3 — Producteur Android raccordé à l'outbox

- `AndroidOrionSyncBatchPublisher` relie maintenant la préparation du lot au stockage durable : il valide les identités v2, l'identifiant local provisionné, l'approbation du pair et le consentement `sync:read`.
- Les lots v1 sont volontairement homogènes : un seul domaine parmi KNOWLEDGE, DOCUMENT ou TASK par lot. Les enregistrements sont validés par `OrionSyncV1JsonCodec.encodeBatch`, puis le producteur calcule le digest du BATCH.
- `OrionSyncV1JsonCodec.wireSigningPayload` expose le transcript canonique non signé compatible avec le signataire Python. Le producteur signe le WIRE avec la clé P-256 locale, encode le WIRE signé, puis chiffre l'enveloppe avec `OrionSyncWireCipher` et la clé directionnelle dérivée par ECDH/HKDF.
- Le contexte ACK est ensuite persisté avec l'enveloppe dans `OrionSyncOutbox`. Le coordinateur de livraison peut le retrouver après redémarrage ; l'appelant n'a plus à reconstruire session/séquence à partir de mémoire volatile.
- Par défaut, le producteur crée une session UUID dédiée à un seul lot et utilise la séquence 0. Un appelant peut fournir une session/séquence explicites pour un flux multi-lots, mais doit alors assurer l'unicité et la progression monotone. La version de clé AEAD est actuellement fixée à 1 ; la rotation reste à concevoir.
- `OrionSyncJournal.acknowledge` et `removeAcknowledged` sont désormais internes au module CORE : l'application ne peut plus appeler directement ces transitions par l'API publique du journal et doit passer par le chemin outbox/vérificateur.
- `OrionSyncWireCipher` efface maintenant les tableaux de clés éphémères remis par son résolveur, ainsi que sa copie de travail après chiffrement/déchiffrement. Le contrat du résolveur précise qu'il doit transférer un tableau frais et jetable.
- Tests ajoutés : transcript WIRE canonique, effacement de clé et liaison AEAD des métadonnées, et test instrumenté de publication d'un lot signé/chiffré dans l'outbox.

Fichiers C3 :
- `android-app/app/src/main/java/com/orion/assistant/AndroidOrionSyncBatchPublisher.kt`
- `orion-core/src/test/kotlin/com/orion/assistant/core/OrionSyncWireCipherTest.kt`
- `android-app/app/src/androidTest/java/com/orion/assistant/AndroidOrionSyncBatchPublisherTest.kt`
- `android-app/app/src/androidTest/java/com/orion/assistant/AndroidOrionSyncAckVerifierTest.kt`

La chaîne de production → enveloppe signée → AEAD → outbox → coordinateur → vérification ACK est maintenant raccordée au niveau du code. Cela ne démontre pas encore l'interopérabilité réelle avec Termux : la configuration mTLS, le worker WorkManager, le serveur/receiver de bout en bout et les tests exécutés restent nécessaires.


### C4 — Sens des permissions clarifié

- Pour un transfert sortant, le pair distant reçoit une copie de données locales : l'autorisation locale pertinente est donc `sync:read` (le pair est autorisé à lire ce domaine local).
- `sync:write` sera exigé côté réception avant qu'un pair puisse ajouter/modifier des données dans le stockage local. Le producteur Android, le coordinateur d'envoi et le vérificateur d'ACK utilisent maintenant `sync:read`.
- Cette séparation évite d'interpréter une permission d'écriture distante comme une autorisation de divulguer des données locales.


### C5 — Autorisation entrante Termux avant staging

- `OrionSyncReceiveGate` exige désormais un anti-rejeu durable qui sait reconnaître une retransmission strictement identique ; le simple garde en mémoire n'est plus accepté par cette porte de réception.
- Après vérification de l'identité, de la signature et du WIRE, la porte extrait les domaines du BATCH authentifié et exige `sync:write` pour chacun avant d'appeler l'inbox chiffrée.
- Le registre `TrustRegistry.authorize` de Termux est utilisé automatiquement lorsqu'il est fourni ; les autres adaptateurs doivent injecter explicitement `authorize_peer`. L'absence d'un vérificateur d'autorisation fait échouer la construction de la porte.
- Si le consentement manque, aucun staging ni ACK n'est produit. La séquence a déjà été authentifiée ; le garde durable autorise uniquement la retransmission exacte, ce qui permet de réessayer après approbation sans accepter un autre message à la même séquence.
- Les tests du receiver ont été adaptés à SQLiteReplayGuard et couvrent maintenant le refus d'un pair sans permission d'écriture. Ils sont ajoutés, non exécutés.


### C6 — ACK chiffré de bout en bout et retransmission stable

- Le coordinateur Android ne transmet plus directement la réponse HTTP au vérificateur JSON : il exige maintenant l'enveloppe `ORION-SYNC-AEAD`, la déchiffre avec la clé directionnelle ECDH/HKDF du pair et le contexte session/séquence attendu, puis vérifie le ACK signé. Une réponse HTTP 200 ou un ACK en clair ne suffit pas.
- Le handler HTTPS chiffré Termux utilisait déjà le chiffrement AEAD pour ses réponses, mais il régénérait auparavant une nouvelle signature ACK à chaque retransmission. Comme ECDSA peut produire des signatures différentes pour le même transcript, cela pouvait être rejeté comme réutilisation de séquence avec empreinte différente côté Android.
- `SQLiteSyncInboxStore` possède maintenant une table `sync_acknowledgements` et une méthode `get_or_create_ack`. L'ACK signé exact est chiffré au repos, lié au pair, à la clé, à la session, à la séquence, au batch et à son digest. Une retransmission retrouve les mêmes octets signés ; seul le conteneur AEAD externe est recréé avec un nouveau nonce.
- Le handler Termux utilise désormais `accept_authenticated` avec SHA-256 du WIRE signé, après validation de la permission `sync:write`. Une retransmission exacte est acceptée ; un autre WIRE réutilisant la même séquence est rejeté.
- Le cache ACK est borné à 2048 entrées et échoue fermé lorsqu'il est plein. Le stockage de l'ACK est fait après staging durable de l'inbox ; si le processus s'interrompt entre ces étapes, la retransmission exacte reprend le staging idempotent et crée ensuite l'ACK.
- Tests ajoutés : cache ACK chiffré après redémarrage, refus de réutilisation de séquence pour un autre batch, retransmission qui reproduit exactement les octets ACK signés, et aller-retour AEAD Android avec clé directionnelle.

Fichiers C6 :
- `termux-runtime/orion_sync_inbox.py`
- `termux-runtime/orion_sync_encrypted_https_handler.py`
- `termux-runtime/tests/test_orion_sync_inbox.py`
- `termux-runtime/tests/test_orion_sync_encrypted_https_handler.py`
- `android-app/app/src/main/java/com/orion/assistant/AndroidOrionSyncDeliveryCoordinator.kt`
- `android-app/app/src/androidTest/java/com/orion/assistant/AndroidOrionSyncAckVerifierTest.kt`

Cette intégration rapproche maintenant le protocole Android/Termux : BATCH signé, enveloppe AEAD, staging Termux autorisé et chiffré, ACK signé mis en cache puis enveloppé AEAD, déchiffrement Android, vérification de signature et replay, clôture durable de l'outbox. Aucun test n'a été exécuté ; l'interopérabilité reste à confirmer par les suites locales puis un E2E contrôlé.


### C7 — Consentement read-only cohérent côté Termux

- L'audit du registre Termux a révélé qu'il refusait une autorisation par domaine si le pair ne possédait pas aussi `sync:write`. Cela empêchait de donner uniquement `sync:read`, pourtant nécessaire pour autoriser un appareil distant à lire les données locales.
- Le registre accepte maintenant les domaines avec toute permission de synchronisation valide, y compris `sync:read` seul. La validation reste stricte : domaines et permissions sont bornés, signés dans le challenge d'enrôlement et protégés par le MAC du registre.
- Un test de registre a été ajouté : read-only KNOWLEDGE autorisé, écriture KNOWLEDGE refusée.


## Addendum — garde de compatibilité Android 8 à 11

L'application déclare `minSdk = 26`, mais le fournisseur d'identité fédérée P-256/ECDH utilise Android Keystore avec une exigence explicite `API 31+` (Android 12). Cette exigence ne doit pas être masquée par un fallback logiciel silencieux : les clés d'identité fédérée doivent rester dans Android Keystore.

Une anomalie d'initialisation a été corrigée : auparavant, `AndroidOrionFederationIdentityService.loadOrCreateIdentity()` pouvait écrire le Device ID persistant avant que le KeyStore refuse ECDH sur Android 8–11. Cela laissait un état partiel, ensuite interprété comme une identité existante sans clés. Le contrôle API 31+ est maintenant exécuté avant toute création du Device ID.

Conséquence produit : sur Android 8–11, les fonctions ORION locales non fédérées peuvent rester disponibles, mais l'initialisation du pairage/synchronisation fédérée est indisponible et doit afficher une incompatibilité explicite. Aucune migration automatique ni génération de clés de remplacement n'est autorisée. La validation sur API 26–30 et API 31+ reste à exécuter en tests instrumentés.

**Preuve du changement :** commit `82c7d48842df92e378889408c3aa09fde5f11da9`, fichier `AndroidOrionFederationIdentityService.kt`. Changement statique uniquement; aucun build/test exécuté.


## Addendum — renouvellement explicite du consentement de synchronisation

L'audit du registre Android a révélé que `grantSyncAccess()` utilisait `minOf(expiration_existante, maintenant + TTL)`. Cette logique permettait de raccourcir une autorisation, mais empêchait de prolonger une autorisation courte même après une nouvelle approbation explicite. Le problème touchait les renouvellements légitimes et pouvait conduire à des expirations inattendues.

Correction : un appel accepté à `grantSyncAccess()` exige toujours `explicitlyApproved = true` et remplace maintenant l'expiration par `now + authorizationTtlSeconds`. Il s'agit donc d'un renouvellement explicite, pas d'une extension silencieuse. Les permissions et domaines restent remplacés par les scopes expressément approuvés dans le même appel. L'expiration reste bornée par le TTL maximal du registre.

Un test instrumenté a été renforcé : il accorde d'abord un TTL de 60 secondes, puis renouvelle avec un TTL de 120 secondes et vérifie que l'expiration augmente uniquement après le second consentement explicite.

**Preuves :** commits `5bef2e6d1079d26bde597422911314be006505be` (correction) et `b02242c1b1abb376069a6b838afb94de25816249` (test). Test ajouté mais non exécuté; aucun build Android effectué.


## Addendum — portée de révocation et lacunes du cycle de vie des identités

Audit croisé Android/Termux du registre de confiance :

- Android AndroidKeystorePeerTrustStore.revoke() retire actuellement l'entrée entière du registre chiffré. Les permissions et domaines associés disparaissent donc avec l'identité. Le test instrumenté vérifie maintenant explicitement que les autorisations sync:read et sync:write ne sont plus accordées après révocation.
- Le registre fédéré Termux OrionAuthenticatedTrustRegistry.revoke() conserve au contraire un enregistrement d'état revoked, incrémente la version, met à jour le MAC et ajoute un événement à la chaîne d'audit dans une transaction SQLite. C'est une meilleure base pour empêcher une réinscription silencieuse et retracer les décisions.
- Le registre Android ne conserve pas de tombstone de révocation : après suppression, un nouvel appairage avec la même identité peut être présenté comme une première approbation. La révocation Android n'est pas encore propagée vers Termux et ne déclenche pas encore l'invalidation explicite des éléments outbox/sessions associés au pair.
- Aucune rotation cryptographique d'identité n'est implémentée. Il ne faut pas simuler une rotation en supprimant puis réépinglant une clé : la future transition doit être signée par l'ancienne clé, prouver la possession de la nouvelle clé, lier les deux fingerprints et être approuvée explicitement. Si l'ancienne clé est perdue, une procédure de récupération indépendante est nécessaire; elle ne peut pas être dérivée de la seule nouvelle clé.

Étape ajoutée dans la validation : le test Android vérifie maintenant la disparition des deux scopes après révocation. Test ajouté, non exécuté.

Travail restant avant de déclarer le cycle de vie complet :
1. Introduire un tombstone Android versionné et chiffré, avec migration du format existant et refus de ré-enrôlement silencieux après révocation.
2. Définir un message de révocation signé, daté, lié au pair et protégé contre le rejeu; le propager aux deux registres avec accusé de réception durable.
3. Invalider atomiquement les consentements, sessions et livraisons en attente du pair révoqué, sans supprimer les éléments de preuve nécessaires à l'audit.
4. Définir et tester la transition de rotation (ancienne signature + nouvelle preuve de possession + approbation) et une récupération séparée en cas de perte de clé.
5. Ajouter des vecteurs interopérables Kotlin/Python et tests négatifs avant toute activation réseau.

Ces points restent des lacunes explicites : aucun mécanisme de rotation ou de révocation fédérée propagée n'est déclaré opérationnel.


## Addendum — cohérence du transcript d'ACK de révocation Kotlin/Termux

L'audit des tests croisés a détecté une divergence dans les **fixtures de test**, pas dans les encodeurs de production : les attentes Python et Kotlin construisaient les séparateurs comme les deux caractères littéraux « \\ » et « n », alors que le protocole et les deux implémentations utilisent un saut de ligne LF. Les deux fixtures ont été corrigées pour utiliser le même séparateur LF que `revocation_ack_payload()` et `OrionFederationRevocationAck.signingPayload()`.

Les champs couverts restent liés dans le transcript : domaine, identifiants ACK/événement, empreinte de la requête brute, émetteur, cible et clé cible, répondant et clé répondante, version du registre, résultat et date d'émission.

**Portée de la preuve :** les deux fichiers ont été relus sur la branche après écriture et les attentes contiennent maintenant le séparateur LF. Les suites Python et Kotlin n'ont pas été exécutées dans cette phase; aucune interopérabilité runtime ni compilation Android n'est revendiquée.


## Addendum — publication atomique du handler d'autorité Termux

Un audit du chemin `configure_federation_revocation_handler_from_persistent_manifest()` a révélé une fenêtre de sûreté : le handler pouvait être publié avant la dernière lecture du manifeste persistant. Si cette lecture échouait (permissions, fichier remplacé ou erreur I/O), la configuration levait une exception alors qu'un handler nouvellement construit pouvait rester actif.

Correction intégrée :
- les champs d'état et l'ancien handler sont neutralisés dès le début de la reconfiguration;
- le manifeste est relu et son digest calculé **avant** la construction du handler;
- le handler est construit en mode `publish=False`, donc non accessible à la route HTTP;
- les octets du manifeste sont relus une seconde fois après l'initialisation de l'identité;
- le handler n'est publié qu'après concordance des deux digests;
- toute exception remet le handler, la version et le digest à `None`.

Un test Termux ajouté injecte un échec de lecture avant et après la construction du candidat et vérifie que le handler n'est jamais publié, y compris au moment de la seconde lecture. Ce test est ajouté mais **non exécuté** dans cette phase. Le garde détecte les erreurs et remplacements entre les lectures; il ne constitue pas une primitive anti-rollback matérielle et ne remplace pas la validation cryptographique du manifeste.


## Addendum — anti-réutilisation d'identifiant de révocation entre autorités

L'audit du registre SQLite confirme que l'idempotence d'une révocation est liée
à l'empreinte du transcript signé (payload canonique + signature), et non au seul
UUID de l'événement. Un renvoi strictement identique retourne
`ALREADY_APPLIED`; la réutilisation du même UUID avec un transcript différent
retourne `REJECTED`, même si l'événement initial a déjà été persisté et que le
registre a redémarré.

Un test complémentaire couvre désormais le changement d'autorité émettrice
avec conservation du même UUID, de la cible et de la version, après fermeture
et réouverture de la base SQLite. Il vérifie le rejet du second transcript,
l'absence de réactivation du pair et l'intégrité de la chaîne d'audit.

**État :** test ajouté et fichier poussé sur la branche; il n'a pas été exécuté
dans cet environnement. Cette vérification complète les cas déjà présents
(changement d'horodatage, retransmission identique, signature/autorité invalides,
version obsolète et horodatage futur). Elle ne constitue pas une preuve
d'interopérabilité Android–Termux ni un test de charge du registre.


## Addendum — quarantaine des ACK valides mais hors contexte

L'audit de la machine d'état de l'outbox de révocation a identifié un cas limite :
un vérificateur peut retourner un ACK cryptographiquement valide dont l'identifiant
d'événement ne correspond pas à la ligne traitée, ou dont l'émetteur local attendu
ne correspond pas à l'identité locale fournie. Le chemin précédent retournait
`CONFLICT` sans fermer l'état `IN_FLIGHT`; après expiration du bail, le même
événement pouvait être renvoyé indéfiniment.

Correction : ce cas est désormais persisté comme `REJECTED`, avec le code
`ACK_CONTEXT_MISMATCH` et les octets de l'ACK conservés pour diagnostic.
L'ACK n'est jamais considéré comme positif et le traitement ne repart pas
automatiquement en boucle.

Un test Kotlin supplémentaire construit un ACK valide du point de vue du
vérificateur mais lié à un autre identifiant d'événement. Il vérifie la
quarantaine persistante, le code d'erreur et la conservation des octets reçus.

**État de validation :** code et test enregistrés puis relus sur la branche.
Les tests Kotlin/JUnit n'ont pas été exécutés; aucune compilation Android ni
validation sur appareil n'est revendiquée.


## Addendum — persistance des preuves ACK non fiables

Le changement de quarantaine a révélé une contrainte supplémentaire dans le
stockage Android : `validEntry()` exigeait que tout état `REJECTED` contienne
un ACK décodable et correctement lié à l'événement. Cette règle empêchait
précisément de persister les réponses qui échouent à la vérification (JSON
malformé) ou qui sont valides mais hors contexte.

Le magasin Android accepte maintenant, uniquement pour les codes
`ACK_VERIFICATION_FAILED` et `ACK_CONTEXT_MISMATCH`, des octets de preuve
non vides et bornés par la taille maximale du protocole ACK. Ces octets restent
chiffrés par AES-GCM dans l'outbox; ils ne sont jamais promus au statut d'ACK
authentifié. Les ACK négatifs authentifiés conservent leurs validations
structurelles et contextuelles habituelles.

Un test instrumenté Android a été ajouté pour vérifier deux cas : une réponse
malformée/invérifiable et un ACK décodable mais rattaché à un autre événement.
Dans les deux cas, le magasin persiste les octets, le code de quarantaine et
permet leur relecture après redémarrage. Ce test, comme les tests Kotlin de la machine d'état, reste à
exécuter sur un environnement Android.


## Addendum — comptabilisation des livraisons abandonnées après expiration du bail

La revue du cycle de livraison a mis en évidence un angle mort : un processus pouvait mourir après la persistance de IN_FLIGHT et avant la persistance d'un résultat. À l'expiration du bail de 90 secondes, la livraison redevenait récupérable, mais cette récupération ne consommait aucun essai. Des redémarrages répétés pouvaient donc contourner la limite de huit tentatives, même si les erreurs réseau ordinaires étaient bien comptabilisées par scheduleRetry().

Correction dans le CORE :
- la récupération d'un IN_FLIGHT dont le bail a expiré incrémente le compteur d'essais abandonnés et inscrit DELIVERY_LEASE_EXPIRED;
- le compteur est conservé dans la ligne candidate effectivement revendiquée;
- lorsque cette récupération atteint MAX_ATTEMPTS, la ligne est durablement passée à EXHAUSTED et aucun nouvel octet n'est remis au transport;
- les livraisons PENDING initiales ne sont pas pénalisées, et la limite existante continue de compter les échecs réseau/protocole enregistrés par scheduleRetry().

Un test Kotlin couvre l'absence de reprise avant 90 secondes, la reprise à expiration, la persistance du compteur après rechargement et l'épuisement après des abandons successifs. Le code et le test ont été écrits sur la branche; le test n'a pas été exécuté ici. L'exécution Android/Termux et le scénario de panne réelle restent non vérifiés.


## Addendum — invariants d'état et transitions monotones de l'outbox Android

La revue complémentaire du magasin chiffré a identifié que la validation du contenu et la validation des transitions étaient insuffisamment séparées : une écriture répétée dans le même état pouvait modifier certaines métadonnées, même si les octets signés de l'événement restaient immuables.

Renforcements intégrés :
- le CORE valide désormais les métadonnées propres à chaque état : une ligne PENDING attend son échéance et ne contient pas d'ACK; IN_FLIGHT ne contient pas d'ACK et reste sous la limite d'essais; ACKNOWLEDGED/REJECTED/CONFLICT exigent une preuve ACK; EXHAUSTED exige exactement la limite d'essais, sans ACK et avec un code d'erreur;
- le magasin Android compare désormais l'événement immuable et vérifie les transitions à partir des lignes complètes, pas uniquement des noms d'état;
- les réécritures terminales ou PENDING dans le même état ne peuvent plus modifier les métadonnées ou les preuves;
- la seule mise à jour IN_FLIGHT → IN_FLIGHT admise est la reprise d'un bail expiré, avec horodatage strictement croissant, compteur augmenté d'une unité et code DELIVERY_LEASE_EXPIRED;
- les transitions PENDING → IN_FLIGHT, IN_FLIGHT → PENDING, vers un état ACK terminal ou vers EXHAUSTED vérifient maintenant les compteurs, échéances et preuves attendus.

Tests ajoutés : rejet d'une falsification de métadonnées dans le même état IN_FLIGHT, reprise de bail avec compteur et code persistés après recréation du magasin, ainsi que gestion par le coordinateur d'une exception transport et d'une réponse ACK trop volumineuse. Ces tests sont ajoutés et les fichiers ont été relus sur la branche; ils n'ont pas été exécutés dans cet environnement. Aucune compilation Android, exécution instrumentée ou validation sur appareil n'est revendiquée.

### Addendum — CORE transition enforcement independent of storage adapter

- Centralized the revocation outbox transition policy in `OrionFederationRevocationOutbox.persist()`, above the storage interface. The CORE state machine now checks immutable event identity/bytes, monotonic timestamps, queued/terminal immutability, lease-recovery attempt accounting, retry scheduling, and terminal ACK/exhaustion metadata before calling any store adapter.
- This prevents custom, in-memory, or future storage adapters from weakening the transition contract merely because they do not implement the Android Keystore store's own persistence checks. The Android adapter retains its independent validation as defense in depth.
- GitHub source update was fetched back and verified. Kotlin tests, Android instrumentation, device execution, and APK build were not run in this environment.

### Addendum — delivery lease cannot be bypassed by read-only lookup

- Closed a delivery-path gap in `OrionFederationRevocationOutbox.loadForDelivery()`: it now returns bytes only for due `PENDING` rows. An `IN_FLIGHT` row is never exposed by this non-claiming accessor, even after reopening the outbox from durable storage. Callers must use `claimForDelivery()` to atomically acquire or recover the lease before sending.
- Updated the CORE test that exercises the legacy lookup and added `readOnlyDeliveryLookupCannotBypassAnActiveLease`, covering both the live instance and a newly reconstructed instance backed by the same store.
- GitHub files were fetched back after edits. Tests remain authored but not executed; no Android build, Termux/device run, or Actions workflow was started.


### Addendum — calcul atomique du backoff de révocation

- Le coordinateur calculait auparavant le délai exponentiel à partir d'un snapshot séparé de la transition de retry. Entre la lecture du compteur et l'écriture, un autre worker pouvait faire évoluer la ligne, ce qui rendait le délai potentiellement obsolète.
- Le calcul est maintenant déplacé dans `OrionFederationRevocationOutbox.scheduleRetryWithBackoff()`, sous le même moniteur CORE que la validation de l'état IN_FLIGHT et la persistance de la transition. Le délai est dérivé du compteur réellement courant : base × 2^attempts, plafonné à sept jours et protégé contre les débordements.
- Le coordinateur délègue directement cette opération au CORE; il ne décide plus du backoff depuis un snapshot détaché.
- Un test vérifie les deux premiers délais (60 puis 120 secondes), le compteur durable et l'échéance résultante.

**État :** fichiers modifiés sur la branche et vérification de relecture prévue après écriture. Test ajouté mais non exécuté; aucune compilation, instrumentation Android, exécution Termux ou workflow Actions n'a été lancé.



### Addendum — fencing des résultats issus d'un bail expiré

- Audit du coordinateur : un transport peut rester suspendu au-delà du bail de 90 secondes. Un second worker peut alors récupérer la livraison, mais l'ancien worker pourrait revenir ensuite et enregistrer un retry ou un ACK au nom du nouveau propriétaire.
- Le CORE exige désormais que le timestamp de bail présenté par le coordinateur corresponde exactement au timestamp de la ligne IN_FLIGHT courante avant d'accepter un retry avec backoff ou un ACK. Le coordinateur transmet le timestamp de sa propre acquisition; une réponse tardive d'un ancien worker est rejetée avec CONFLICT.
- Tests ajoutés pour les deux chemins : un ancien propriétaire ne peut ni reprogrammer la livraison ni valider un ACK après récupération du bail par un autre worker.
- Cette protection est un fencing par génération temporelle persistée, adaptée au contrat actuel où le bail dure 90 secondes et les timestamps sont en secondes. Pour une évolution future, un identifiant de bail aléatoire persistant serait encore plus robuste face à une horloge système non monotone ou à des appels directs hors coordinateur.

**Validation :** sources relues après écriture; tests ajoutés mais non exécutés. Aucun build Android, test Termux ou workflow Actions lancé.


### Addendum — cohérence des API de bail et des tests Android

- Relecture croisée du CORE et de l'instrumentation Android : les nouveaux paramètres de fencing avaient laissé des appels de test Android utilisant encore l'ancienne signature d'ACK. Ils ont été alignés sur le timestamp exact de l'acquisition du bail.
- Le test Android de persistance attendait encore que `loadForDelivery()` révèle le payload d'une entrée IN_FLIGHT. Cette attente contredisait désormais la garantie PENDING-only; elle vérifie maintenant que la lecture passive et une nouvelle tentative de claim ne divulguent pas les octets avant expiration du bail.
- La transition de retry bas niveau est maintenant privée au CORE : les consommateurs passent par `scheduleRetryWithBackoff()`, qui impose le fencing. Un ancien propriétaire reçoit explicitement `CONFLICT` lorsque son bail ne correspond plus; les paramètres mal formés restent `INVALID`.
- Le test Android utilise désormais la même API fenced. Les appels de test ACK connus ont été relus et leurs timestamps vérifiés.

**Validation :** fichiers relus après écriture et appels statiques contrôlés. Les tests Kotlin/JVM et Android instrumentation ne sont pas exécutés dans cette session; aucune compilation, exécution Termux ou action GitHub n'a été lancée.


### Addendum — verrouillage de la suppression dans le magasin Android

- Le magasin chiffré exposait `remove(eventId)` et pouvait donc supprimer directement une ligne PENDING, IN_FLIGHT ou une preuve terminale REJECTED/CONFLICT si un appelant contournait le garde-fou du CORE.
- Le magasin Android impose maintenant lui-même la règle : seule une entrée ACKNOWLEDGED avec des octets ACK présents peut être supprimée. Une entrée absente reste une suppression idempotente; toute autre suppression est refusée.
- L'instrumentation Android vérifie le refus de suppression pour les états CONFLICT, REJECTED, PENDING et IN_FLIGHT. Elle vérifie également que la lecture passive ne contourne pas un bail actif et utilise les nouvelles signatures fenced des ACK et retries.

**Validation :** modifications relues sur la branche. Les tests Android instrumentation restent à exécuter sur un appareil/émulateur; aucune exécution Termux ou action GitHub n'a été lancée.


### Addendum — archivage chiffré et durable des ACK avant nettoyage de l'outbox

L'audit du cycle de vie des preuves a montré que le contrat documentaire de `removeAcknowledged()` disait « archiver avant suppression », mais que l'interface de stockage ne fournissait pas de primitive d'archivage : l'appelant pouvait supprimer directement après une simple vérification d'état. Cette lacune rendait la rétention des preuves dépendante de l'appelant.

**Corrections intégrées :**
- Le contrat `OrionFederationRevocationOutboxStore` expose maintenant `archiveAcknowledged(entry)` et `hasArchivedAcknowledgement(entry)`. Le CORE archive d'abord les octets exacts de l'événement et de l'ACK, vérifie ensuite la présence de la même preuve, et ne demande la suppression de la ligne outbox qu'après ces deux confirmations.
- Le magasin Android conserve l'archive dans un fichier AtomicFile distinct, chiffré AES-GCM avec la clé Android Keystore de l'outbox et un domaine AAD distinct. Le fichier est borné à 512 preuves et 16 MiB; si la limite est atteinte, le nettoyage échoue de manière sûre et la ligne reste dans l'outbox.
- La suppression directe dans le magasin Android exige désormais la présence de l'archive exacte. Les doublons d'archivage sont idempotents; un même identifiant ne peut pas être lié à des octets d'événement ou d'ACK différents.
- Le chemin de crash entre l'archivage et la suppression est sûr : si le processus s'arrête après le commit de l'archive, la ligne reste dans l'outbox et le nouvel essai d'archivage reconnaît la preuve identique avant de retenter la suppression.
- Les tests CORE et coordinateur utilisent maintenant un magasin mémoire qui impose lui aussi l'archivage avant suppression. Un test Android vérifie le chiffrement, la persistance après recréation du magasin et le refus de suppression directe avant archivage. L'état de stockage Android est réinitialisé entre tests d'instrumentation pour éviter les dépendances d'ordre.

**Autres corrections de cohérence :** le test CORE appelait encore l'ancienne méthode de retry devenue privée; il utilise maintenant `scheduleRetryWithBackoff()`. Le test ACK négatif/positif a été séparé en deux livraisons, car un ACK négatif authentifié termine correctement la première livraison en CONFLICT et ne peut pas être suivi d'un ACK positif sur la même ligne.

**Limites connues :** l'archive est append-only à ce stade, sans export, rotation, politique de rétention ni restauration utilisateur. À 512 entrées ou 16 MiB, l'archivage refuse toute nouvelle suppression; il faut concevoir un export signé/chiffré et une politique de capacité avant usage prolongé. Le fichier d'archive et l'outbox sont deux AtomicFile distincts : le protocole archive-first garantit qu'un crash ne perd pas une preuve, mais il peut laisser un doublon temporaire dans l'outbox. Les tests sont ajoutés, non exécutés; aucun build Android, test Termux ou workflow Actions n'a été lancé.


- Complément de durcissement de l'archive : la vérification compare maintenant l'intégralité du snapshot acquitté (identifiants, cible, répondant, version, horodatages, tentatives, code d'erreur, digest, octets exacts de l'événement et octets exacts de l'ACK), et pas seulement les deux blobs. Un événement/ACK identique ne peut donc pas être réutilisé pour archiver un snapshot aux métadonnées différentes. Le test Android couvre aussi le refus de réassociation du même event ID à des octets ACK modifiés.


- Isolation des tests instrumentés : le magasin Android accepte désormais un répertoire et un alias Keystore dédiés, avec les valeurs de production inchangées par défaut. Les tests utilisent un sous-répertoire de cache et un alias `orion.test.*`; leur préparation ne supprime plus le fichier outbox, l'archive ou la clé Keystore de l'application réelle. Cela évite qu'un test exécuté sur un téléphone contenant des données ORION efface des preuves de révocation utilisateur.


### Addendum — vecteurs de référence communs Kotlin / Termux (événement et ACK)

Ajout de deux fixtures de protocole stables dans `orion-core/src/test/resources/federation/` :
- `revocation-v1-golden.json` fixe les octets JSON canoniques (y compris le nom d'affichage Unicode), le transcript signé séparé par LF et le SHA-256 exact de l'enveloppe.
- `revocation-ack-v1-golden.json` fixe les champs de l'ACK et le transcript signé exact, également séparé par LF.

Les tests Kotlin du codec de révocation et du protocole ACK lisent les fixtures via les ressources de test. Les tests Termux lisent les mêmes fichiers depuis la racine du dépôt et vérifient que les fonctions Python produisent exactement les mêmes octets de transcript et le même JSON/digest. Ces vecteurs détectent les dérives de tri JSON, d'encodage UTF-8, de Base64, d'identifiants, de version, de timestamp ou de séparateur de ligne entre les deux plateformes.

Les signatures des vecteurs sont des octets déterministes de test; elles ne représentent pas une clé privée réelle et ne doivent jamais servir à authentifier une révocation en production. Les tests ont été ajoutés et les fichiers relus via GitHub, mais aucun test Kotlin/Gradle ni test pytest n'a été exécuté dans cette session.


- Alignement des magasins mémoire de test : ils comparent maintenant le snapshot ACK complet (métadonnées de livraison, empreinte et octets) au lieu de ne comparer que les octets de l'événement et de l'ACK. Un test CORE vérifie explicitement qu'un snapshot avec métadonnées modifiées ne peut ni être considéré comme archivé ni être réarchivé sous le même identifiant.


### Addendum — audit du fencing temporel et spécification du bail opaque

La prochaine faiblesse de la livraison de révocations est désormais isolée et documentée. Le fencing actuel compare le timestamp de la ligne IN_FLIGHT avec le timestamp transmis par le worker. Il bloque le cas courant d'une réponse tardive après reprise, mais reste dépendant de l'horloge murale et de sa résolution à la seconde. Un timestamp identifie un instant, pas de façon intrinsèque le propriétaire d'un bail.

Un document de conception a été ajouté : `docs/development/ORION_REVOCATION_OPAQUE_LEASE_DESIGN.md`. Il définit le contrat cible : token opaque CSPRNG généré à chaque acquisition/reprise, conservation uniquement dans l'état IN_FLIGHT, effacement sur toute transition sortante, transmission locale au coordinateur et vérification obligatoire pour ACK/retry. Il couvre également le format Android VERSION=2, la migration explicite des snapshots VERSION=1, les invariants de stockage et la matrice de tests CORE/Android/coordinateur.

**Décision de sûreté :** aucune modification partielle du modèle ou du format chiffré n'a été introduite dans cette étape. Le CORE, le coordinateur et le magasin Android doivent migrer ensemble ; ajouter un token dans un seul composant créerait une fausse garantie ou une incompatibilité de persistance. Le fencing temporel reste donc le mécanisme réellement actif jusqu'à l'implémentation complète et aux tests.

**Validation :** le document a été créé sur la branche et sera relu ci-dessous. Aucun test Kotlin, Gradle, Android instrumenté, Termux ou E2E n'a été exécuté. Aucun workflow Actions n'a été lancé.


### Addendum — fencing par token opaque intégré au CORE et à Android

Le fencing temporel des révocations a été remplacé dans le chemin de livraison principal par un token opaque UUID v4.

- `OrionFederationRevocationOutboxEntry.leaseId` est obligatoire et syntaxiquement contrôlé pendant IN_FLIGHT ; il est absent des états PENDING et terminaux.
- `claimDelivery()` retourne un `OrionFederationRevocationDeliveryClaim` qui lie les octets exacts à un token local. Chaque acquisition et reprise émet un nouveau token.
- Les méthodes CORE d'ACK et de retry comparent désormais le token capturé, et non `updatedAtEpochSeconds`. Les résultats périmés sont rejetés par CONFLICT.
- Le coordinateur garde le token hors du protocole réseau et le transmet uniquement aux opérations locales de l'outbox.
- Le magasin Android passe au format chiffré VERSION=2. Le lecteur reconnaît explicitement VERSION=1, invalide les anciens baux IN_FLIGHT en les replaçant en PENDING avec le code `LEGACY_LEASE_REISSUE_REQUIRED`, puis réécrit le snapshot normalisé en V2.
- Tests écrits : token unique, mutation défensive des octets de claim, refus de tokens vides/arbitraires/anciens, ACK tardif après reprise, persistance du token après redémarrage et migration d'un snapshot V1 chiffré.

**Validation réellement effectuée :** relecture des six fichiers Kotlin modifiés sur le commit de branche et contrôles statiques de présence/absence des anciens paramètres temporels dans les signatures actives. Aucun Gradle/JUnit/instrumentation test n'a été exécuté ; aucun build Android ni test Termux/E2E n'a été lancé. Les anciens wrappers `claimForDelivery()` et `markInFlight()` ont été supprimés pour empêcher toute acquisition sans conservation du token. Les callsites internes ont été migrés vers `claimDelivery()`.

**Risque/étape suivante :** exécuter les tests JVM et Android instrumentés, puis auditer les appels externes à `claimForDelivery` et retirer le wrapper après migration complète. Vérifier également les snapshots V1 réels sauvegardés avant activation sur appareil.


### Addendum — concurrence réelle sur l'acquisition d'un bail

Un test JVM supplémentaire, `simultaneousWorkersCannotAcquireTheSameActiveDeliveryLease`, lance deux threads synchronisés derrière une barrière et leur fait réclamer le même événement au même instant logique. L'invariant vérifié est qu'un seul worker obtient un `DeliveryClaim`, que la ligne persistée reste IN_FLIGHT et que son token reste valide. Ce test complète les scénarios séquentiels déjà présents (reprise, ACK tardif et retry périmé).

**Statut :** test ajouté et relu sur GitHub. Il n'a pas été exécuté ; il ne constitue donc pas encore une preuve de concurrence à l'exécution. Les tests Android V1 couvrent désormais IN_FLIGHT, PENDING avec normalisation d'un `nextAttemptAtEpochSeconds` antérieur à `updatedAtEpochSeconds`, ainsi que le rejet d'un snapshot tronqué. Les variantes terminales V1 (ACKNOWLEDGED/REJECTED/CONFLICT/EXHAUSTED) restent à couvrir avant déploiement.

### Addendum — validation stricte de l'identifiant de bail et migration V1 tronquée

Le test `persistedLeaseMustBeAnRfc4122UuidV4` vérifie désormais la version UUID 4 et la variante RFC attendue sur le token réellement généré, en plus des rejets des valeurs invalides.

Le test instrumenté Android `truncatedLegacyV1SnapshotFailsClosedWithoutRewritingIt` construit un snapshot V1 authentifié AES-GCM dont l'en-tête annonce une entrée sans fournir son contenu. Il vérifie que le chargement échoue et que le fichier chiffré d'origine n'est pas réécrit. Cela protège contre une migration partielle qui masquerait une corruption en remplaçant les données historiques.

**Statut :** modifications enregistrées et relues sur la branche de convergence. Les tests restent non exécutés : aucune compilation Kotlin, aucun test JVM/instrumenté, aucun test Termux et aucun E2E n'a été lancé. Ne pas déployer avant ces validations.


### Addendum — migration V1 PENDING avec horodatage de retry ancien

Ajout du test instrumenté Android `legacyV1PendingSnapshotWithStaleRetryTimeIsNormalizedAndPersistedAsV2`. Il fabrique un snapshot V1 authentifié dans lequel une entrée PENDING possède un `nextAttemptAtEpochSeconds` antérieur à `updatedAtEpochSeconds`, cas historique que le format V2 strict refuse. Le chargement doit normaliser le prochain retry à l'horodatage de mise à jour, préserver l'événement signé, le nombre de tentatives et le code d'erreur, puis réécrire le snapshot au format courant. Une seconde instance du store relit le résultat pour vérifier la persistance et non une simple normalisation en mémoire.

**Statut :** test ajouté et relu au commit `29bbe8d50513aa0e9a1d33af2f871b5c9c434de9`. Il n'a pas été compilé ni exécuté. Les états terminaux V1 REJECTED/CONFLICT/EXHAUSTED sont désormais couverts par des tests dédiés. Aucune activation sur appareil n'est autorisée sur la seule base de ces tests statiques.


### Addendum — conservation des ACK terminaux V1

Le test instrumenté Android `legacyV1AcknowledgedSnapshotRetainsExactAckEvidenceDuringV2Migration` construit un événement signé, lui associe une preuve ACK positive cohérente, puis sérialise le snapshot au format historique V1. Il vérifie que la migration vers V2 conserve l'état ACKNOWLEDGED, les octets exacts de l'événement et les octets exacts de l'ACK, sans créer de bail, puis relit le snapshot avec une seconde instance du store.

Cette couverture complète désormais les migrations V1 IN_FLIGHT, PENDING (y compris l'horodatage de retry ancien) et ACKNOWLEDGED. Les états terminaux V1 REJECTED, CONFLICT et EXHAUSTED restent non couverts.

**Statut :** test ajouté et relu au commit `2764f65e537291a2038ddfdd6216ef30948705bc`. Aucun test Android n'a été compilé ou exécuté ; la validation instrumentée sur appareil demeure obligatoire.


### Addendum — conservation de l'état terminal EXHAUSTED V1

Ajout du test instrumenté Android `legacyV1ExhaustedSnapshotRetainsTerminalRetryMetadataDuringV2Migration`. Il fabrique un snapshot V1 EXHAUSTED avec le nombre maximal de tentatives, un code d'erreur terminal et des horodatages cohérents. La migration V2 doit préserver l'état terminal, le compteur, le code d'erreur, les octets de l'événement et l'absence de bail/ACK. Une seconde instance du store confirme que ces métadonnées sont durablement relues.

La matrice de migration V1 couvre maintenant IN_FLIGHT, PENDING (y compris retry antérieur à updatedAt), ACKNOWLEDGED, EXHAUSTED et le rejet d'un snapshot tronqué. REJECTED et CONFLICT restent à tester.

**Statut :** test ajouté et relu au commit `af96079fff0c5fdc1e972e93c36a4d723635adb4`. Pas de compilation ni d'exécution Android à ce stade.


### Addendum — matrice complète des états V1 terminaux

Ajout du test instrumenté Android `legacyV1RejectedAndConflictSnapshotsRetainExactAckEvidenceDuringV2Migration`. Il fabrique successivement deux snapshots V1 authentifiés : un état REJECTED avec ACK négatif `REJECTED`, puis un état CONFLICT avec ACK `STALE_REGISTRY_VERSION`. Pour chaque cas, le test vérifie la cohérence structurelle de l'entrée, la conservation de l'état terminal, du code d'erreur, des octets exacts de l'événement et de l'ACK, ainsi que la relecture durable par une seconde instance du store.

La matrice V1 couvre désormais les six états du modèle : IN_FLIGHT, PENDING, ACKNOWLEDGED, REJECTED, CONFLICT et EXHAUSTED. Le scénario de snapshot tronqué vérifie en parallèle le comportement fail-closed.

**Statut :** test ajouté et relu au commit `1b160cf106d8a8524da66f4f61b9dc3c25080742`. Couverture statique du code seulement : aucune compilation, aucun test Android instrumenté et aucun test sur appareil n'ont été exécutés.


## Addendum — épuisement après crashs répétés du worker

- Ajout du test JVM `repeatedProcessCrashesEventuallyExhaustDeliveryLeaseBudget` dans `OrionFederationRevocationOutboxTest.kt`.
- Le scénario démarre une livraison, simule sept expirations/reprises successives du bail et vérifie à chaque reprise la rotation du lease ID opaque ainsi que l'incrément durable du compteur.
- À la huitième tentative abandonnée, le test exige l'état terminal `EXHAUSTED`, le code `DELIVERY_LEASE_EXPIRED`, l'absence de lease actif et la validité du payload conservé.
- Cette couverture ferme le risque de boucle de redémarrages/crashs qui contournerait le plafond de tentatives sans jamais enregistrer un échec réseau.
- Statut : test ajouté et relu sur la branche ; **non compilé et non exécuté**. Aucun test JVM, Android instrumenté, Python, build ou E2E n'a été lancé dans cette phase.


## Addendum — durcissement des frontières de persistance et de temps

- Android instrumenté : ajout de `authenticatedLegacySnapshotWithTrailingBytesFailsClosedWithoutRewritingIt`. Le test construit un snapshot V1 authentifié AES-GCM dont l'en-tête annonce zéro entrée mais dont le plaintext contient des octets surnuméraires ; le chargeur doit échouer fermé et laisser les octets chiffrés intacts.
- CORE JVM : ajout de `wallClockRollbackCannotReclaimOrCompleteAnActiveLease`. Une horloge reculée ne peut ni reprendre un bail actif ni programmer un retry ; le token et l'état IN_FLIGHT restent inchangés. Une reprise n'est permise qu'après expiration selon le temps fourni et génère un nouveau token.
- Avec l'ajout précédent sur les crashs répétés, ces scénarios renforcent trois frontières : budget d'essais après crash, monotonie temporelle des baux et validation stricte du format persistant.
- Statut : tests ajoutés et relus depuis les blobs GitHub ; aucune compilation ni exécution JVM/Android n'a été réalisée dans cette phase.

### C1 — Expiration stricte des leases, même avant réclamation

- Le fencing précédent rejetait un ancien worker après qu'un autre worker avait réclamé la livraison, mais laissait une fenêtre entre l'expiration du bail (90 s) et cette nouvelle réclamation.
- acceptAck refuse désormais un ACK à partir de la frontière exacte d'expiration du bail, même si le token est encore celui stocké. Le vérificateur ACK n'est pas appelé dans ce cas.
- scheduleRetryWithBackoff refuse également une transition tardive : seul le prochain claimant peut récupérer et comptabiliser l'essai abandonné.
- Deux tests CORE couvrent cette fenêtre sans exiger qu'un second worker ait déjà réclamé l'événement.
- Les tests sont ajoutés mais non exécutés ; compilation et validation runtime restent à faire.
### C1 — Reprise après panne entre archivage ACK et suppression outbox

- Le test CORE positif simule maintenant un échec de suppression après que l'archive ACK a été durablement écrite.
- Le premier nettoyage retourne STORE_ERROR et conserve l'entrée ACKNOWLEDGED ; le second répète l'archivage de façon idempotente, confirme la même preuve, puis supprime l'entrée.
- Le test vérifie que l'archive n'est pas réécrite avec une preuve ou des métadonnées différentes.
- Couverture écrite et relue sur la branche ; aucun test JVM n'a été exécuté.
### C1 — Fencing de leases entre instances Android indépendantes

- Un test instrumenté ouvre deux objets outbox distincts sur le même répertoire chiffré, après chargement du même état PENDING.
- La première instance acquiert le bail ; la seconde, dont le cache mémoire est obsolète, ne peut pas faire accepter une seconde acquisition par le store durable.
- Une instance fraîche ne récupère le travail qu'à la frontière des 90 secondes ; le test vérifie la rotation du leaseId et l'incrément du compteur d'essais.
- Cette couverture complète le test de concurrence multi-thread CORE : elle vérifie l'arbitrage du verrou partagé et la validation de transition du store Android entre instances distinctes.
- Test écrit, commit et présence relus ; instrumentation non exécutée et compilation Android non effectuée.


### C1 — Idempotence de l’archive ACK entre instances Android indépendantes

- Ajout d’un test d’instrumentation qui construit deux adaptateurs de stockage distincts sur le même répertoire chiffré et la même clé Android Keystore.
- Après création et validation d’un ACK, la première instance écrit l’archive et la seconde répète l’opération : la répétition doit réussir sans dupliquer ni modifier la preuve.
- Une seconde instance tente ensuite de réutiliser le même identifiant d’événement avec des octets ACK altérés : l’écriture et la confirmation de cette preuve doivent échouer, tandis que l’archive originale et la ligne ACK de l’outbox restent intactes.
- Ce test complète la couverture précédente du scénario archive-écrite / suppression différée et de la détection de rebind de preuve.
- **Statut :** test ajouté et relu sur la branche ; non compilé et non exécuté faute de runner Android disponible. Il valide plusieurs instances dans un même processus, pas une concurrence multi-processus.


### T1 — Sérialisation du cycle de vie du serveur JARVIS Termux

- Le démarrage et l'arrêt de `OrionWebConsole` passent désormais par un même `RLock` de cycle de vie.
- Deux appels `start()` simultanés ne peuvent plus franchir ensemble le contrôle `_server is not None` et publier deux listeners concurrents.
- Les appels `stop()` concurrents sont sérialisés ; l'arrêt reste idempotent et un redémarrage ultérieur reste possible.
- Deux tests Python ont été ajoutés : démarrages concurrents (exactement un listener accepté) et arrêts concurrents (aucune exception, références serveur/thread libérées).
- **Portée :** ce changement ferme une course de concurrence dans le cycle de vie du serveur web. Il ne démontre pas la cause du processus Termux qui disparaît sur l'Infinix et ne remplace pas un test sur l'appareil.
- **Statut :** fichiers modifiés et relus sur la branche ; tests Python non exécutés dans cette session, aucun accès shell Termux actif.



### T2 — Récupération après échec de bind du serveur JARVIS

- Ajout d'un test qui réserve temporairement le port localhost, vérifie que le démarrage ORION échoue sans publier de référence serveur/thread, libère le port, puis redémarre la même instance et valide `/health`.
- Ce scénario vérifie la récupération après conflit de port sans fallback silencieux vers un autre port, ce qui est important puisque le client Android attend le port configuré.
- Le test garantit aussi le nettoyage de la ressource de test et l'arrêt du serveur après succès.
- **Statut :** test ajouté et relu sur la branche `brain` ; non exécuté dans cette session. Il ne démontre pas encore la stabilité du processus Termux sous pression mémoire ou en arrière-plan Android.


### T2 — Récupération après échec du démarrage du thread JARVIS

- Le lanceur de la console libère désormais le socket HTTP si la création du thread serveur échoue après le bind.
- Les références internes serveur/thread sont remises à l'état arrêté avant de propager l'erreur initiale ; une nouvelle tentative de démarrage reste possible.
- Un test de régression simule l'échec de `Thread.start()`, vérifie la remise à zéro, puis redémarre la même instance et vérifie le endpoint authentifié `/health`.
- Ce test est ajouté mais n'a pas été exécuté dans cet environnement. Il ne prouve pas la stabilité du processus Termux sous pression mémoire ou en arrière-plan.


### T2 — Ouverture du navigateur non bloquante

- L'ouverture de l'interface via `termux-open-url` ou le navigateur système est désormais facultative : une erreur de lancement du navigateur ne transforme plus un serveur local déjà démarré en échec apparent.
- Un test de régression simule l'absence de navigateur et une exception d'ouverture, puis vérifie que le endpoint authentifié reste disponible.
- Test ajouté, non exécuté dans cet environnement.


## Audit CI — compilation Kotlin bloquante (2026-12-09)

- Le workflow Android « Construire ORION APK » a échoué sur le commit 88a34c891af0bce58e7b9557729307f885985d4d (run GitHub Actions 48279345759). L'échec intervient dans :orion-core:compileKotlin, avant la vérification et la publication de l'APK.
- Les erreurs du compilateur comprennent : accès non sécurisé à des dépendances nullable dans OrionDocumentPipeline.kt ; appels/arguments incompatibles dans OrionFederationRevocationAck.kt et OrionFederationRevocationJsonCodec.kt ; propriétés et horloge non résolues dans OrionPlatformEngines23To33.kt ; redéclarations de contrats portables entre PortableDataImportCoordinator.kt, PortableDataStagingContracts.kt, PortableDataBundleVerifier.kt et les fichiers de politique de chemins ; type de retour incorrect dans PortableDataEncryptedZipBundleArchive.kt ; constante MAX_HISTORY manquante dans PortableDataSnapshotPinStore.kt ; fonction deleteTree non résolue dans PortableDataSnapshotRestoreStaging.kt ; séquence d'échappement invalide dans PortableModelArchivePolicy.kt.
- Il s'agit de blocages de compilation Kotlin, pas d'échecs des nouveaux tests JARVIS Termux. Le workflow concerné est le pipeline APK ; il n'exécute pas la suite Python Termux.
- Priorité de remédiation : consolider d'abord les contrats portables redéclarés (choisir une définition canonique et aligner les signatures), puis corriger les erreurs Kotlin restantes par fichier, relancer :orion-core:compileKotlin, les tests unitaires Android et enfin le workflow APK.
- Les correctifs JARVIS Termux (nettoyage après échec de démarrage du thread, ouverture navigateur non bloquante et tests de régression associés) sont maintenant intégrés à main via fast-forward au commit 276cc0ce80d77bb6a57eee39c79fed6f55925da4.
- Statut : inventaire établi depuis les logs du run cité ; aucune correction Kotlin ni aucun nouveau test Android n'est déclaré comme exécuté ou validé dans cette entrée.


## Audit tests Termux — résultats CI et correctifs en cours (2026-12-09)

- Run 48284934529 : la syntaxe des scripts shell passe ; l'ancienne découverte unittest exécute 529 tests mais termine avec 5 échecs et 30 erreurs. Causes relevées : dérive entre FederatedDevice et les champs utilisés par le registre, fixture du test concurrent sans initialisation, dépendance pytest absente, tests de compatibilité obsolètes et attentes de tests désalignées des contrats actuels.
- Le workflow a été ajusté pour installer pytest et découvrir aussi les tests fonctionnels pytest, qui étaient auparavant ignorés par unittest.
- Run 48285837604 : 525 tests passent, 10 échouent et 2 erreurs persistent. Les corrections correspondantes sont en cours sur la branche integration/kotlin-compile-fixes-20261209 : champs du registre alignés sur display_name/signing_public_key, tests de confiance et anti-rejeu actualisés, fixtures de transport corrigées, et helpers de journal renommés pour éviter leur découverte comme tests.
- Run 48286704420 : en attente au moment de cette mise à jour. Les corrections les plus récentes n'ont donc pas encore de résultat CI vérifié.
- La branche de correction comprend aussi des correctifs Kotlin identifiés à partir du run APK 48279345759 et un test de propriété des fichiers restaurés depuis snapshot. La validation Android a été sautée dans les runs qui se sont arrêtés sur les tests Termux ; aucune compilation Kotlin n'est encore confirmée pour cette branche.
- **Règle d'intégration :** ne pas fusionner cette branche de réparation dans main avant un run vert couvrant Termux et la compilation/tests JVM Android. Les trois correctifs JARVIS Termux déjà validés statiquement restent sur main ; leur exécution unitaire et leur validation sur l'Infinix restent à confirmer.


## Validation complémentaire Android — 2026-12-09

- Run `48286704420` : la suite complète Termux via pytest est verte — **535 tests réussis et 46 sous-tests réussis**. La validation shell est également passée. Ce run n'a pas lancé Android, car le dernier commit concernait uniquement Termux.
- Run `48287786107` : les tests Termux sont passés, mais la compilation des tests JVM a révélé plusieurs erreurs Kotlin Android (interpolation `$HOME`, propriété `singleLine`, retours de fonctions, constantes utilisant `MAGIC.size`, référence de méthode ambiguë et smart cast nullable). Ces erreurs ont été corrigées sur la branche de réparation.
- Run `48288594434` : compilation de l'application Kotlin réussie et **85 tests JVM exécutés, 1 échec** dans `OrionKnowledgeCapabilitiesTest`. Le test attendait à tort que le booléen historique `confirmed` autorise une écriture destructive ; le contrat CORE exige un jeton d'approbation unique lié à l'action. Le test a été corrigé pour utiliser `OrionActionConfirmationAuthority`.
- Run `48289245400` : suite Termux passée, tests JVM passés, assemblage APK et APK de tests passé. La compilation des tests instrumentés a ensuite révélé une importation manquante et deux assertions erronées sur le retour de `File.writeBytes`. Ces défauts de test ont été corrigés sur la branche de réparation.
- Run `48290222948` : suite Termux, tests JVM et assemblage APK réussis ; tests instrumentés API 35 toujours en cours au moment de cette note. Aucun résultat instrumenté final ni validation sur téléphone n'est encore revendiqué.
- Le correctif reste proposé dans la PR brouillon #14 ; `main` n'a pas reçu ces réparations non encore validées de bout en bout.


## Échec d'infrastructure de l'émulateur API 35 et relance (2026-12-09)

- Run `48290222948` : les 535 tests Termux et les 85 tests JVM sont passés ; les APK debug et APK de tests instrumentés ont été assemblés. La phase instrumentée n'a exécuté **aucun test (0/0)** : l'émulateur a rencontré des erreurs ADB répétées, une erreur ColorBuffer/texture et un crash du processus d'instrumentation. Ce résultat ne constitue pas un échec fonctionnel des tests ORION, mais ne valide pas non plus le comportement instrumenté.
- Le workflow a été ajusté pour utiliser un profil Pixel 2 et le rendu logiciel `swiftshader` au lieu de `swiftshader_indirect`, afin de réduire le risque de crash graphique de l'émulateur.
- Run `48294664304` s'est terminé avec succès, mais a validé uniquement la suite Termux : les étapes Android ont été ignorées car le commit ne contenait pas de modification source Android.
- Décision : conserver la PR #14 en brouillon et ne pas fusionner dans `main` avant une exécution instrumentée réellement terminée avec succès.


## Reprise de la validation instrumentée API 35 — 2026-12-09

- Run `48298188234` : validation shell, suite pytest Termux, tests JVM Android et assemblage des APK debug + instrumentation **réussis**.
- L'émulateur API 35 a fini par démarrer, mais le processus d'instrumentation a ensuite crashé avant le lancement d'un seul test : **0 test exécuté (0/0)**. Le pipeline est donc en échec sur la phase instrumentée ; ce n'est ni une validation Android complète ni la preuve d'un défaut fonctionnel dans un test précis.
- Le rapport et les APK ont été archivés dans l'artefact `ORION-validation-506` (run `48298188234`). Le log disponible ne contient pas de logcat de l'appareil au moment du crash, ce qui empêche d'isoler la cause.
- Le workflow a été renforcé : profil Pixel 6, mémoire émulateur explicitement portée à 3072 MiB, rendu logiciel SwiftShader et collecte automatique de `adb devices`, `logcat`, processus Android et espace disque lorsque les tests instrumentés échouent.
- La suite Termux et les tests JVM restent verts ; les tests instrumentés API 35 et la validation sur Infinix restent **non vérifiés**. La PR #14 demeure en brouillon et aucun correctif non validé n'est fusionné dans `main`.


## Correctif de détection CI sur commit de fusion — 2026-12-09

- Après synchronisation de la branche de réparation avec `main` par un commit à deux parents, le run `48302114089` a détecté à tort `android=false` : `git diff-tree` sans option de fusion ne listait pas les chemins du commit de fusion.
- Le run `48302114089` n'a donc exécuté que les validations shell et Termux ; il ne compte pas comme validation JVM/Android.
- Le détecteur utilise désormais `git diff-tree -m` afin d'examiner les différences par rapport à chaque parent d'un commit de fusion. La prochaine exécution doit vérifier explicitement que les tâches Java/SDK/Gradle et les tests Android sont activés.
