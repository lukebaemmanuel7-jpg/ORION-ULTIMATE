# ORION SERVER — staged integration plan

## Stage 0 — preservation and classification
- [x] Dedicated branch created from approved source commit.
- [x] Selected implementations preserved under `source/`.
- [x] Direct internal imports discovered in selected Termux runtime and added.
- [x] 49 selected Termux tests and 10 active shared-core/web tests preserved.
- [x] Architecture, domain map, dependency register, security baseline, portability contract and validation gates documented.
- [ ] Finish dynamic import, native dependency and caller graph audit.

## Stage 1 — contracts and portable shell
- [ ] Define canonical request/response, task state, capability, permission and error schemas.
- [ ] Implement external configuration and path abstraction.
- [ ] Implement portable host adapter interfaces.
- [ ] Implement server lifecycle, loopback API, authentication, health and graceful shutdown.
- [ ] Add API contract tests before importing domain code.

## Stage 2 — CORE and safe vertical slice
- [ ] Select one server-side CORE authority; wrap platform variants only where justified.
- [ ] Integrate one deterministic capability and one local model gateway behind CORE.
- [ ] Verify one-active/one-waiting admission, authorization, validation and cancellation.

## Stage 3 — durable foundations
- [ ] Memory repository, key custody adapter, schema versioning, backup and recovery.
- [ ] Knowledge catalogue/Kiwix with explicit acquisition consent.
- [ ] Document parsing and evidence-preserving research adapters.

## Stage 4 — advanced capabilities
- [ ] Scientific engines and pluggable numerical backends.
- [ ] Specialist agents/skills under CORE authorization.
- [ ] Controlled automation, sync and multi-device support.
- [ ] Optional OCR, vision and native Kiwix backends.

## Stage 5 — clients and deployment
- [ ] Web client through the stable API.
- [ ] APK as client/device adapter.
- [ ] Termux Widget for lifecycle/status/recovery.
- [ ] Reproducible Termux and PC installers, upgrade/rollback and migration/export.

## Stage 6 — release gates
- [ ] Unit, contract, integration, security, recovery, portability and load tests.
- [ ] Clean-install and upgrade/rollback on Termux ARM64 and PC Linux.
- [ ] Mark features complete only with test evidence.

Work sequentially, one coherent vertical slice at a time. Keep source snapshots immutable.
