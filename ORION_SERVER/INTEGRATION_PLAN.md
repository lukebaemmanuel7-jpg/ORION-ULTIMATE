# ORION SERVER — staged integration plan

## Stage 0 — preservation and classification
- [x] Dedicated branch created from approved source commit.
- [x] Selected implementations preserved under `source/`.
- [x] Direct internal imports discovered in selected Termux runtime and added.
- [x] Selected Termux and active shared-core/web tests preserved.
- [x] Architecture, domain map, dependency register, security baseline, portability contract and validation gates documented.
- [ ] Finish dynamic import, native dependency and caller graph audit.

## Stage 1 — canonical CORE and portable shell
- [x] Select one server-side CORE authority; legacy multi-lane CORE is not instantiated.
- [x] Enforce one active top-level request and at most one waiting request.
- [x] Create loopback-first HTTP API, token authentication, bounded JSON input and health/status/capability endpoints.
- [x] Externalize home/data/model/cache/log paths and host/port/profile configuration.
- [x] Add local-only optional model gateway.
- [x] Python 3.10–3.13 compilation and unit/API tests pass in GitHub Actions.
- [ ] Clean Termux and Linux PC install/start/stop/recovery.

## Stage 2 — first capability integrations
- [x] Reuse existing deterministic calculator through a lazy source adapter.
- [x] Reuse existing knowledge library status through a lazy source adapter.
- [x] Route both through canonical CORE.
- [x] Add optional localhost-only Qwen gateway as subordinate language capability.
- [ ] Integrate research, document parsing and memory after permissions, dependencies and security contracts are covered.
- [ ] Integrate Kiwix acquisition with explicit confirmation and integrity gates.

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
