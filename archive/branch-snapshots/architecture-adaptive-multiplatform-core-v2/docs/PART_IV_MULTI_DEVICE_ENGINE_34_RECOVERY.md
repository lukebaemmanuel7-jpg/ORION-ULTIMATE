# Point 34 — Reprise après interruption

## Implémentation
Le journal SQLite chiffré expose désormais :
- `recover_interrupted(now, stale_after_seconds, limit)` : repère les entrées `IN_FLIGHT` dont la dernière transition durable est plus ancienne que le bail, puis les fait passer par la transition atomique existante vers `FAILED`.
- `list_retryable(now, limit)` : retourne uniquement les lots `PENDING` ou `FAILED` dont le délai de reprise est écoulé et dont le compteur reste inférieur à 32.
- Les transitions existantes conservent le backoff progressif (plafond 1 heure), le chiffrement AEAD, les limites et le verrou SQLite `BEGIN IMMEDIATE`.

Le runtime Termux expose `recover_interrupted_sync_deliveries(...)` et `list_retryable_sync_batches(...)`. Ces méthodes n'ouvrent aucune connexion réseau et ne lancent aucun daemon : la reprise et l'envoi restent explicites.

## Comportement après redémarrage
Un lot abandonné n'est pas déclaré acquitté. Après expiration du bail, il devient `FAILED` avec le code `INTERRUPTED_RECOVERED`. Il redevient éligible à l'envoi seulement lorsque `next_attempt_at` est atteint. L'identifiant de lot et son digest sont conservés; la reconstruction vérifie toujours le digest du contenu source avant l'envoi.

Pour un nouvel essai après perte d'ACK, l'appelant doit fournir une nouvelle session/sequence de protocole, tout en réutilisant le même identifiant de lot et le même contenu signé. Le récepteur doit répondre avec un ACK correspondant à la nouvelle session.

## Tests ajoutés
- Un lot récent `IN_FLIGHT` n'est pas récupéré.
- Un lot ancien est déplacé vers `FAILED` une seule fois.
- Le backoff est respecté par la file des lots réessayables.

Tests ajoutés mais non exécutés dans cet environnement. Les codecs de test restent non cryptographiques.

## État
- ADDED : récupération des livraisons interrompues.
- ADDED : file de lots réessayables bornée.
- ADDED : API runtime Termux.
- NOT TESTED : tests unitaires et intégration non exécutés.
- BLOCKED : test réel de coupure/redémarrage, mTLS et vérification de la reprise sur deux appareils non effectués.
- LIMITATION À TRAITER : le récepteur déduplique actuellement les enveloppes identiques par empreinte du wire. La déduplication sémantique d'un même `batch_id` renvoyé dans une nouvelle session, notamment après perte d'ACK, doit être renforcée avant de revendiquer une livraison exactement-une-fois de bout en bout.


## Semantic idempotency of received batches

The encrypted approval inbox now stores bounded semantic routing metadata
(`batch_id`, SHA-256 digest) alongside each encrypted wire envelope. A unique
SQLite index scopes identity to the exact pinned sender device and signing key.
The migration adds nullable columns, preserving existing inbox rows.

After full wire signature, recipient, trust, payload-schema and replay checks,
the receiver derives the batch identity from the verified payload. A repeated
batch from the same exact sender/key and with the same digest returns the
original approval ID, even when the sender uses a new transport session and
sequence. The HTTPS handler still signs a fresh ACK bound to that new session
and sequence. Reuse of a batch ID with a different payload digest is rejected.
An already APPLIED or REJECTED batch is not reopened as PENDING.

The full wire envelope remains encrypted with AEAD; only batch ID and digest
are indexed as non-content routing/integrity metadata. This provides
idempotent staging, not exactly-once transport. It does not bypass human
approval, and it does not itself prove that the downstream memory-import path
marks APPLIED atomically with durable import. Tests were added but have not
been executed in this environment.


## Approved import: resumable, idempotent application

The Termux apply path now revalidates every decoded ORION-MEMORY record against
the signed batch metadata (ID, domain and fingerprint), rejects duplicate IDs,
and refuses any domain outside KNOWLEDGE, DOCUMENT and TASK. Conflicts are
detected for the complete batch before the first write; differing local records
are never overwritten.

Each portable memory record is written atomically by the repository. The batch
is intentionally **crash-resumable, not a multi-file atomic transaction**:
if the process stops after some records were committed, the inbox remains
PENDING because the apply result was not APPLIED. On explicit retry, previously
written records are recognized as byte-identical/identical by fingerprint and
only missing records are written. The runtime marks the inbox APPLIED only
after the complete apply operation returns APPLIED. Exceptions or failed
writes produce FAILED/PARTIAL_FAILURE and leave the approval available for
retry. The outbound delivery journal is no longer an unnecessary prerequisite
for applying an already-approved inbound batch.

Tests added for a simulated interrupted write, successful retry without
duplicate records, and a failed repository write. **NOT RUN** in this
environment. Cross-process simultaneous approvals, physical power-loss testing,
and Android/Termux shared-memory integration remain **NOT TESTED**. There is
no claim of an atomic transaction spanning multiple memory files.


## Conflict classification before synchronization import

The approved-import preflight now distinguishes four deterministic conflict
classes before any write:

- `CONTENT_CONFLICT`: the same record ID exists locally with a different
  content fingerprint.
- `METADATA_CONFLICT`: content fingerprint and ID match, but metadata differs
  (source/provenance, tags, timestamps, category, subject, or importance).
  This matters because repository `upsert` replaces the complete record.
- `FINGERPRINT_IDENTITY_CONFLICT`: identical domain/fingerprint already exists
  under another ID.
- `DOMAIN_IDENTITY_CONFLICT`: an ID is occupied by a record in another domain.

Exact record equality is the only case treated as identical. A batch containing
any conflict is not partially imported: the complete encrypted inbox item
remains PENDING, and the result includes typed conflict details and the
metadata fields that differ. No last-writer-wins rule or automatic merge is
used. The incoming version remains available in the encrypted inbox for a
future, separately approved resolution workflow.

Tests added for metadata conflicts, same-ID content conflicts, and fingerprint
identity conflicts. **NOT RUN** here. This is deterministic conflict detection,
not semantic text merging; a user-facing conflict review/resolution interface,
version history outside the pending encrypted inbox, and explicit keep-local /
keep-remote / preserve-both actions remain **NOT IMPLEMENTED**.


## Première décision de résolution des conflits — KEEP_LOCAL

Le magasin de boîte de réception ajoute une table d'audit durable sans contenu
privé : identifiant du lot, action `KEEP_LOCAL` et horodatage. La résolution
`resolve_conflict_keep_local` exige une confirmation explicite et effectue,
dans une seule transaction SQLite `BEGIN IMMEDIATE`, l'écriture de l'audit et
le passage du lot de `PENDING` à `REJECTED`. Une répétition ne réécrit pas
l'audit. Le wire distant reste conservé sous forme chiffrée dans la boîte; la
mémoire locale n'est jamais modifiée.

Le runtime Termux expose cette action par
`resolve_pending_sync_conflict_keep_local(...)`. Il s'agit du premier choix
de résolution réellement exécutable, pas encore d'un écran de comparaison.

**Limites** : `KEEP_REMOTE`, `PRESERVE_BOTH` et fusion manuelle ne sont pas
activés, car le dépôt ne fournit pas encore de stockage de versions mémoire
permettant de les appliquer sans écrasement ou perte. Aucun choix distant n'est
donc simulé. Les tests de transaction et d'idempotence sont **ADDED / NOT RUN**;
validation concurrente multi-processus, runtime Termux réel et Android restent
**NOT TESTED**.
