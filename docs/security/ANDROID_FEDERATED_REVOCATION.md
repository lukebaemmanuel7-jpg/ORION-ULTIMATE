# Android federation revocation — durable trust-store integration

## Implemented

The Android peer trust registry implements `OrionFederationRevocationStore`.
`AndroidOrionFederationIdentityService.applyFederationRevocation()` routes a
received event through the CORE verifier and the encrypted trust registry.

The trust registry performs the following checks before committing:

- The issuer is still pinned, unexpired, and its signing and agreement keys
  exactly match the pinned identity.
- The caller-supplied authority policy independently grants revocation
  authority; ordinary sync permissions are not sufficient.
- CORE validates the event structure and verifies its P-256 signature.
- The target device ID and signing-key ID must match the pinned target.
- Future-dated events are rejected, and the registry version must be exactly the next version.
- An event ID is idempotent only when its stored SHA-256 fingerprint matches
  the complete signed event. Reuse with different content is rejected.

The event fingerprint, registry version, permanent peer tombstone, and cleared
permissions/domains are written together in the same AES-GCM encrypted
`AtomicFile`. A process-wide lock spans issuer authorization, signature
verification, and the durable write to prevent an in-process issuer-revocation
time-of-check/time-of-use race.

## Encrypted file format migration

The peer trust file is now written as `ORION-PEER-TRUST-V2`. The reader remains
compatible with V1 files: V1 records are loaded with empty revocation metadata,
and the next successful write migrates the complete registry to V2. The same
Android Keystore AES key is retained; the versioned header is authenticated as
GCM additional authenticated data.

V2 stores, per revoked peer, the canonical event UUID, signed-event fingerprint,
and registry version. These fields are part of the same encrypted record as
the peer identity and consent scopes. Local manual revocation also leaves a
tombstone, but has no federation event ID or registry version.

## Boundaries and remaining work

- The process lock is intra-process. This implementation assumes the Android
  application uses one process for the trust registry; multi-process access
  needs an OS-level file lock or a single-owner service.
- The Android delivery coordinator now executes each bounded HTTPS exchange
  inside `withPeerAuthorizationForSync()`, which holds the same trust-registry
  lock used by revocation and consent changes. A revocation therefore waits for
  an already-started exchange to finish, and once the revocation commits no new
  exchange can start under the old consent. The transport must retain strict
  connect/read timeouts: this lock intentionally serializes revocation against
  the network operation. It cannot recall bytes already transmitted before the
  revocation request began.
- The authority-policy callback must be backed by an independently provisioned
  administrator/authority policy. It must not grant authority merely because a
  peer has `sync:read` or `sync:write`.
- The signed event application path is connected locally, but network transport
  and delivery/retry of revocation events between Android and Termux are not
  yet integrated.
- After a signed revocation is durably applied (or an exact event is replayed),
  the identity service now purges that peer's queued outbox payloads first and
  removes each corresponding journal row second. If cleanup stops between
  those writes, the remaining row has no payload and `loadForDelivery()` fails
  closed. Reapplying the same signed revocation retries cleanup.
- ACK verification now runs under the same peer-authorization lock as
  delivery and revocation. A peer revoked while a response is in flight cannot
  commit a new ACK replay fingerprint or advance the local outbox afterward.
- The cleanup collects replay session IDs from the revoked peer's payloads and
  removes those windows from the encrypted ACK replay ledger. Before deleting a
  replay window it checks remaining queued entries and preserves any session ID
  still referenced by another peer. If an unrelated payload cannot be read, the
  cleanup reports storage failure rather than guessing which replay sessions
  are safe to remove.
- Cleanup is deliberately secondary to authorization: the permanent trust
  tombstone and authorization check under the shared lock prevent delivery even
  if disk cleanup fails. A payload whose metadata cannot be decrypted may be
  deleted without its session ID being discoverable; any stale replay entry is
  inert and bounded by the replay ledger's limits.
- The application identity facade also exposes `revokePeer()` for locally
  approved revocations. It uses the same tombstone-first cleanup path; callers
  must treat `STORAGE_FAILURE` as "revocation is effective, cleanup needs retry",
  never as permission to restore or re-pair the peer.
  `retryRevokedPeerCleanup()` also permits a safe cleanup retry after the
  tombstone is confirmed, even if the original revocation issuer is no longer
  available.
- Revocation-event network transport, retry, and authenticated ACK between
  Android and Termux remain unimplemented.
- CORE unit coverage now includes peer-scoped outbox purge, payload-first
  deletion, and preservation of another peer's queued data. Android
  instrumentation coverage includes local revocation through the application
  facade and peer-scoped replay-session invalidation across store recreation.
  Tests have been added but not executed. No Android
  build or physical-device validation is claimed.

## Test coverage added

The Android instrumentation tests cover signature-verified application,
permission removal, strict registry-version progression, future-timestamp
rejection, exact replay, same-event-ID/different-content rejection, reload
persistence, refusal to re-pair the revoked identity, local revocation through
the application facade, serialization of an authorized transport section
against concurrent revocation, and durable replay-session invalidation. Tests
are added, not executed.

## ACK replay sessions owned by a peer

The Android ACK verifier now writes a peer-to-session ownership index in a
separate AES-256-GCM AtomicFile, with its own Android Keystore key. Ownership
is recorded only after the ACK has passed identity, consent, transcript and
signature checks and its replay fingerprint has been accepted. A session
already owned by a different peer is rejected.

Revocation cleanup now unions the durable peer index with session IDs still
discoverable in the outbox. It removes replay windows first and deletes the
peer index entry only after that succeeds, so an interrupted cleanup can be
retried without losing the list of sessions to purge. This covers sessions
whose batches were already ACKed and removed from the outbox.

The existing V1 replay ledger is intentionally not rewritten. Sessions created
before this ownership index existed are legacy-unattributed: they are preserved
rather than guessed to belong to a revoked peer. The sidecar index is a
forward-only migration; a missing/corrupt index fails cleanup closed. The
index and replay ledger are separate atomic files, not one cross-file
transaction. The trust tombstone remains authoritative, so partial cleanup
never restores peer authorization.

Added instrumented tests cover restart persistence, ACKed sessions no longer in
the outbox, peer isolation, and cross-peer session ownership collision. These
tests are added but have not been executed. Multi-process locking and a full
Android-Termux revocation-event transport remain outstanding.

## Cross-platform revocation envelope (wire v1)

A shared canonical JSON envelope is now defined by
`OrionFederationRevocationJsonCodec` (Kotlin) and
`orion_federation_revocation_wire.py` (Termux/Python). Both carry the issuer's
public identity, target device/key fingerprint, event UUID, registry version,
issue time and 64-byte signature. Duplicate fields, unknown/missing fields,
non-canonical JSON/Base64, unsupported versions and oversized envelopes are
rejected.

The signature transcript is intentionally unchanged:
`ORION-FEDERATION-REVOCATION-V1` followed by the same newline-separated
identity, target, event, version and timestamp fields. The JSON envelope is
transport only; it is not itself the signed transcript. Termux now has
`apply_revocation_wire`, which decodes the envelope and delegates to the
existing durable SQLite transaction. The caller must still inject an
independent administrator-authority resolver and the cryptographic signature
verifier; sync permissions are never treated as revocation authority.

Android can now create a signed envelope only after explicit approval and only
for a currently pinned, unexpired target. The method returns bytes but does not
send or queue them. A durable Android sender/outbox, retry policy, authenticated
delivery ACK, and Termux inbound HTTPS route for revocation events are not yet
implemented. Consequently this is a shared wire contract plus a Termux apply
adapter, not a completed end-to-end revocation transport.

Kotlin/JVM and Python codec tests have been added but not executed. No Android
build, Python test suite, device test or Android-Termux end-to-end test has
been run.


## Termux revocation HTTPS adapter (first transport boundary)

`OrionFederationRevocationHttpsHandler` is now an isolated, bounded
request adapter. It accepts only a non-empty body up to 16 KiB, requires an
injected bridge-authentication callback before parsing, delegates issuer
authority/signature verification and the durable state transition to
`apply_revocation_wire`, and returns no exception details to callers.
It does not equate a successful HTTP response with a successful revocation.

On an authenticated request it creates a signed ACK transcript in the
`ORION-FEDERATION-REVOCATION-ACK-V1` domain. The ACK binds a fresh ACK UUID,
the exact SHA-256 fingerprint of the submitted envelope, event UUID, issuer,
target device/key, registry version, apply result and issue time. Only known
registry outcomes are emitted. The ACK signer is injected and must be backed
by the Termux identity key; its public key must be independently pinned by
Android.

This is deliberately an adapter boundary, not yet a production endpoint:
the existing Termux HTTPS server has not been wired to this handler, and the
Android sender does not yet persist a revocation-specific outbox or parse and
verify this ACK format. The ACK UUID is not yet backed by a durable receiver
nonce ledger, so clients must not treat the ACK as replay-safe until that
verification/persistence path is implemented. The host must enforce TLS,
request framing/content-type policy and the injected bridge authentication.
Authority resolution remains separate from bridge authentication and sync
permissions. Tests have been added for auth-before-apply, request size bounds,
ACK field binding and signature invocation; they have not been executed.


## Montage du endpoint dans la console Termux (2026-12-09)

`OrionWebConsole` accepte désormais un adaptateur facultatif
`revocation_handler`. Lorsqu'il est injecté, la route
`POST /api/federation/revocations` :

- passe d'abord les contrôles existants localhost, Origin/Host et Bearer bridge ;
- refuse le transfert HTTP chunked, exige un `Content-Length` borné à 16 Kio
  et le type `application/orion-federation-revocation+json` ;
- transmet les octets exacts à `OrionFederationRevocationHttpsHandler.handle` ;
- renvoie le code, le type MIME et le corps de l'ACK sans transformer un HTTP
  200 en preuve métier ;
- reste fermée (503) si aucun adaptateur explicitement configuré n'est injecté.

Le test de console couvre le refus sans adaptateur et le montage avec un faux
adaptateur HTTP. Ce test vérifie le routage et la conservation des octets, pas
la cryptographie ni le serveur TLS.

**Limite d'intégration restante :** le bootstrap/runtime Termux ne construit pas
encore cet adaptateur. Il faut encore fournir, depuis une configuration
d'administration explicite, le registre de confiance, la résolution de
l'autorité émettrice, le vérificateur de signature, l'authentification bridge
et le signataire ACK. Aucun trust-on-first-use ni clé d'autorité implicite
n'est ajouté. La console actuelle reste loopback HTTP ; cette route n'est pas
une exposition HTTPS réseau. Pour un transport distant, le terminateur TLS
authentifié doit être une couche séparée et explicitement configurée.

L'outbox Android dédiée aux révocations, le vérificateur Android de l'ACK
spécifique, l'anti-rejeu durable des ACK et le transport E2E restent à faire.


## Provisionnement explicite par le runtime (2026-12-09)

Le runtime expose maintenant
`OrionTermuxRuntime.configure_federation_revocation_handler(...)`.
Cette méthode construit le gestionnaire HTTP uniquement si le déploiement
fournit explicitement le registre, le résolveur d'autorité administrative,
le vérificateur de signature, l'authentificateur bridge et le signataire ACK.
Le launcher transmet ensuite ce gestionnaire à `OrionWebConsole`.

Par défaut, `federation_revocation_handler` reste `None` : la route retourne
503. C'est intentionnel. Le registre `OrionAuthenticatedTrustRegistry`
nécessite des vérificateurs d'approbation administrative et de preuve de
possession qui ne peuvent pas être déduits du simple `JsonPeerTrustStore`.
Aucun pair de synchronisation ne devient donc administrateur par défaut.

Les tests runtime vérifient l'état fermé par défaut, le rejet d'un adaptateur
incomplet et la construction avec des dépendances explicitement fournies.
Ils ne valident pas encore une véritable autorité, une clé privée persistante,
ni un aller-retour cryptographique Android–Termux.

**Blocage de sécurité restant avant activation :** définir et persister une
racine d'autorité administrative épinglée, un vérificateur d'autorité qui
résout l'émetteur contre cette racine, et un signataire ACK Termux utilisant
l'identité fédérée locale déjà provisionnée. Cette configuration doit être
administrativement approuvée et révocable. Ne pas activer la route en
production avant ces éléments et les tests de bout en bout.


### Identité du signataire d'accusé (durcissement du transcript)

Le transcript d'ACK inclut désormais explicitement `responder_device_id` et `responder_signing_key_id`. Le vérificateur côté client peut ainsi résoudre la clé publique attendue et vérifier que la signature provient bien de l'identité Termux annoncée, au lieu de recevoir une signature anonyme. Le provisionnement doit fournir ensemble la clé privée de signature et l'identité publique correspondante; l'identité doit être épinglée par le pair. Cette modification du transcript impose une mise à jour coordonnée des futurs vérificateurs Android avant activation en production. Elle ne rend pas le point HTTP local accessible à distance et ne remplace pas TLS.


### Vérification Android des ACK de révocation

Le module partagé `OrionFederationRevocationAckJsonCodec` décode l'enveloppe ACK canonique et rejette les champs inconnus, les champs dupliqués, les encodages Base64 non canoniques et les octets JSON non canoniques. Le transcript signé est strictement aligné sur `revocation_ack_payload` côté Termux.

`OrionFederationRevocationAckProtocol` lie chaque ACK aux octets exacts de la requête envoyée (SHA-256), à l'identifiant d'événement, à la cible, à la clé cible, à la version du registre, à l'identité de l'émetteur local et à l'identité du répondant attendu. Il vérifie la signature avec la clé du répondant épinglée et impose une fenêtre temporelle maximale de dix minutes par défaut.

L'adaptateur Android `AndroidOrionFederationRevocationAckVerifier` résout le répondant exclusivement depuis le registre de confiance chiffré Android. Il enregistre ensuite l'identifiant ACK comme session de rejeu à séquence zéro dans le journal de rejeu chiffré par Android Keystore. Une retransmission identique est idempotente; un même identifiant ACK associé à un autre contenu est refusé.

La vérification cryptographique ne signifie pas à elle seule que la révocation a réussi : le consommateur de l'ACK doit traiter uniquement `APPLIED` et `ALREADY_APPLIED` comme des confirmations positives. Les autres résultats doivent conserver l'événement dans l'outbox et déclencher une résolution explicite.

Cette étape fournit le contrat et l'adaptateur de vérification, mais ne constitue pas le transport TLS distant; l'outbox dédiée est désormais ajoutée au CORE et au stockage Android. Les tests Kotlin/Python doivent encore être exécutés et un vecteur de signature produit par Termux puis vérifié par Android reste à valider.

## Outbox de révocation — contrat CORE ajouté, stockage Android restant

Le CORE contient maintenant `OrionFederationRevocationOutbox`, une machine d'état dédiée aux événements de révocation sortants. Elle ne réutilise pas le journal de synchronisation de données : une révocation a une sémantique, une approbation et une politique de confirmation différentes.

- L'enqueue exige une approbation explicite, décode le JSON canonique signé et lie l'événement à son répondant attendu, son ID, sa cible, sa clé et sa version de registre.
- Les octets canoniques exacts et leur SHA-256 sont conservés dans chaque entrée. Une reprise après redémarrage ou une nouvelle tentative réutilise ces octets; aucun événement n'est re-signé.
- La machine d'état distingue PENDING, IN_FLIGHT, ACKNOWLEDGED, REJECTED, CONFLICT et EXHAUSTED. Les tentatives sont bornées à huit et le délai de retry est borné à sept jours.
- Un ACK ne peut clôturer l'entrée que si le vérificateur injecté le valide et si son résultat est APPLIED ou ALREADY_APPLIED. STALE_REGISTRY_VERSION, REJECTED et les autres résultats négatifs ne sont jamais considérés comme une réussite.
- Le contrat de stockage exige une écriture atomique de l'entrée complète. L'implémentation plateforme doit chiffrer au repos les octets de l'événement et de l'ACK. Les ACK négatifs sont maintenant conservés : STALE_REGISTRY_VERSION devient CONFLICT et les autres refus deviennent REJECTED. Une entrée ACKNOWLEDGED ne peut être supprimée qu'après archivage durable externe de la preuve ACK.

Fichiers ajoutés :
- `orion-core/src/main/kotlin/com/orion/assistant/core/OrionFederationRevocationOutbox.kt`
- `orion-core/src/test/kotlin/com/orion/assistant/core/OrionFederationRevocationOutboxTest.kt`

L'adaptateur Android `AndroidOrionFederationRevocationAckVerifier` implémente maintenant le contrat de vérification injectable du CORE et conserve la résolution du répondant depuis le registre chiffré des pairs épinglés.

**Intégration stockage Android ajoutée :** `AndroidKeystoreFederationRevocationOutboxStore` persiste un snapshot chiffré AES-256-GCM avec clé Android Keystore, nonce aléatoire, AAD, `AtomicFile`, `fsync`, limites de taille, validation des transitions et détection de perte de clé/fichier. `AndroidOrionFederationIdentityService` expose maintenant l'outbox durable et une méthode d'enqueue qui exige une identité locale existante, vérifie la signature de l'événement avec la clé publique locale, vérifie que la cible est connue et épingle le répondant attendu avant d'enregistrer les octets exacts. Un test Android instrumenté de reprise après redémarrage et de confidentialité au repos a été ajouté.

**Non terminé / non activé :** aucun transport/worker n'envoie encore ces événements et aucun flux UI ne déclenche l'approbation. Le registre anti-rejeu Android accepte idempotemment une retransmission strictement identique (même ACK ID, séquence et empreinte), ce qui permet de récupérer après une interruption entre la validation de l'ACK et la persistance de l'état terminal. Après persistance atomique de l'ACK dans l'outbox, son slot anti-rejeu est libéré; à la reconstruction du vérificateur, les slots associés aux ACK déjà archivés dans l'outbox sont également nettoyés. Une empreinte différente reste refusée. La limite et la compaction du registre doivent néanmoins être testées sous charge et après interruptions. Aucun test ni build n'a été exécuté.


### Stockage Android et raccordement au service d'identité (ajout)

Fichiers :
- `android-app/app/src/main/java/com/orion/assistant/core/AndroidKeystoreFederationRevocationOutboxStore.kt`
- `android-app/app/src/androidTest/java/com/orion/assistant/AndroidKeystoreFederationRevocationOutboxStoreTest.kt`

Le magasin conserve un snapshot unique atomique et chiffré, et refuse de remplacer les octets signés d'un événement déjà enregistré. Les transitions terminales sont verrouillées; les ACK positifs et négatifs sont conservés avec leurs octets bruts. Si le fichier est absent alors que la clé Keystore existe, le magasin échoue fermé au lieu de présenter une outbox vide.

Le service d'identité expose désormais `federationRevocationOutbox()` et `enqueueFederationRevocation(...)`. L'enqueue vérifie la signature de l'émetteur local et l'existence de la cible dans le registre de confiance. Il ne lance aucun envoi réseau.

**Limites restantes :** l'outbox n'est pas encore pilotée par un worker, le transport distant n'est pas raccordé, et la révocation locale ne crée/publie pas encore automatiquement un événement sortant. L'interface d'approbation doit afficher la cible, son empreinte, le répondant et la portée avant de transmettre `explicitlyApproved=true`. Tests et build Android restent à exécuter.


### Récupération du registre anti-rejeu ACK

Le vérificateur Android libère désormais le slot anti-rejeu d'un ACK uniquement après que l'outbox a durablement enregistré l'état terminal et les octets de l'ACK. Lors de sa reconstruction, il recense les ACK déjà persistés dans l'outbox et nettoie les éventuels slots restés après un arrêt brutal. Cela évite que les identifiants d'ACK terminés saturent progressivement le nombre maximal de sessions du registre. Cette récupération reste dépendante de la présence intacte de l'outbox et de sa clé Keystore.


## CORE delivery coordinator (transport still injected)

The CORE now exposes `OrionFederationRevocationDeliveryCoordinator` and the narrow
`OrionFederationRevocationTransport` contract. The coordinator:
- accepts only an HTTPS endpoint (no user-info, query, or fragment);
- resolves the expected responder from the caller's pinned identity and checks it
  against the responder stored in the outbox;
- sends the exact immutable event bytes already persisted by the outbox;
- accepts only HTTP 200 with the exact revocation-ACK media type and a bounded,
  non-empty response body;
- delegates all ACK authenticity, request binding, freshness and replay checks
  to the injected ACK verifier; HTTP success alone is never a confirmation;
- persists bounded retries for transport/protocol failures and atomically
  claims attempts with a 90-second lease. An abandoned `IN_FLIGHT` row becomes
  eligible for recovery only after that lease expires.

The transport implementation remains an explicit platform responsibility. It
must enforce TLS hostname verification and the configured trust policy; the
CORE interface does not itself establish a TLS connection or provide a remote
Termux endpoint. An ACK that fails authentication, canonical decoding, replay, freshness, or
request-binding verification is quarantined as `REJECTED` with its bounded raw
response and `ACK_VERIFICATION_FAILED`; it is not automatically resent as if
nothing happened. Negative, correctly verified ACKs are persisted as
`REJECTED` or `CONFLICT`.

Tests have been added for exact-byte delivery, HTTPS-only endpoint validation,
and retry behavior. They have not been executed in this environment. No Android
worker, UI approval screen, live TLS transport, or device-to-device test is
claimed complete.


## Termux ACK signing bound to the persistent device identity

The Termux runtime exposes
`configure_federation_revocation_handler_with_local_identity(...)`. It loads
the existing installation identity from
`data/security/federation` and signs ACK transcripts through
`TermuxFederationKeyStore.sign`. The private P-256 key remains encrypted in
the Termux software keystore; it is not passed to the HTTP handler or exported.
The identity is stable across runtime restarts and the signer is bound to the
public key advertised by that identity.

This factory deliberately does **not** grant administrative authority. The
caller must still inject an independent `verify_issuer_authority` policy,
signature verification, and request-authentication callback. Ordinary peer
trust or synchronization permissions are not sufficient to authorize
revocations. The handler remains unconfigured/closed until deployment code
supplies those dependencies.

A Termux unit test now constructs the handler with the persistent identity,
verifies the ACK's P-256 signature against its advertised public key, reloads
the identity service, and checks that the device ID and key fingerprint remain
stable. The test has been added but not executed here.

## Android HTTPS transport adapter (provisioning required)

Android now has `AndroidOrionFederationRevocationHttpsTransport`, which implements
the CORE transport contract. It posts the exact persisted event bytes to
`/api/federation/revocations`, sends the Termux bridge Bearer token, requires
HTTPS, retains platform hostname verification, disables redirects, bounds
request/response sizes, and rejects unsupported content encodings. Its TLS
socket factory and bridge-token provider are injected; no trust-all TLS mode
or hard-coded secret is provided.

`AndroidOrionFederationIdentityService.federationRevocationDeliveryCoordinator`
now composes the durable outbox, local installation identity, pinned-peer ACK
verifier, and supplied transport. The caller still has to obtain the expected
responder from the trusted-peer registry and invoke delivery on a background
executor.

**Important deployment blocker:** the current Termux web console deliberately
binds only to loopback and serves its route over local HTTP. It is not reachable
as a remote HTTPS endpoint. Therefore this Android adapter cannot yet complete
a phone-to-Termux remote delivery until a separately secured TLS ingress or
mutually authenticated tunnel is designed, provisioned, and tested. Do not bind
the existing console to a public interface as a workaround. WorkManager,
user-facing approval UI, certificate provisioning/rotation, and device tests
remain outstanding.


## Durcissement de la livraison : bail atomique et quarantaine ACK

Le CORE utilise maintenant `claimForDelivery` : le passage à `IN_FLIGHT` et
la lecture des octets immuables sont effectués dans une même section
synchronisée et persistée. Une seconde invocation sur la même outbox ne peut
donc pas lancer simultanément le même POST. Un bail de 90 secondes permet de
reprendre un envoi abandonné après arrêt brutal; sa durée dépasse le timeout
maximal de 30 secondes du transport Android. Cette garantie est limitée aux
instances partageant le même objet outbox dans le processus. Une coordination
multi-processus nécessiterait un verrou/claim transactionnel fourni par le
stockage.

Le CORE refuse désormais les endpoints HTTPS dont le chemin n'est pas
exactement `/api/federation/revocations`, ou qui contiennent une query ou un
fragment. Les tests couvrent le chemin canonique et les variantes refusées.

Un ACK non authentifié ou invalide est enregistré comme réponse quarantinée
(`REJECTED`, `ACK_VERIFICATION_FAILED`) avec sa taille bornée. Il ne peut pas
être confondu avec un ACK positif ni provoquer une boucle de renvoi automatique.
Le token bridge Android est validé selon le format réellement généré par
Termux : 32 octets aléatoires encodés Base64 URL-safe sans padding (43
caractères `[A-Za-z0-9_-]`).

Ces changements ont des tests source ajoutés, mais ceux-ci n'ont pas été
exécutés et aucune compilation Android/CORE n'a été réalisée.


### Politique d'autorité explicite côté Termux (2026-12-09)

Le module `orion_federation_authority_policy.py` ajoute une politique fail-closed
réutilisable comme callback `verify_issuer_authority` du registre et du handler.
Chaque autorité est épinglée par les quatre éléments suivants : identifiant
d'appareil, identifiant de clé de signature, SHA-256 des octets exacts de la
clé publique et fenêtre de validité. La seule capacité actuellement admise
est `federation:revoke`. Les capacités inconnues, les doublons, les clés
différentes sous un même identifiant, les autorités expirées et les autorités
pas encore valides sont refusés. Les permissions `sync:read` et
`sync:write` ne sont jamais consultées.

Le module n'effectue aucune découverte, aucun enrôlement automatique et
n'accorde aucun rôle à partir du nom d'un appareil. Il fournit une politique
en mémoire et un callback; il ne constitue PAS encore un magasin persistant
de racines d'autorité. Le déploiement doit encore charger les pins depuis un
canal administratif indépendant et authentifié. Il faut ajouter ensuite un
format de provisionnement signé, une protection anti-retour-arrière et une
rotation/révocation de clés d'autorité avant toute activation réelle.

Sept tests unitaires ciblent l'autorisation exacte, le refus des capacités
inconnues, l'expiration, la date de début, la substitution de clé, les
identifiants dupliqués et les enregistrements invalides. Ils sont ajoutés
mais non exécutés. Aucun test, build ou essai sur appareil n'est revendiqué.


## Autorité administrative Termux — manifeste signé (2026-12-09)

Le module `orion_federation_authority_policy.py` ajoute une politique d'autorisation
distincte de l'authentification du bridge et des permissions de synchronisation.
Une autorité n'est acceptée que si son identifiant d'appareil, son identifiant de
clé de signature et l'empreinte SHA-256 de ses octets de clé publique correspondent
exactement à un enregistrement épinglé. La capacité admise est limitée à
`federation:revoke`; les enregistrements expirés, pas encore valides, dupliqués
ou non provisionnés sont refusés.

Le décodeur de manifeste signé impose une enveloppe et un schéma versionnés,
rejette les clés JSON dupliquées et les champs inconnus, borne le manifeste à
64 Kio et limite la liste à 32 autorités. La signature racine porte sur le JSON
UTF-8 canonique du payload. Le vérificateur et la clé racine sont fournis hors
bande par le déploiement : le manifeste ne peut pas déclarer sa propre racine.
`configure_federation_revocation_handler_from_signed_manifest()` relie cette
politique à l'identité persistante du répondant Termux.

### Limites opérationnelles

- La politique est chargée en mémoire au démarrage/configuration ; elle n'est pas
  un service de gestion de clés ni un registre de rotation persistant.
- La persistance et la distribution du manifeste, la protection de la clé racine,
  la révocation/rotation de cette racine et la procédure de récupération doivent
  être définies par le déploiement hors bande.
- Le bootstrap standard ne charge pas automatiquement de manifeste. Sans appel
  explicite à la méthode de configuration, le gestionnaire reste absent et la
  route de révocation demeure fermée.
- Aucun fichier de manifeste ni clé racine n'est créé automatiquement. Il n'y a
  ni TOFU, ni promotion d'un pair de synchronisation.
- Les tests couvrent l'autorisation par clé exacte, la signature racine invalide,
  les doublons JSON, les champs inconnus, l'expiration, la taille et l'encodage.
  Ils sont ajoutés mais non exécutés. Aucun test d'intégration ni test appareil
  n'est revendiqué.


## Reprises de livraison : backoff exponentiel borné (2026-12-09)

Le coordinateur CORE applique désormais un délai exponentiel aux erreurs de
transport et aux réponses HTTP non conformes : 60 s, 120 s, 240 s, puis double
à chaque tentative. Le délai est plafonné à sept jours et le calcul du prochain
horodatage sature à `Long.MAX_VALUE` au lieu de déborder. Après huit tentatives,
l'entrée passe à `EXHAUSTED` et nécessite une reprise explicite.

Les retries réutilisent toujours les octets signés immuables de l'outbox. Une
réponse ACK invalide reste mise en quarantaine et n'est pas traitée comme une
erreur réseau réessayable. Un test CORE couvre les deux premiers délais
(60 puis 120 secondes); il a été ajouté mais n'a pas été exécuté.

Cela ne fournit pas encore un ordonnanceur Android : aucun WorkManager,
service persistant ou déclencheur au redémarrage n'est raccordé à ce
coordinateur. L'orchestration en arrière-plan et les essais sur appareil
restent à réaliser après provisionnement TLS et de la racine de confiance.


## Manifeste d'autorités persistant et version monotone (2026-12-09)

Le manifeste signé accepte désormais un schéma v2 contenant `manifest_version`
et `issued_at` dans le payload couvert par la signature racine. Le schéma v1
reste lisible pour compatibilité, mais il est explicitement refusé pour toute
installation persistante : il ne possède pas de compteur anti-retour-arrière.

`OrionFederationAuthorityManifestStore` conserve le manifeste exact dans
`data/security/federation/authority-manifest.json`. L'installation est
sérialisée par un verrou de fichier, écrit un fichier temporaire privé, force
les données sur disque, remplace atomiquement l'ancien fichier et synchronise
le répertoire. Le store vérifie les permissions et propriétaire, refuse les
liens symboliques, les manifestes trop volumineux, les versions identiques ou
inférieures et les dates d'émission qui reculent ou sont anormalement futures.
Au redémarrage, le runtime peut recharger le manifeste déjà installé sans
réinstaller une version identique. L'état expose la version chargée et indique
si le handler de révocation est configuré.

### Limite de sécurité à ne pas masquer

Ce mécanisme protège contre les écritures partielles, les erreurs de
déploiement, les installations concurrentes et les retours arrière ordinaires
par rapport au fichier conservé. Il ne peut pas empêcher un attaquant capable
de restaurer ensemble une ancienne copie complète du répertoire privé Termux
et de ses fichiers de verrouillage. Le stockage Termux utilisé ici n'est pas
un compteur matériel anti-rollback. Une garantie contre la restauration
malveillante exige un ancrage monotone hors de ce répertoire (par exemple un
service Android protégé par Keystore ou une autorité externe) et une procédure
de récupération indépendante.

Le runtime ne crée toujours aucune racine de confiance. La clé/vérificateur
racine doit être injecté hors bande par l'opérateur. La rotation de cette
racine, la révocation d'urgence et l'ancrage matériel ne sont pas encore
intégrés. Les tests de persistance, de redémarrage et de refus de rollback ont
été ajoutés mais n'ont pas été exécutés.


## Provisionnement explicite de la racine P-256 (2026-12-09)

Le runtime dispose maintenant d'un vérificateur racine P-256 concret et d'une
commande de provisionnement à exécution unique. La clé publique PEM doit être
fournie séparément du manifeste, avec son empreinte SHA-256 du DER
SubjectPublicKeyInfo obtenue par un canal indépendant. Le manifeste v2 est
signé sur les octets UTF-8 du JSON canonique avec ECDSA P-256 / SHA-256 et une
signature DER.

Exemple de commande (les chemins sont à adapter; ne jamais copier la clé
privée racine dans Termux) :

```sh
python start_orion_termux.py \
  --data "$HOME/ORION_DATA" \
  --install-federation-authority-manifest "$HOME/authority-manifest.json" \
  --federation-authority-root-public-key "$HOME/authority-root-public.pem" \
  --federation-authority-root-sha256 "<empreinte-64-caracteres-verifiee-hors-bande>"
```

Les deux fichiers d'entrée doivent être des fichiers réguliers appartenant à
l'utilisateur Termux, privés en mode 0600, et non des liens symboliques. Le
fichier racine est ensuite conservé en écriture unique dans
`data/security/federation/authority-root-public.pem`. Une seconde racine
différente est refusée : la rotation exige une procédure séparée et approuvée.
Le manifeste est installé seulement après vérification de la racine et de sa
signature. Cette commande n'appaire aucun appareil, ne démarre aucun serveur
et ne configure pas à elle seule l'ingress de révocation.

Le runtime peut recharger le manifeste persistant en appelant
`configure_federation_revocation_handler_from_persistent_manifest` avec
`root_fingerprint_sha256`. L'empreinte doit rester fournie par une source
indépendante à chaque démarrage : la copie locale de la clé publique n'est pas,
à elle seule, un ancrage anti-restauration. La construction et le provisionnement
du registre de confiance, du vérificateur de signature des pairs et de
l'authentification du bridge restent des dépendances distinctes à raccorder.


Après installation, la vérification seule peut être répétée sans réinstaller le
manifeste. L'empreinte doit toujours être fournie depuis le canal indépendant :

```sh
python start_orion_termux.py \
  --data "$HOME/ORION_DATA" \
  --verify-federation-authority \
  --federation-authority-root-sha256 "<empreinte-64-caracteres-verifiee-hors-bande>"
```

Cette commande contrôle le fichier racine persistant, son empreinte, la
signature du manifeste et sa version monotone. Elle ne démarre aucun service
et n'active pas le gestionnaire de révocation.


## Ancrage Android du manifeste et liaison locale (2026-12-09)

L'application Android possède maintenant un composant
`AndroidKeystoreAuthorityManifestAnchor`. Il conserve, dans un fichier
`AtomicFile` chiffré par une clé AES-256 non exportable d'Android Keystore :

- la clé publique racine P-256 épinglée ;
- son empreinte SHA-256 ;
- la version monotone du manifeste acceptée ;
- sa date d'émission ;
- le SHA-256 du payload canonique signé.

Android ne se contente pas de croire le numéro de version annoncé par Termux :
il décode l'enveloppe, reconstruit le payload JSON canonique, vérifie le schéma
v2, contrôle que la version et la date sont bien celles du contenu signé, puis
vérifie lui-même la signature ECDSA P-256 / SHA-256. Une version inférieure,
une version identique avec un autre digest, une date qui recule, une racine
différente ou une signature invalide sont refusées.

Le premier épinglage exige une approbation explicite et l'empreinte racine
obtenue indépendamment. Les mises à jour passent également par un signal
d'approbation explicite dans l'API actuelle. La rotation de racine n'est pas
encore prise en charge.

Le runtime Termux expose le bundle public à
`GET /api/federation/authority-manifest`. Cette route est protégée par le
jeton bridge et par les restrictions localhost existantes. Elle renvoie la clé
publique DER et l'enveloppe signée en Base64. Android dispose d'une méthode
`TermuxRuntimeCoordinator.synchronizeAuthorityManifestAnchor` qui authentifie
d'abord le runtime par challenge HMAC, récupère le bundle sans suivre les
redirections, puis demande à l'ancre Android de vérifier la signature et de
persister le high-water mark. Cette méthode n'est pas appelée automatiquement
au démarrage ni par l'interface utilisateur : l'écran de consentement doit
présenter l'empreinte attendue et recueillir l'approbation avant de l'appeler.

### Limite anti-restauration à ne pas masquer

Android Keystore protège la confidentialité et l'intégrité de la clé AES, et
un ancien fichier chiffré ne peut pas être modifié sans détection. Toutefois,
`AtomicFile` n'est pas un compteur monotone matériel : une restauration
complète d'une ancienne copie valide du fichier d'ancrage peut restaurer une
ancienne version tant que la clé Keystore correspondante existe encore.
L'implémentation ne revendique donc pas une protection matérielle absolue
contre le rollback. Une telle garantie nécessite un compteur anti-rollback
matériel/API de confiance effectivement supporté et testé sur l'appareil, ou
un ancrage externe indépendant.

### État d'intégration

- Vérification de signature et high-water mark Android : code ajouté.
- Endpoint bundle Termux authentifié localhost : code ajouté.
- Méthode de synchronisation Android : code ajouté.
- Approbation UI et collecte indépendante de l'empreinte : à intégrer.
- Activation au démarrage : volontairement non activée.
- Rotation racine et compteur matériel : à concevoir et valider.
- Tests instrumentés Android : ajoutés, non exécutés sur appareil.
