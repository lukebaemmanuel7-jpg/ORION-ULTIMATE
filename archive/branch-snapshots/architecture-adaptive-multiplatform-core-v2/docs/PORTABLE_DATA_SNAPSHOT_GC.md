# ORION snapshot storage inspection, retention and garbage collection

## Scope

The snapshot subsystem now separates three operations:

1. **Inspection** — `PortableDataSnapshotObjectInspector` performs a bounded read-only inventory of manifests, history, references and content-addressed objects.
2. **Planning** — `PortableDataSnapshotObjectGcPlanner` proposes only old, unreferenced objects and enforces a deterministic byte budget. `PortableDataSnapshotPinStore.planRetention` separately proposes snapshot retention while honoring durable pins.
3. **Execution** — `PortableDataSnapshotGcService` can collect only verified orphan object blobs after an explicit preview-token confirmation.

The executor never deletes a snapshot manifest. The current snapshot format has an immutable linear parent chain; deleting an arbitrary manifest would leave later parent references broken. Safe history compaction/rebasing needs its own authenticated format and migration design, so snapshot retention remains a preview-only proposal in this implementation.

## Preview contract

Call `preview(nowEpochMillis, ...)` to receive:

- the exact eligible object SHA-256 identifiers and byte total;
- object and referenced-object counts;
- a snapshot-retention proposal from the durable pin store, when that registry and history are valid;
- an opaque SHA-256 confirmation token.

The scan refuses to propose cleanup if it finds malformed or temporary entries, symlinks, invalid manifest history, missing/corrupt referenced objects, content-address mismatches, conflicting sizes, excessive entry counts, or a hash-verification budget overrun. Destructive cleanup also requires every existing manifest to verify against an independently pinned Ed25519 public key through `PortableDataSnapshotManifestTrustVerifier`, plus a complete-history check against an independently protected monotonic anchor through `PortableDataSnapshotHistoryTrustAnchor`. Per-manifest signatures alone do not detect deletion of an entire valid suffix or rollback to an older signed prefix. Without both trust layers, the service can show a read-only candidate inventory with status `TRUST_REQUIRED`, but it issues no confirmation token and cannot delete anything. Both referenced objects and candidate orphans are content-verified. Hash work is bounded (16 GiB by default, configurable up to 64 GiB). Manifest inventory is bounded to 10,000 manifests, 1 MiB per manifest, 64 MiB total manifest bytes, and 100,000 aggregate manifest entries; object inventory is bounded to 100,000 entries. The durable audit ledger is bounded to 100,000 transaction records and 8 MiB per record.

The new `PortableDataSnapshotManifestSignatureStore` signs the exact canonical snapshot-manifest bytes into `.orion-snapshots/signatures/<snapshotId>.sig`, verifies with a caller-supplied pinned Ed25519 public key, and refuses silent sidecar replacement. Private-key generation and protected storage are intentionally delegated to the future platform key provider (Android Keystore in point 5). The monotonic history anchor must likewise be supplied from independently protected state; no same-directory file is treated as an anti-rollback root. The confirmation token binds the manifest contents, object names/sizes/last-modified timestamps, the trust-domain fingerprint, and the exact time, minimum age, eligible-byte budget and hash budget. Execution rescans under the shared root lock; any change makes the preview stale and requires a new preview.

## Execution and recovery

Execution requires the exact token from a `READY` preview. A wrong token, stale preview, incomplete scan, integrity problem or unsupported atomic move fails closed.

For each approved object:

1. a bounded transaction journal is durably written before any object move;
2. the object is rechecked and moved using `ATOMIC_MOVE` into `.orion-snapshots/.gc-quarantine/<transaction>/objects/`;
3. the quarantined bytes are rechecked against the journaled size and SHA-256;
4. after every move succeeds, a durable `COMMITTED` marker is written;
5. only committed quarantine payloads are deleted.

Before commit, recovery restores quarantined objects to their original object-store names. After commit, recovery finishes deleting quarantined payloads. Before any committed payload is removed, a canonical per-transaction audit record is atomically published under `.orion-snapshots/.gc-audit/`; rollback outcomes are recorded there as well. `listAuditRecords()` exposes validated records without exposing payload contents. Audit records are idempotent across recovery. Ambiguous journals, conflicting destinations, unexpected bytes, symlinks or missing copies block recovery and preserve artifacts. Journal-less transaction directories are removed only when their payload directory is demonstrably empty; the journal is always written before the first move.

Call `recoverPendingTransactions()` explicitly after an interrupted operation. New previews are blocked while pending quarantine transactions exist. Recovery is idempotent.

## Snapshot retention and pins

- Durable pins are read through `PortableDataSnapshotPinStore.planRetention`.
- Pinned snapshots are retained by the existing retention planner.
- The GC service exposes the retention proposal but does not delete manifests or snapshot records.
- Objects are considered referenced if any manifest in the complete history names their SHA-256, including snapshots that the retention proposal suggests pruning. This intentionally prevents collection until a future history-compaction workflow safely removes or rewrites those references.

## Non-goals and limitations

- JVM NIO filesystem adapter only; no Android Storage Access Framework adapter.
- No APK build was added or requested.
- Root locking coordinates cooperating ORION writers; it is advisory and cannot stop a hostile/non-cooperating process with direct write access. Keep the ORION data root private.
- Directory fsync is best-effort and filesystem/hardware power-loss guarantees vary.
- Quarantine is a recovery mechanism, not an independent backup against disk failure.
- Snapshot manifest deletion, history compaction, cross-device GC coordination and physical-device validation remain out of scope.
- The GC's trust verifier must be backed by a public key pinned independently of the snapshot directory and a monotonic history anchor protected independently of that directory. A key, signature, or high-water mark shipped only inside the same untrusted data root is not a trust anchor.
- The concrete signature store implements per-manifest Ed25519 verification but intentionally refuses history-completeness verification when no external monotonic anchor is supplied. This leaves destructive cleanup disabled by default until the protected anchor is integrated.
- The inspector may create its root-lock coordination file under `.orion-staging/`; it does not alter data/, manifests or object contents during inspection.

## Tests added

`PortableDataSnapshotGcServiceTest` covers read-only preview, mandatory confirmation, successful orphan cleanup and durable audit, stale preview rejection after a new snapshot references an object, content-address mismatch, hash-budget exhaustion, pin-aware retention preview without manifest deletion, unsigned-manifest deletion blocking, signed-history rollback rejection, interrupted pre-commit rollback, post-commit recovery, durable audit outcomes and idempotent empty recovery. Six signature-store tests cover signing, mismatched keys, alternate trust keys, tampering, replacement refusal and the requirement for an external history anchor.

Tests are added but must not be described as passing until the JVM-only Gradle workflow actually executes them.


## Raccordement Android — 29/11/2026

Le worker WorkManager signe désormais les snapshots nouveaux et complète les signatures manquantes sur les snapshots historiques lorsque la clé active ou une clé de confiance antérieure permet de vérifier la chaîne. Il n'avance l'ancre anti-rollback qu'après vérification de la séquence complète et de ses générations. Le centre de sauvegarde propose un aperçu GC, une étape de confirmation séparée et la récupération explicite des transactions en quarantaine. L'exécution reste fail-closed si l'historique n'est pas signé/confié. Les manifestes ne sont toujours jamais supprimés par le GC.

Le contrôle UI et l'intégration sont source seulement : compilation, tests et exécution Android non effectués.
