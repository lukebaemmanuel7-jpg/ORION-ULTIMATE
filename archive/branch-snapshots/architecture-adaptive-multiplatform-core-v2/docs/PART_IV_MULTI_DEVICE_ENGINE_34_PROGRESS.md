# ORION — Point 34 : Multi-device Engine

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Portée : orchestration multi-appareils au-dessus des contrats de fédération existants.

## Objectif

Permettre à plusieurs installations ORION de coopérer sans serveur central obligatoire, tout en gardant chaque appareil autonome. Le téléphone, le PC et les environnements Termux restent des nœuds du même système ORION : le moteur n'introduit ni second CORE, ni mémoire parallèle, ni identité globale copiée.

## Implémentation ajoutée

Fichier : `orion-core/src/main/kotlin/com/orion/assistant/core/OrionMultiDeviceEngine.kt`

- Registre borné des appareils observés et états explicites DISCOVERED, PAIRED, OFFLINE et REVOKED.
- Découverte non privilégiée : voir un appareil ne l'ajoute jamais au magasin de confiance et ne permet aucun échange.
- Appairage reconnu uniquement si l'identité et l'empreinte exacte sont déjà approuvées dans `OrionPeerTrustStore`.
- Rotation/changement de clé : le nouvel identifiant de clé redevient DISCOVERED; l'ancienne approbation n'est pas héritée.
- Expiration de présence après 180 secondes par défaut, refus des observations hors ordre et conservation de l'état REVOKED.
- Révocation exigeant un indicateur d'approbation explicite et la réussite du magasin de confiance; l'état REVOKED reste terminal face à la simple redécouverte. Le retour à PAIRED passe par `confirmPaired()`, après réappairage explicite et vérification de la clé épinglée.
- Planification d'une délégation via `NodeFederationPlanner`; les profils de ressources distants doivent venir d'un adaptateur de télémétrie distinct. La décision distante reste REMOTE_PENDING_APPROVAL.
- Plan de synchronisation filtré par pair épinglé, consentement par domaine, consentement séparé aux suppressions et résolution causale des conflits existante.
- Lots déterministes : 64 éléments / 4 Mio par défaut, 1 Mio maximum par élément, 16 Mio maximum par plan et 4 096 éléments maximum.
- Les conflits concurrents sont bloqués pour arbitrage; les données identiques ou plus anciennes sont écartées selon les horloges vectorielles.
- Les tombstones sont refusés sans autorisation distincte de synchroniser les suppressions.

Tests ajoutés : `OrionMultiDeviceEngineTest.kt` couvre découverte sans confiance implicite, changement de clé, expiration, révocation, consentement, conflit, limites, ordre des lots et tombstones.

## Corrections issues de l'examen

1. Un appareil découvert avec une nouvelle clé ne peut pas hériter de l'approbation de l'ancienne clé.
2. Une observation plus ancienne ne peut pas écraser l'état et la date de dernière présence plus récents.
3. L'état REVOKED reste terminal dans le registre local; une simple découverte ne le réactive pas. Le réappairage doit repasser par une confirmation explicite.
4. Une entrée de suppression/tombstone ne peut pas passer dans un lot sans double consentement (`includeDeletes` + `allowDeletes`).
5. Les profils matériels distants ne sont jamais déduits des annonces de découverte; ils doivent être fournis séparément par un adaptateur.
6. Aucun plan n'exécute du code distant, n'ouvre de socket ou ne transfère de contenu.

## Limites non masquées

- Le moteur est un orchestrateur et un planificateur, pas un transport réseau.
- Découverte LAN/Bluetooth/Wi-Fi Direct, négociation de canal, échange de clés de session, chiffrement en transit, confirmation bilatérale du canal et reprise après reconnexion restent à implémenter.
- Un contrat CORE de journal/outbox a été ajouté (`OrionSyncJournal.kt`) : états PENDING/IN_FLIGHT/ACKNOWLEDGED/FAILED, idempotence par identifiant + pair + lot + empreinte, accusé de réception lié au pair et au digest, reprises bornées, capacité limitée et restauration fail-closed.
- Ajout de `FileOrionSyncJournalStore.kt` : adaptateur JVM/Android compatible fondé sur un snapshot binaire versionné, SHA-256, limites strictes, fichier temporaire synchronisé, remplacement atomique obligatoire et restauration fail-closed. Il persiste les métadonnées de l'outbox, jamais les charges utiles.
- Ajout de `FileOrionSyncJournalStoreTest.kt` : reprise après recréation, transitions persistées, idempotence, corruption du checksum et refus d'un lien symbolique. Tests ajoutés mais non exécutés.
- Ajout de `AndroidEncryptedOrionSyncJournalStore.kt` : SQLite dans `filesDir/data/sync`, AES-GCM via Android Keystore, identifiant et version de clé comme seules colonnes non chiffrées, transactions SQLite, WAL, `synchronous=FULL`, `secure_delete`, bornes et refus des liens symboliques. Les clés privées ne quittent pas Android Keystore.
- Ajout de `AndroidEncryptedOrionSyncJournalStoreTest.kt` : restauration après recréation, retrait, contrôle de l'absence d'identifiants/digests en clair et rejet d'un ciphertext altéré. Tests instrumentés ajoutés mais non exécutés.
- Ajout de `termux-runtime/orion_sync_journal.py` : adaptateur SQLite durable, transactions `BEGIN IMMEDIATE`, WAL, `synchronous=FULL`, `secure_delete`, bornes, validation stricte et refus des chemins symboliques. Le chiffrement est obligatoire et injecté par un fournisseur AEAD; aucun chiffrement logiciel improvisé ni stockage en clair de secours n'est autorisé.
- Ajout de `termux-runtime/tests/test_orion_sync_journal.py` : persistance après réouverture, absence de métadonnées privées en clair avec un codec de test, corruption, capacité et exigence d'un fournisseur de chiffrement. Le codec de test n'est pas cryptographique et ne doit jamais être utilisé en production.
- Ajout de `termux-runtime/orion_sync_aead.py` : adaptateur AES-256-GCM standard via la bibliothèque `cryptography`, nonce aléatoire de 96 bits, tag authentifié, AAD liée à l'identifiant du lot, version de clé et résolution des anciennes clés pour permettre la rotation. Aucun secret n'est généré ou stocké par ce module : la garde des clés reste fournie par l'hôte.
- Ajout de `termux-runtime/requirements-sync.txt` pour déclarer la dépendance cryptographique, et de `test_orion_sync_aead.py` : aller-retour, nonce distinct, altération, AAD incorrecte, rotation de clé et intégration réelle au magasin SQLite. Tests ajoutés mais non exécutés.
- Ajout de `open_encrypted_sync_journal(...)` pour composer le magasin SQLite et AES-GCM sans source de clé par défaut; le résolveur protégé reste obligatoirement fourni par l'hôte. Un test couvre cette composition.
- Mise à jour de `.github/workflows/orion-termux-python.yml` pour installer explicitement `requirements-sync.txt` avant compilation et tests; sans cette étape, le nouveau module AES-GCM aurait échoué à l'import sur un runner propre.
- Correction de validation Termux : les types d'identifiants d'éléments sont maintenant contrôlés avant le test d'unicité, afin qu'une entrée contenant une valeur non hachable soit rejetée proprement plutôt que de faire lever une exception inattendue.
- Correction des tests Android : les tests ouvrent désormais le chemin réel `filesDir/data/sync/orion-sync-journal.db` (et non `getDatabasePath`, qui désigne un autre répertoire) ; le scénario de corruption supprime sa ligne altérée dans un bloc `finally` afin de ne pas contaminer les autres tests instrumentés.
- Correction de cohérence du stockage fichier : `FileOrionSyncJournalStore` accepte maintenant jusqu'à `MAX_ITEMS_HARD_LIMIT` lorsque le `OrionSyncJournal` est explicitement configuré au-delà de la limite par défaut de 64. Un test de régression à 65 éléments a été ajouté.
- Renforcement du stockage fichier JVM : le chemin racine sélectionné est contrôlé avant canonicalisation afin de refuser une racine redirigée par lien symbolique.
- Limites restantes : l'adaptateur Termux SQLite et son chiffreur AES-256-GCM sont ajoutés mais ne sont pas encore raccordés au runtime/fédération. Aucun résolveur de clés de production/gestionnaire de clés Termux protégé n'est livré; le chiffreur attend une clé 256 bits provenant d'un fournisseur protégé externe. Le codec factice demeure limité aux tests du magasin. Aucun verrouillage interprocessus explicite du stockage fichier JVM. Le checksum du fichier JVM détecte la corruption accidentelle mais ne fournit pas d'authenticité contre une modification malveillante.
- Aucun curseur de domaine ni fusion métier n'est encore implémenté.
- Les profils de ressources distants ne sont pas encore collectés par un adaptateur Android/Termux/desktop.
- L'exécution distante de tâches reste indisponible; le planificateur ne fait que proposer une cible en attente d'approbation.
- Les interfaces Android et Termux ne sont pas encore raccordées à ce moteur.
- Aucune synchronisation réelle n'a été déclenchée.

## Validation

| Contrôle | Statut |
|---|---|
| Source Kotlin ajoutée | IMPLEMENTED IN SOURCE |
| Tests ciblés multi-device + journal + stockage fichier + Android ajoutés | ADDED / NOT RUN |
| Persistance durable fichier CORE/JVM | IMPLEMENTED IN SOURCE / TESTS NOT RUN |
| Persistance Android SQLite + AES-GCM/Keystore | IMPLEMENTED IN SOURCE / INSTRUMENTED TESTS NOT RUN |
| Outbox raccordée au transport | NOT IMPLEMENTED |
| Compilation Kotlin/JVM | NOT RUN — runner GitHub Actions précédemment bloqué par quota |
| Tests Gradle/JUnit | NOT RUN |
| Compilation Android/NDK | NOT TESTED |
| Parité Termux/Python | NOT IMPLEMENTED pour ce nouvel orchestrateur |
| Transport réseau / synchronisation réelle | NOT IMPLEMENTED |
| Windows/Linux/Android réels | NOT TESTED |
| Infinix X6725 / Android 15 | NOT TESTED |

Le point 34 est donc implémenté au niveau orchestration/politiques dans le CORE partagé. Il ne doit pas être présenté comme une coopération multi-appareils opérationnelle tant que transport, journal de synchronisation, adaptateurs et tests réels ne sont pas passés.


### Gestion de clés Termux déverrouillée par phrase secrète — 30/11/2026

- Ajout de `termux-runtime/orion_termux_keyring.py` : trousseau versionné avec sels aléatoires, dérivation Scrypt (N=2^14, r=8, p=1), clés AES-256 et vérificateurs HMAC-SHA256 par version.
- La phrase secrète est fournie par l'hôte à l'ouverture, jamais écrite sur disque. Les clés dérivées sont conservées uniquement en mémoire pendant la session et écrasées best-effort par `lock()`.
- Métadonnées atomiques, permissions fichier 0600 / dossier 0700, validation stricte du schéma, des versions, des sels, refus des liens symboliques et refus d'une phrase incorrecte.
- Rotation : nouvelle version et nouveau sel; les anciennes clés restent résolubles pour relire les lignes SQLite historiques. La migration/réécriture des lignes vers la nouvelle version est distincte et reste à raccorder.
- `open_passphrase_protected_sync_journal(...)` compose ce trousseau avec SQLite + AES-256-GCM; l'appelant reçoit explicitement le trousseau et doit appeler `lock()` à la fin de la session.
- Tests ajoutés : initialisation, verrouillage/déverrouillage, phrase incorrecte, rotation, absence de secret en clair, permissions, liens symboliques et composition SQLite.

**Limites de sécurité importantes :**
- Ce mécanisme est une protection logicielle par phrase secrète et KDF; ce n'est PAS Android Keystore, StrongBox, un élément matériel sécurisé, ni une protection contre un processus Termux déjà compromis pendant que le trousseau est déverrouillé.
- La qualité de la phrase secrète dépend de l'utilisateur. L'hôte doit la demander de manière interactive et ne pas la placer dans les arguments shell, variables persistantes, logs ou fichiers.
- L'effacement mémoire Python est best-effort : copies internes, garbage collector et bibliothèques natives peuvent conserver temporairement des fragments.
- Aucune interface Android Keystore↔Termux ne transfère de clé privée ou AES brute; aucune clé n'est exportée depuis Android Keystore.
- L'adaptateur n'est pas encore appelé par le runtime ORION/CLI, ni par un écran de déverrouillage. La synchronisation réseau, le transport, l'appairage réel et les ACK restent non opérationnels.

**État : SOURCE ADDED / TESTS ADDED / NOT RUN.** Compilation Python et tests complets toujours bloqués par l'absence d'exécution confirmée. La fédération reste **NOT OPERATIONAL**.


### Raccordement au runtime et à la CLI Termux — 30/11/2026

- `OrionTermuxRuntime` expose désormais le cycle du journal local : `unlock_sync_journal`, `rotate_sync_key`, `lock_sync_journal`; fermeture du runtime = fermeture SQLite puis verrouillage best-effort du trousseau.
- Le déverrouillage vérifie/déchiffre toutes les lignes existantes avant de rendre le magasin disponible. Le statut indique seulement locked/unlocked et le nombre d'entrées; une erreur de déchiffrement ne fait pas tomber le statut global.
- La CLI interactive ajoute `/sync init`, `/sync unlock`, `/sync rotate`, `/sync lock`. La phrase secrète est saisie via `getpass`, jamais passée en argument de commande ni affichée.
- Initialisation et déverrouillage restent des actions explicites. Aucun daemon, micro actif, transfert ou appairage n'est lancé par ces commandes.
- Tests runtime ajoutés pour initialisation, rotation, verrouillage, statut et phrase incorrecte.

**Limite restante :** le journal est désormais accessible depuis le runtime Termux, mais aucune couche métier ne crée encore des lots à partir des souvenirs/documents, aucun transport n'envoie ces lots et aucun ACK distant ne les retire. La synchronisation reste **NON OPÉRATIONNELLE**.


### Préparation de lots de synchronisation depuis la mémoire Termux — 30/11/2026

- Ajout de `orion_sync_batch.py` : préparation déterministe de lots à partir du dépôt mémoire portable, encodage des enregistrements ORION-MEMORY et empreinte SHA-256 du lot.
- Les seuls domaines exportables dans ce premier adaptateur sont KNOWLEDGE, DOCUMENT et TASK. PERSONAL, CONVERSATION et SYSTEM sont exclus par conception.
- La création exige un pair déjà approuvé avec son empreinte de clé exacte, un identifiant local distinct, des domaines explicitement approuvés et un consentement daté non expiré (durée maximale imposée par `sync_permitted`).
- Limites strictes : 64 enregistrements / 4 Mio par lot. Les doublons déjà présents dans un lot non acquitté pour le même pair sont refusés.
- Le journal ne conserve que les métadonnées chiffrées et les IDs; le payload est reconstruit depuis la mémoire puis son empreinte est vérifiée. Si un élément a changé ou disparu, l'export est refusé.
- `OrionTermuxRuntime.prepare_sync_batch` et `reconstruct_sync_payload` exposent ces fonctions; tests ajoutés pour consentement, confiance, exclusion des domaines privés, reconstruction et déduplication.

**Limite :** aucun transport réseau, chiffrement de transport, accusé de réception authentifié ou application côté pair n'est encore branché. Le payload reconstruit est en mémoire en clair pour l'adaptateur futur; ne pas l'envoyer sur un transport non authentifié. La synchronisation n'est toujours pas opérationnelle.


### Protocole de message signé et anti-rejeu — 30/11/2026

- Ajout de `orion_sync_protocol.py`, un codec réseau indépendant du transport.
- Chaque message lie l'identité de l'émetteur, l'empreinte exacte de sa clé publique, le destinataire, un identifiant de session, un numéro de séquence, le SHA-256 du payload et une signature de 64 octets.
- Vérification stricte du schéma JSON, rejet des clés dupliquées et des messages non canoniques, contrôle de taille, empreinte de payload, confiance du pair et fenêtre anti-rejeu.
- Le contenu ORION-MEMORY embarqué est décodé et contrôlé avant acceptation; seuls KNOWLEDGE, DOCUMENT et TASK sont acceptés. PERSONAL, CONVERSATION et SYSTEM sont rejetés.
- Les fonctions de signature/vérification sont injectées. Les tests utilisent un double déterministe non cryptographique : ils ne prouvent pas l'interopérabilité Ed25519/Keystore.
- Le runtime expose la construction et la vérification des enveloppes signées.

**Limites :** pas de socket, TLS, échange de session, implémentation Ed25519 de production, transfert effectif, accusé de réception signé, ni application distante des enregistrements. La réception vérifiée retourne le payload mais ne l'importe pas dans la mémoire. Le transport réel reste à développer.


### Accusés signés et cycle de vie durable des lots — 30/11/2026

- Ajout d'accusés ORION-SYNC-ACK signés : ils lient l'identité et l'empreinte de clé du pair, le destinataire, la session, la séquence, l'identifiant du lot et son digest.
- Vérification de l'accusé avec confiance sur la clé exacte, signature injectée, contrôle du digest du lot et garde anti-rejeu avant toute transition vers ACKNOWLEDGED.
- Ajout de transitions SQLite atomiques sous `BEGIN IMMEDIATE` : PENDING → IN_FLIGHT → ACKNOWLEDGED ou FAILED; FAILED → IN_FLIGHT uniquement après le délai de reprise.
- Le nombre de tentatives est borné à 32; le délai de reprise exponentiel est plafonné à une heure. Un lot acquitté n'est pas réexpédiable.
- Le runtime expose l'entrée en vol, l'échec et l'acceptation d'un ACK authentifié. Les tests couvrent transition, temporisation, signature et anti-rejeu.

**Limites :** la signature de production reste à fournir par un adaptateur Ed25519/Keystore réel; les tests emploient un double déterministe. Il n'existe toujours aucun transport socket/TLS, découverte, négociation de session ni application distante. Un ACK peut être validé seulement si un autre composant remet le message signé. **Transfert de bout en bout : NON OPÉRATIONNEL.**


### Application distante avec approbation explicite et contrôle des conflits — 30/11/2026

- Ajout de `orion_sync_apply.py` et d'un raccordement au runtime Termux.
- L'import exige un objet message déjà vérifié par le protocole de signature et une approbation explicite de l'utilisateur.
- Les enregistrements ORION-MEMORY sont décodés et revalidés; seuls KNOWLEDGE, DOCUMENT et TASK sont admissibles.
- Les doublons strictement identiques sont ignorés. Tout conflit d'identifiant/contenu provoque le rejet du lot avant écriture; aucun écrasement automatique et aucun tombstone/suppression distante.
- Les écritures nouvelles sont appliquées individuellement. En cas d'erreur I/O en cours de lot, le résultat signale PARTIAL_FAILURE : il n'existe pas encore de transaction multi-fichiers globale ni de rollback atomique.
- Tests ajoutés pour l'approbation, l'import et l'idempotence.

**Limite :** l'application est prête à être appelée après vérification cryptographique, mais aucun serveur réseau ne remet encore les messages. Les signatures réelles et l'import Android restent à intégrer.

### Point 34 — adaptateur cryptographique Ed25519 Termux (30/11/2026)
- Ajout de `termux-runtime/orion_sync_ed25519.py` : signatures Ed25519 réelles via la dépendance `cryptography`, vérification stricte des signatures et rejet fermé des clés publiques malformées.
- Le constructeur du signataire effectue un challenge de preuve de possession : la clé privée injectée doit correspondre exactement à la clé publique de l'identité fédérée et à son empreinte épinglée.
- L'adaptateur est compatible avec les callbacks du protocole de synchronisation et de l'appairage; aucun changement du format wire n'est requis.
- Sécurité/custody : aucune génération, dérivation, sauvegarde ou protection de clé privée n'est réalisée ici. Le callback doit provenir d'un fournisseur de clés réellement protégé. Une clé privée chargée en mémoire via `cryptography` reste une clé logicielle et n'est pas présentée comme équivalente à Android Keystore.
- Tests Ed25519 réels ajoutés (signature/vérification, altération, clé privée non correspondante, entrée malformée, limites de taille) : **ADDED / NOT RUN**.
- Aucun socket, TLS, échange de session, coffre matériel Termux, pont Android Keystore ni transfert réseau n'est encore raccordé. Validation Android/Termux/Infinix : **NOT TESTED**.

### Point 34 — transport HTTPS/mTLS Termux (30/11/2026)
- Ajout de `termux-runtime/orion_sync_transport.py` : client HTTPS et endpoint serveur HTTPS avec TLS mutuel (certificat client exigé côté serveur, validation du certificat et du nom côté client, TLS 1.2 minimum).
- Limites HTTP strictes : quatre connexions simultanées au maximum, délai de lecture de 10 secondes, Content-Length unique obligatoire, route unique `POST /v1/sync`, Content-Length obligatoire, transfert chunked refusé, type MIME imposé, taille wire limitée à 6 Mio, réponse limitée à 16 Kio, redirections refusées côté client, délais bornés, aucune donnée de requête journalisée.
- L'écoute reste liée à une adresse loopback par défaut; une adresse LAN nécessite `allow_lan=True` explicitement. Le serveur n'est jamais démarré automatiquement.
- Le callback de réception est une frontière de sécurité : il doit vérifier l'enveloppe Ed25519 ORION, le pair épinglé, la session et le rejeu, puis placer le lot en attente d'approbation. Le transport n'importe aucune mémoire et n'accepte pas automatiquement les lots.
- Façade Termux : `create_sync_https_server` et `send_sync_wire_https`, sans démarrage implicite.
- Tests de politique TLS, liaison LAN, URL, chemins et limites ajoutés : **ADDED / NOT RUN**.
- Certificats, CA, gestion de clés client/serveur, callback de réception complet, endpoints de staging/approbation, ACK applicatif, Android Keystore, tests réels sur deux appareils et validation Infinix : **REMAINING / NOT TESTED**.


### Réception signée et boîte d'approbation chiffrée — 30/11/2026

- Ajout de `termux-runtime/orion_sync_inbox.py`.
- `OrionSyncReceiver` vérifie l'enveloppe ORION-SYNC-WIRE avant de l'accepter : identité du pair attendu issue du registre local épinglé, clé exacte approuvée, signature, destinataire local, empreinte du payload, schéma et séquence anti-rejeu.
- Le pair attendu est fourni par l'appelant à partir du registre de confiance local. Le récepteur ne choisit jamais de faire confiance à l'identité annoncée dans un paquet non fiable.
- Après vérification, le message signé brut est conservé dans une boîte SQLite distincte de l'outbox. Le contenu est chiffré par AEAD injecté avec AAD liée à l'identifiant SHA-256; seuls les champs d'index (ID, appareil, empreinte de clé, date, version de clé et état) restent en clair.
- Transactions `BEGIN IMMEDIATE`, WAL, `synchronous=FULL`, `secure_delete`, permissions de fichier best-effort 0600, déduplication idempotente et capacité bornée (256 par défaut).
- Consultation explicite via `list_pending()`. Une entrée ne peut passer à APPLIED qu'avec `explicitly_approved=True`; le magasin n'importe lui-même aucune donnée mémoire.
- Tests ajoutés pour persistance/réouverture, absence du wire en clair dans le fichier DB principal, déduplication, capacité, transition d'approbation et altération du ciphertext.

**Limites à traiter avant mise en production :**
- Le test AEAD est un codec factice non cryptographique. La production doit injecter le chiffreur AES-GCM et le trousseau protégé existants; aucune clé par défaut ni fallback en clair n'est fourni.
- Le raccordement au serveur HTTPS/mTLS et au registre de pairs reste à faire dans le handler concret : il doit résoudre l'identité par le magasin local, appeler `OrionSyncReceiver.receive()`, puis ne répondre positivement qu'après persistance durable.
- L'écran de revue, le flux d'approbation qui re-vérifie le wire persistant avant import, et l'appel à `apply_verified_sync_message()` ne sont pas encore raccordés. Ne pas marquer APPLIED avant la réussite réelle de l'import.
- Le `ReplayGuard` actuel est en mémoire. Sa persistance atomique avec la mise en boîte est requise pour résister aux redémarrages; si la mise en boîte échoue après validation, la séquence peut être consommée et le renvoi devra utiliser une nouvelle séquence.
- La mise à jour d'état APPLIED doit être effectuée par le futur orchestrateur seulement après confirmation de l'import. Une panne au milieu de l'import peut encore produire un résultat partiel.
- Tests ajoutés mais non exécutés; compilation, exécution sur Termux et test multi-appareils non validés.

**État : SOURCE ADDED / TESTS ADDED / NOT RUN. Réception réelle et synchronisation multi-appareils : NOT OPERATIONAL.**


### Point 34 — orchestration d'approbation et d'import Termux — 30/11/2026

- La façade OrionTermuxRuntime.approve_pending_sync_and_apply() relie maintenant la boîte chiffrée à l'import mémoire.
- L'action exige explicitly_approved=True, l'identité du pair attendu, le vérificateur de signature et l'identifiant local du destinataire.
- Avant import, le runtime retrouve le wire chiffré en attente, compare exactement l'identifiant appareil/empreinte de clé à l'identité épinglée fournie, puis revalide le schéma, le destinataire, le hash du payload, la confiance locale et la signature.
- L'import réutilise le chemin existant : domaines autorisés uniquement, aucun écrasement, aucun tombstone, conflit intégralement renvoyé pour revue. L'entrée n'est marquée APPLIED qu'après un résultat APPLIED; les conflits et échecs partiels restent en attente.
- Le flux n'émet aucun ACK réseau et n'exécute aucune action distante.

**Limites de sécurité restantes :**
- La revalidation d'approbation utilise un ReplayGuard neuf pour ne pas rejeter la séquence déjà consommée à la réception. La déduplication du wire exact est persistée par le hash de l'inbox, mais le journal anti-rejeu par session/séquence n'est pas encore durable : un stockage atomique des séquences avec la mise en boîte reste nécessaire.
- Le handler HTTPS concret (résolution de l'identité annoncée à partir du registre épinglé, réception, staging durable et réponse positive après commit) n'est pas encore raccordé.
- La gestion d'une panne au milieu de l'import peut encore laisser un import partiel; l'entrée reste alors en attente et une nouvelle tentative est idempotente pour les éléments déjà importés.
- Tests et exécution Termux : NOT RUN. Validation sur Infinix et transfert réel entre deux appareils : NOT TESTED.

**État : APPROVAL ORCHESTRATION ADDED / AUTOMATIC NETWORK RECEIVER NOT CONNECTED / END-TO-END SYNC NOT OPERATIONAL.**
