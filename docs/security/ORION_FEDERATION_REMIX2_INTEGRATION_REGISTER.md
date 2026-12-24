# ORION Federation — Remix 2 Integration Register

Date: 2026-12-24
Target branch: `orion-ultimate-remix2`
Base: `orion-ultimate-remix1` at `48a6a40ca4677be202a577febddb5526a6a8487b`

## Scope

Remix 2 is the isolated integration line for federation hardening. It preserves the existing P-256 trust architecture and integrates compatible security guarantees from the federation hardening work. It must not replace the existing protocol with the incompatible Ed25519/SQLite prototype.

## Verified baseline

The branch already contains:
- `termux-runtime/orion_federation_authority_policy.py`: root-signed authority manifest decoding, exact pinned peer-key checks, constrained revocation capability, bounded manifest size, duplicate-key rejection, and monotonic manifest metadata.
- `termux-runtime/orion_federation_root_verifier.py`: out-of-band P-256 root key verification with independently pinned SHA-256 fingerprint and private-file checks.
- `termux-runtime/orion_federation_revocation_https_handler.py`: bounded revocation request adapter with injected request authentication, issuer-authority verification, signature verification, durable registry application, and signed ACK generation.
- `termux-runtime/orion_federation_revocation_wire.py`: canonical revocation wire format and strict decoding.
- `termux-runtime/orion_federation_startup.py`: read-only, fail-closed startup diagnostics.
- Android-specific Keystore and outbox implementations, plus instrumentation tests.
- `termux-widget/server/orion_termux_bridge.py`: local bridge currently exposes chat/status routes; the federation revocation route is not yet wired into this HTTP server.

## Compatibility decision

The separate v3 hardening prototype uses Ed25519 and a distinct SQLite policy/ACK format. The current ORION federation protocol uses P-256/ECDSA and an existing authenticated trust registry. Directly copying the prototype would create incompatible keys, signatures, persistence semantics, and wire contracts. Only security properties are to be ported where absent; protocol primitives and existing public contracts remain unchanged.

## Integration sequence

1. **Bridge wiring**
   - Add a dedicated revocation endpoint to the existing Termux bridge.
   - Keep loopback/origin validation.
   - Use a federation-specific authentication adapter; never treat the ordinary bridge bearer as revocation authority.
   - Reject missing/unprovisioned handlers with a generic unavailable response.
   - Enforce a strict body limit before reading/parsing.
   - Do not acquire the Qwen inference lock for revocation.
   - Keep chat/status authorization and behavior unchanged.
2. **Lifecycle/provisioning**
   - Connect the root verifier, signed manifest store, authority policy, registry, and handler through one explicit startup factory.
   - Keep provisioning opt-in and fail closed when root fingerprint, signed manifest, registry, or signing adapter is absent.
   - Do not infer hardware-backed protection from Termux software key storage.
3. **CORE governance**
   - Expose revocation only through an authorized CORE-controlled operation.
   - Keep peer synchronization permission separate from administrative revocation authority.
   - Ensure CORE validates authorization, policy, result, and audit provenance before reporting success.
4. **Tests**
   - Add bridge integration tests for missing handler, origin rejection, invalid federation credentials, malformed/oversized body, valid signed revocation, handler failure, and isolation from the inference lock.
   - Add startup/provisioning integration tests proving no activation on missing or invalid root/manifest/registry.
   - Run targeted Python tests and the relevant TypeScript/Kotlin suites; report exact commands and results.
5. **Recovery and review**
   - Keep changes atomic and reviewable on this branch.
   - Create a recovery checkpoint after each validated batch.
   - Do not merge into `orion-ultimate-remix1` or `main` without a separate explicit instruction.

## Current status

- [x] Create `orion-ultimate-remix2` from the authorized `orion-ultimate-remix1` head.
- [x] Inspect the existing root verifier, authority policy, revocation handler, wire codec, startup diagnostics, Android Keystore files, CORE entry point, and Termux bridge.
- [x] Record the protocol compatibility decision and integration sequence.
- [ ] Wire the federation revocation handler into the Termux bridge.
- [ ] Connect explicit startup provisioning and fail-closed lifecycle.
- [ ] Verify CORE authorization and audit integration.
- [ ] Add and run end-to-end integration tests.
- [ ] Create final recovery checkpoint and review the branch diff.

No claim of end-to-end activation is made until the unchecked items are implemented and tested.
