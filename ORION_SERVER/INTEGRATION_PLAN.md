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
- [x] Add explicit lazy adaptive Qwen adapter that reuses the preserved single-model memory-aware manager; no model is started during server composition.
- [x] Add versioned client handshake for Android APK, web and Termux-local clients.
- [x] Add read-only resource telemetry and execution profile reporting.
- [x] Add a same-origin local web console and a bounded authenticated Termux terminal client.
- [x] Add transactional installer and guarded start/stop launchers; static shell validation still pending.
- [ ] Re-run the final CI matrix and validate clean Termux/Linux PC install, start, stop and recovery.

## Stage 2 — first capability integrations
- [x] Reuse existing deterministic calculator through a lazy source adapter.
- [x] Reuse existing knowledge-library status through a lazy source adapter.
- [x] Add optional localhost-only Qwen gateway as subordinate language capability.
- [x] Integrate bounded web search via the preserved fixed-origin provider, with URL normalization, source ranking and evidence/freshness metadata; no linked pages are fetched and no knowledge is auto-saved.
- [ ] Add bounded full-page retrieval/content extraction and CORE synthesis with source verification.
- [x] Integrate a bounded, authenticated, in-memory document parsing endpoint through canonical CORE (TXT/Markdown/CSV/JSON/HTML/DOCX/ODT; optional PDF; OCR disabled).\n- [ ] Connect APK document attachment transport and local parser parity.\n- [ ] Integrate consent-aware encrypted memory after key-custody and security contracts are covered.
- [ ] Integrate Kiwix acquisition with explicit confirmation and integrity gates.

## Stage 3 — V2 DATA FABRIC
- [x] Add a configurable persistent DATA root with a versioned schema manifest.
- [x] Create separated memory, conversations, knowledge, documents, backups, vault and index areas without deleting existing content.
- [x] Enforce private directory/file modes, symlink/type checks, atomic manifest writes and a process lock.
- [x] Initialize DATA fabric during server composition and expose readiness as a CORE capability.
- [ ] Connect portable memory repository and service through a consent-aware CORE adapter.
- [ ] Add passphrase/key-custody lifecycle and encrypted-at-rest operation with declared optional dependencies.
- [ ] Connect durable conversation history with explicit persistence policy and bounded retrieval.
- [ ] Connect knowledge/document indexing, explicit chunk selection, durable import and export without bypassing CORE.
- [ ] Add verified backup, restore, integrity inspection and recovery workflows.

## Stage 4 — advanced capabilities
- [ ] Scientific engines and pluggable numerical backends.
- [ ] Specialist agents/skills under CORE authorization.
- [ ] Controlled automation, sync and multi-device support.
- [ ] Optional OCR, vision and native Kiwix backends.

## Stage 5 — clients and deployment
- [x] Initial local web console through the stable API (full product UI remains to evolve).
- [ ] APK gateway candidate implemented and JVM-tested in PR #85; merge and on-device pairing/task verification pending.
- [ ] Termux Widget for lifecycle/status/recovery.
- [x] Initial atomic Termux/Linux installer and guarded lifecycle scripts; clean-install/upgrade/rollback validation pending.
- [ ] Migration/export and full deployment recovery tests.

## Stage 6 — release gates
- [ ] Unit, contract, integration, security, recovery, portability and load tests.
- [ ] Clean-install and upgrade/rollback on Termux ARM64 and PC Linux.
- [ ] Mark features complete only with test evidence.

Work sequentially, one coherent vertical slice at a time. Keep source snapshots immutable.
