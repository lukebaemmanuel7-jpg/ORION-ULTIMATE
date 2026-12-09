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
- Existing encrypted outbox payloads and replay fingerprints are not yet
  physically purged on revocation. They remain non-deliverable through the
  Android coordinator because every exchange is re-authorized under the shared
  lock; same-device re-pairing is blocked by the permanent tombstone. A later
  cleanup job should purge the revoked peer's queued payloads and replay state,
  but cleanup is not part of the security boundary.
- Revocation-event network transport, retry, and authenticated ACK between
  Android and Termux remain unimplemented.
- Instrumentation tests have been added but have not yet been executed. No
  Android build or physical-device validation is claimed.

## Test coverage added

The Android instrumentation tests cover signature-verified application,
permission removal, strict registry-version progression, future-timestamp
rejection, exact replay, same-event-ID/different-content rejection, reload
persistence, refusal to re-pair the revoked identity, and serialization of an
authorized transport section against concurrent revocation. Tests are added,
not executed.
