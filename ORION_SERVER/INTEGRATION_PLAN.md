# ORION SERVER — staged integration plan

## Stage 0 — preservation and classification
- [x] Dedicated branch created from the approved source commit.
- [x] 77 selected source files copied under `ORION_SERVER/source/`.
- [x] Source blob SHA values verified with zero mismatches.
- [x] Initial domain classification and architecture documents added.
- [ ] Complete caller/import graph, tests and duplicate implementation audit.

## Stage 1 — contracts and portable shell
- Define canonical request/response, task state, capability, permission and error schemas.
- Implement config/path abstraction and host adapter interfaces.
- Implement server lifecycle, loopback API, auth, health and graceful shutdown.
- Add contract tests before importing domain code.

## Stage 2 — CORE and safe minimum vertical slice
- Select one server-side CORE implementation and wrap other platform variants as adapters only where necessary.
- Integrate one deterministic capability and one local model gateway behind CORE.
- Verify one-active/one-waiting admission, authorization and result validation.

## Stage 3 — durable foundations
- Add explicit memory repository, key custody adapter, schema versioning, backup and recovery.
- Add knowledge catalogue and Kiwix integration with explicit acquisition consent.
- Add document parsing and evidence-preserving research adapters.

## Stage 4 — advanced capabilities
- Scientific engines and numerical backends.
- Skills and specialist agents under CORE authorization.
- Controlled automation, sync and multi-device support.
- Optional OCR, vision and native Kiwix backends.

## Stage 5 — clients and deployment
- Web UI connects only through the stable API.
- APK connects as a client/device adapter.
- Termux Widget manages start/status/stop/recovery without owning server logic.
- Build reproducible Termux and PC installers and migration/export tooling.

## Stage 6 — release gates
- Unit, contract, integration, security, recovery and load tests.
- Clean-install and upgrade/rollback on Termux ARM64 and PC Linux.
- No feature marked complete without evidence from its corresponding test gate.

## Sequencing constraint
Do not integrate all domains at once. Complete one vertical slice at a time; preserve source snapshots and commit each coherent, tested stage atomically.
