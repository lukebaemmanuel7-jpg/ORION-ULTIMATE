# Snapshot restore publisher

The JVM snapshot restore pipeline now has four explicit phases:

1. `PortableDataSnapshotRestorePlanner` creates a deterministic plan and records the expected live state (absent, or exact size + SHA-256).
2. `PortableDataSnapshotRestoreStaging` revalidates the snapshot manifest and every referenced object, then copies only CREATE/REPLACE payloads into a private staging batch.
3. `PortableDataSnapshotRestorePublisher` checks that the plan and batch identities match, obtains a `PortableDataStagingStore` session, and rechecks every live compare-and-swap precondition while the filesystem store holds the shared root lease.
4. `PortableDataFileSystemStore` publishes the staged set through its PREPARED journal, backups, atomic file moves, COMMITTED marker, rollback and startup recovery.

## Staging lifecycle isolation

Restore batches are stored under the dedicated root `.orion-restore-staging/`, not the import transaction root `.orion-staging/`. This separation is required because `PortableDataFileSystemStore` performs startup recovery over its own transaction root and removes abandoned sessions that have no transaction journal. A live restore batch has not yet entered that journaled transaction lifecycle and must never be treated as an abandoned import session.

The snapshot stager still acquires the shared root lock while verifying the snapshot and creating the batch. The publisher later acquires the same lock through the filesystem store before checking live compare-and-swap preconditions and publishing. Closing the batch removes only its dedicated restore staging directory.

A regression test constructs the filesystem store after staging, confirms the staged payload remains present, and then completes publication.

## Safety properties

- A plan that is not READY, has unresolved conflicts, duplicates targets, contains non-canonical paths or invalid fingerprints, or does not match the staged batch is rejected.
- The publisher freezes the caller-provided operation list before validation so later mutation of a mutable list cannot change the checked transaction.
- Each action must carry its matching CAS shape: CREATE = ABSENT/no prior fingerprint; REPLACE = PRESENT/exact prior fingerprint; KEEP_IDENTICAL = PRESENT/fingerprint identical to the snapshot.
- CREATE requires the target to remain absent.
- REPLACE requires the exact previously observed live size and SHA-256 to remain unchanged.
- KEEP_IDENTICAL is rechecked against the snapshot fingerprint and requires no staged payload.
- Staged payloads must be the exact canonical file paths owned by the batch's private payload directory; symlinks and external payload paths are rejected.
- Staged payloads are checked again immediately before they are copied into the transaction session.
- Publication uses the existing write-ahead transaction journal. A failed commit requests rollback; incomplete rollback is preserved by the store's existing recovery safeguards.
- The publisher does not own or close the caller's restore batch. The caller closes it after the result is handled.

## Scope and limitations

- This implementation is JVM NIO only. It is not an Android Storage Access Framework publisher.
- The shared root lock serializes cooperating ORION writers. It is an advisory filesystem lock, not a defense against a hostile process that can write directly into the private ORION root. The root must remain private; non-cooperating external mutation remains a TOCTOU limitation.
- Directory fsync remains best-effort and cannot promise survival of every hardware or filesystem failure.
- The publisher uses the existing store's REPLACE transaction after checking the restore plan's exact live preconditions under the shared root lease. Do not use the generic import conflict policy as a substitute for constructing an explicit restore plan.
- No cleanup/GC of snapshot objects is performed by publication.
- JUnit/Gradle, Android/NDK, SAF, crash-injection and Infinix device validation must be run in a suitable build environment before this component is considered release-ready.

## Tests added

Focused tests cover CREATE publication, explicit REPLACE, stale live-state rejection without overwriting newer bytes, malformed CAS preconditions, payloads outside the batch-owned staging directory, staged-payload tampering, rollback after an injected mid-publication failure, and preservation of a live restore batch across filesystem-store startup recovery. Eight tests are added but have not been executed in the current environment.
