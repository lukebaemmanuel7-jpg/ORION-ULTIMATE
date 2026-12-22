# ORION — état de sécurité de la synchronisation fédérée (2026-12-08)

## État de la branche au moment de cette note

Branche : `convergence/orion-unified-20261208`.

Le socle déjà présent comprend :
- identités d'appareil v2 avec clés distinctes de signature P-256 et d'accord ECDH ;
- clés privées Android conservées dans Android Keystore ;
- clés privées Termux chiffrées par un fournisseur logiciel local, sans garantie matérielle ;
- invitations de pairage signées et à durée limitée, avec approbation explicite ;
- registre de confiance et permissions par domaine ;
- dérivation directionnelle HKDF, enveloppes AES-GCM, compteurs anti-rejeu persistants ;
- réception chiffrée, boîte d'attente durable et accusés de réception signés/chiffrés.

La présence de ces composants ne démontre pas encore un échange bidirectionnel complet sur deux appareils réels.

## Durée des autorisations Android

Le registre Android épinglait auparavant un pair avec une expiration très lointaine et réutilisait cette même expiration pour contrôler ses permissions de synchronisation. Un consentement de synchronisation pouvait donc rester valable indéfiniment.

Correction :
- `grantSyncAccess` accepte maintenant une durée explicite ;
- durée par défaut : 90 jours ;
- durée minimale : 60 secondes ;
- durée maximale : 365 jours ;
- l'expiration effective du pair est ramenée à la plus proche de l'expiration existante et de la nouvelle échéance ;
- une nouvelle approbation explicite est nécessaire pour renouveler les droits ;
- les appels existants restent compatibles grâce à la valeur par défaut.

Cette correction utilise le champ d'expiration déjà sérialisé dans le registre chiffré ; elle ne change donc pas le format de stockage.

## Limites restantes

- L'identité Termux reste protégée par des clés logicielles, non hardware-backed.
- Les fournisseurs de clés d'intégrité et d'approbation administrateur doivent être raccordés à des secrets de production sur chaque hôte.
- Le transport HTTPS/mTLS doit être configuré et exploité par l'application ; la construction d'un serveur ne prouve pas son démarrage ni son accessibilité.
- Le parcours d'envoi Android vers Termux et les accusés de réception doivent être reliés à un orchestrateur Android durable.
- Les domaines PERSONAL, CONVERSATION et SYSTEM restent exclus des permissions de synchronisation actuelles.
- Les tests instrumentés Android, tests Python, compilation et scénarios bout en bout doivent être exécutés avant toute validation.

## Commits de cette correction

- `7284f57` — expiration bornée des droits de synchronisation Android.
- `138adea` — exposition de la durée dans le service d'identité.
- `58b536a` — test instrumenté de l'expiration finie.

Aucun test n'est déclaré exécuté dans cette note.


## Journal Android durable — intégration complémentaire

Un adaptateur Android du journal CORE a été ajouté :

- `android-app/app/src/main/java/com/orion/assistant/core/AndroidKeystoreSyncJournalStore.kt`
- implémente `OrionSyncJournalStore` ;
- stocke uniquement les métadonnées de lots (identifiants, empreintes, éléments, état et tentatives), jamais les charges utiles mémoire ;
- chiffre le snapshot par AES-256-GCM avec une clé Android Keystore ;
- utilise `AtomicFile` et synchronise le flux avant validation ;
- authentifie l'enveloppe avec un identifiant de format comme AAD ;
- refuse un journal absent si la clé existe déjà, afin de ne pas repartir silencieusement d'une file vide ;
- valide strictement les champs et les tailles au chargement ;
- sérialise les accès entre instances du store dans le même processus.

Le service `AndroidOrionFederationIdentityService` expose maintenant `syncJournal()`, qui construit le journal CORE avec cet adaptateur chiffré.

Un test instrumenté a été ajouté dans
`android-app/app/src/androidTest/java/com/orion/assistant/AndroidKeystoreSyncJournalStoreTest.kt`.
Il vérifie la persistance entre instances, l'absence d'identifiants et d'empreintes en clair dans le fichier, la restauration d'un état IN_FLIGHT, l'accusé exact et le retrait après ACK.

### Limites

- Le journal CORE et son stockage Android sont raccordés au service d'identité, mais l'interface utilisateur et le worker Android de livraison ne consomment pas encore cette file.
- Le store est chiffré au repos ; il ne stocke pas les charges utiles. Celles-ci doivent rester dans le stockage mémoire chiffré existant et être reconstruites/vérifiées à partir du digest au moment de l'envoi.
- La synchronisation entre processus distincts n'est pas garantie par le verrou JVM ; l'application doit avoir un seul propriétaire du journal ou ajouter un verrou interprocessus.
- Le test instrumenté est ajouté mais non exécuté. Aucun build Android n'a été lancé.


## Reprise après perte d'un ACK — anti-rejeu idempotent

Un défaut de continuité a été identifié dans le protocole de réception : le récepteur validait puis enregistrait le numéro de séquence avant l'archivage durable. Si l'ACK était perdu après l'archivage, une retransmission strictement identique était rejetée comme rejeu ; l'émetteur ne pouvait donc pas distinguer un ACK perdu d'un lot non reçu.

Correction intégrée dans le runtime Termux :

- orion_sync_replay.py ajoute une table replay_messages qui conserve l'empreinte SHA-256 du message authentifié pour chaque séquence récente.
- accept_authenticated(session, sequence, fingerprint) autorise une nouvelle séquence dans la fenêtre bornée, puis autorise uniquement la retransmission exacte d'un message déjà accepté.
- Une charge différente réutilisant le même numéro de séquence est toujours rejetée.
- L'historique de fingerprints est borné par la fenêtre anti-rejeu ; les anciennes séquences hors fenêtre restent refusées.
- PeerScopedReplayGuard conserve ce comportement tout en séparant les espaces de séquences par pair.
- Le protocole signé applique cette voie après validation de l'identité épinglée, de la signature et de l'empreinte de charge. Les garde-fous plus simples restent compatibles, avec leur comportement strict précédent.
- OrionSyncReceiveGate accepte maintenant les adaptateurs anti-rejeu compatibles par contrat, y compris le garde SQLite persistant.
- La boîte d'approbation SQLite existante déduplique déjà les retransmissions par identité de pair, identifiant de lot et digest ; elle ne réimporte pas automatiquement les données.

Tests ajoutés, non exécutés :
- retransmission exacte acceptée après réouverture du registre ;
- même séquence avec une autre empreinte rejetée ;
- séparation par pair ;
- parcours du récepteur avec garde persistant et reproduction de l'ACK après retransmission ;
- message signé différent réutilisant la même séquence rejeté.

### Limites précises

- La callback de staging du récepteur doit rester idempotente et reproduire un ACK signé lié au même lot ; le protocole ne fabrique pas lui-même l'ACK.
- Les fingerprints ne sont conservés que dans une fenêtre bornée ; une retransmission très ancienne est rejetée, ce qui est volontaire.
- Les changements ne prouvent pas encore l'échange Android ↔ Termux : aucun worker Android, endpoint client Android, test réseau réel, build ni test bout-en-bout n'a été exécuté.


## Audit complémentaire — transport HTTPS sortant et frontière Android

### Défaut corrigé

L'audit du client sortant termux-runtime/orion_sync_transport.py a révélé que OrionSyncHttpsClient.post_wire() instancie HTTPSHandler(context=ssl_context) sans importer HTTPSHandler. Toute tentative d'envoi ayant passé les validations URL/TLS aurait donc échoué avec NameError avant même l'ouverture réseau.

Correction :
- import explicite de HTTPSHandler depuis urllib.request ;
- test de régression qui injecte un opener simulé, vérifie que le handler HTTPS est construit et distingue une panne réseau attendue de cette erreur d'import.

Le test est ajouté, mais n'a pas été exécuté.

### Lacune Android confirmée

L'inspection du dépôt confirme que le côté Android possède :
- le journal durable chiffré ;
- le service d'identité et de signature ;
- le dérivateur ECDH et la planification des clés ;
- le chiffreur AES-GCM ;
- le magasin anti-rejeu Android Keystore.

En revanche, les éléments suivants ne sont pas présents dans les sources Android inspectées :
- codec Kotlin canonique ORION-SYNC-WIRE / ORION-SYNC-ACK compatible octet pour octet avec termux-runtime/orion_sync_protocol.py ;
- adaptateur Android de transport HTTPS/mTLS vers /v1/sync ;
- worker durable qui relit les payloads depuis la mémoire chiffrée, valide les digests, signe/chiffre, transmet, vérifie l'ACK et met à jour le journal ;
- planification WorkManager (aucune dépendance WorkManager n'est déclarée dans android-app/app/build.gradle.kts).

Il serait dangereux de raccorder le journal à un simple POST : l'ACK doit être vérifié cryptographiquement, être lié au pair, à la session, à la séquence, à l'identifiant du lot et à son digest, avant de retirer l'entrée de l'outbox.

### Ordre d'implémentation retenu

1. Formaliser le codec commun des messages et ACK, avec vecteurs canoniques partagés Kotlin-Python.
2. Tester signature, identité épinglée, digest, destinataire, séquence et retransmission.
3. Ajouter un port CORE de transport et un adaptateur Android HTTPS avec validation TLS stricte et refus des redirections.
4. Ajouter un orchestrateur idempotent autour du journal, avec reprise des états PENDING/IN_FLIGHT et ACK authentifié.
5. Ajouter WorkManager seulement après définition du contrat de travail et des règles de contraintes réseau.
6. Tester d'abord en JVM/Python et sur un environnement Android de développement ; l'Infinix reste réservé à la phase de validation finale.

Aucune synchronisation Android-Termux de bout en bout n'est revendiquée à ce stade.

## Contrat de signature v2 — clarification interopérabilité

Une vérification croisée des adaptateurs de clés a permis de lever une ambiguïté documentaire importante avant d'écrire le codec Android :

- Android Keystore crée des clés de signature ECDSA P-256 distinctes des clés ECDH.
- Termux crée également des clés ECDSA P-256 distinctes, avec stockage logiciel chiffré.
- Les deux côtés exposent la clé publique au format X.509 SubjectPublicKeyInfo ; l'identifiant de clé est le SHA-256 de ces octets.
- Les deux fournisseurs signent avec SHA256withECDSA / ECDSA(SHA-256), puis convertissent la signature ASN.1 DER en représentation fixe de 64 octets r||s.
- La représentation canonique impose s dans la moitié basse de l'ordre de la courbe P-256. Le vérificateur Android reconvertit cette représentation en DER avant vérification.
- Les identités v2 annoncent P-256 ; l'ancien commentaire Termux qui parlait d'un vérificateur Ed25519 était périmé. Les descriptions ont été corrigées dans orion_federation.py et orion_sync_transport.py.

Cette convergence d'algorithme et de représentation est une condition nécessaire, mais pas encore une preuve de codec wire commun. Il reste à écrire les encodeurs/décodeurs Kotlin des objets JSON canoniques ORION-SYNC-WIRE et ORION-SYNC-ACK, à garantir le même ordre/échappement JSON et à produire des vecteurs signés communs. Le protocole Python utilise JSON UTF-8, clés triées, séparateurs compacts, base64 standard, empreinte SHA-256 hexadécimale, version 1 et signatures de 64 octets.

### Petites corrections de cohérence

- Le test HTTPS importe maintenant explicitement Mock depuis unittest.mock, au lieu de dépendre de l'exposition implicite de unittest.mock.
- Les corrections sont intégrées sur la branche de convergence uniquement ; elles ne changent pas le protocole wire ni les formats persistés.

### Validation

Les modifications sont statiques à ce stade. Aucun test Python n'a été exécuté, aucune compilation Kotlin/Android n'a été lancée, et aucun échange Android–Termux n'a été effectué.
## Compatibilité des identifiants de session — divergence corrigée

Une comparaison directe des validateurs a révélé une divergence réelle entre le protocole wire Python et le garde anti-rejeu Kotlin en mémoire :

- Le protocole Python accepte les identifiants de session `[A-Za-z0-9-]{16,64}`.
- Le garde SQLite Termux et le garde durable Android acceptaient déjà ce même alphabet.
- Le garde Kotlin en mémoire `OrionReplayGuard` n'acceptait que les minuscules hexadécimales et le tiret (`[a-f0-9-]{16,64}`).

Conséquence : un message wire valide avec une session comportant des majuscules pouvait être refusé par le garde Kotlin non durable, même si les deux extrémités respectaient le contrat wire.

Correction : le validateur de `OrionReplayGuard` utilise maintenant `[A-Za-z0-9-]{16,64}`, aligné sur Python et le garde durable. Un test de régression couvre un identifiant mixte `Session-ABCDEF0123` et le rejet de son doublon.

Fichiers modifiés :
- `orion-core/src/main/kotlin/com/orion/assistant/core/OrionFederationProtocol.kt`
- `orion-core/src/test/kotlin/com/orion/assistant/core/FederationProtocolTest.kt`

Le test est ajouté mais non exécuté. Cette correction améliore la cohérence du contrat de session ; elle ne constitue pas encore le codec JSON wire Android.
## Allowlist des domaines synchronisables — alignement CORE/Termux

Un audit du contrat de lot a mis au jour une divergence de politique plus importante que le simple nommage : Termux v1 n'autorise que KNOWLEDGE, DOCUMENT et TASK, alors que le CORE Kotlin permettait à sa politique de consentement d'accepter MEMORY, CONVERSATIONS et SETTINGS.

Correction dans OrionFederationProtocol.kt :
- OrionSyncDomain expose maintenant un wireDomain explicite correspondant exactement aux noms du protocole Termux : KNOWLEDGE, DOCUMENT, TASK.
- MEMORY, CONVERSATIONS et SETTINGS n'ont aucun nom wire et sont exclus du protocole v1.
- OrionSyncPolicy.validate exige désormais que chaque domaine demandé soit synchronisable dans le contrat wire avant de vérifier le consentement utilisateur.
- Les tests existants de politique utilisent KNOWLEDGE pour le scénario autorisé et vérifient le refus de CONVERSATIONS.
- Un test de contrat vérifie les trois correspondances de noms et l'exclusion des domaines privés.

Cette règle est volontairement restrictive : elle évite qu'un client Android envoie des données que le récepteur Termux v1 ne devrait pas accepter. L'ouverture de nouveaux domaines nécessitera une nouvelle version explicite du protocole et des contrôles de consentement dédiés.

Fichiers modifiés :
- `orion-core/src/main/kotlin/com/orion/assistant/core/OrionFederationProtocol.kt`
- `orion-core/src/test/kotlin/com/orion/assistant/core/FederationProtocolTest.kt`

Validation : changements intégrés sur la branche de convergence, mais tests Kotlin non exécutés et aucune compilation Gradle lancée.
## Canonicalisation stricte des lots et enveloppes wire v1

Un audit du décodeur Termux a identifié trois tolérances qui pouvaient produire des représentations différentes d'un même message :
- `bool` est un sous-type de `int` en Python : la comparaison `version == 1` acceptait donc aussi `true` en JSON.
- le décodeur Base64 validait l'alphabet mais ne vérifiait pas que le réencodage produisait exactement la chaîne reçue (bits de padding non canoniques) ;
- les lots JSON étaient analysés sans exiger leur représentation canonique, contrairement aux enveloppes wire et ACK.

Corrections dans `termux-runtime/orion_sync_protocol.py` :
- les versions BATCH, WIRE et ACK exigent maintenant un entier JSON exact (`type(value) is int`) égal à 1 ;
- le JSON du lot doit être strictement égal à sa sérialisation canonique UTF-8 (clés triées, séparateurs compacts, Unicode non échappé) ;
- un décodeur Base64 commun vérifie l'aller-retour exact encode(decode(value)) ; il est appliqué aux enregistrements `.ormem`, payloads, signatures wire et signatures ACK ;
- les contrôles de schéma et d'intégrité existants restent en place.

Tests de régression ajoutés dans `termux-runtime/tests/test_orion_sync_protocol.py` : JSON de lot non canonique, version booléenne, bits Base64 de padding non canoniques et version wire booléenne.

Limite : cela durcit le décodeur Python, mais ne constitue pas encore le codec Kotlin partagé. Le contrat doit être reproduit en Kotlin avec des tests de vecteurs communs avant d'activer un transport Android.

Validation : modifications et tests ajoutés sur la branche de convergence ; tests Python non exécutés.

## Correction complémentaire — typage strict des versions WIRE et ACK

L'audit du 9 décembre a révélé une incohérence : le validateur BATCH rejetait déjà
les booléens pour `version`, mais les validateurs WIRE et ACK comparaient
seulement la valeur à `1`. En Python, `True == 1`, ce qui laissait passer
un booléen malgré le contrat JSON entier strict.

Les deux validateurs exigent maintenant `type(version) is int` avant la
comparaison. Un test de régression ACK a été ajouté et le test Base64 du vecteur
zéro-octet a été corrigé pour comparer le véritable octet `0x00`.

**État :** modifications intégrées sur la branche de convergence. Les tests
sont ajoutés mais non exécutés ; aucune validation runtime, Kotlin, Android,
transport ou appareil n'est revendiquée.
