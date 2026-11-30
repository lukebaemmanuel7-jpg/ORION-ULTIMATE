# ORION Termux launch readiness

Branch: `architecture/adaptive-multiplatform-core-v2`  
PR: #12 (draft; do not merge before validation)

This file is the operational checklist for the Termux replacement experience.
A source implementation is not considered operational until its test is run and
its behaviour is checked on the target Infinix X6725.

## P1 — Consolidate installation
- [x] Shared `ORION_DATA_ROOT` convention is used by the Termux launcher and shortcut.
- [ ] Provide one idempotent installer for Termux packages, Python dependencies,
      model files and configuration without overwriting existing user data.
- [ ] Verify current installation paths and migrate legacy data only through
      an explicit reviewed migration.
- [ ] Execute installer twice and prove the second run is non-destructive.

## P2 — Local model launcher
- [x] Add explicit environment-based llama.cpp server and model path configuration.
- [x] Verify GGUF size and mandatory SHA-256 before loading; the model is hashed in 1 MiB blocks and rejected on mismatch.
- [x] Add a single-process Qwen supervisor with bounded context/thread settings and loopback bind.
- [x] Ensure startup/import failures enter one cleanup scope so an owned Qwen process is stopped.
- [x] Wait for the local `/health` endpoint with a bounded startup timeout.
- [x] Add graceful terminate/kill cleanup for the process managed by this launcher; device restart/orphan acceptance still pending.
- [ ] Measure peak RAM and temperature on the Infinix X6725.

## P3 — ORION API
- [ ] Audit the existing port 8002 service and establish one authoritative API.
- [ ] Connect its health and conversation routes to `OrionTermuxRuntime`.
- [ ] Ensure errors, timeouts and unavailable model states are surfaced honestly.
- [ ] Verify no public/LAN bind by default.

## P4 — JARVIS interface
- [x] Added a responsive loopback-only web console in `orion_termux_web.py`.
- [x] Added local status and conversation endpoints with bounded JSON input.
- [x] Added `--web` mode to the Termux entry point.
- [x] Changed the Widget script to request the web interface.
- [x] Use a dedicated ~/.orion-env file instead of sourcing interactive ~/.bashrc from the Widget shortcut.
- [x] Add run_termux_checks.sh for Python compilation, Bash syntax and unit-test execution.
- [ ] Run the focused web-console tests on Termux (source added; repository suite execution pending).
- [ ] Verify browser opening and mobile layout on Android.
- [ ] Connect remaining screens: memory, documents, skills, automations, settings,
      model controls and voice controls.
- [x] Add bounded `/api/history` endpoint and restore persisted turns in the JARVIS console when conversation persistence is enabled.
- [x] Add a restart-persistence integration test for opted-in conversation history (execution pending).

## P5 — Shared memory
- [ ] Inspect current portable repository and legacy Termux databases.
- [x] Verify Termux portable storage path against Kotlin `<root>/data/` and Android `filesDir/data/` contract.\n- [x] Correct default root to `$HOME/ORION_DATA` to prevent accidental `data/data/` nesting.\n- [x] Enforce private 0700 directory and 0600 lock permissions in the Termux portable repository.
- [ ] Add explicit, recoverable migration from legacy stores; never silently move
      or delete source databases.
- [ ] Complete versioned snapshots before enabling remote conflict strategies.
- [x] Add tests for restart layout, repeated conversation turns and private permissions (execution pending).\n- [ ] Test corruption recovery, quotas and migration from legacy stores.

## P6 — Feature adapters
- [x] Optional bounded pypdf PDF text extraction adapter and tests.
- [x] Explicit PDF OCR adapter using Poppler + Tesseract with page, render-size and timeout bounds.
- [x] Offline dictionary translation reports its partial quality and measured coverage; no full-translation claim.
- [ ] Run real Web provider tests, with explicit user selection before saving.
- [ ] Supply and test concrete skill handlers; empty handler maps are not full
      phone-action integration.
- [ ] Verify document import is selected-file-only and bounded.

## P7 — Voice
- [ ] Verify Termux:API package/app pairing and Android microphone permission.
- [ ] Test one-shot speech recognition after explicit user enablement.
- [ ] Test French TTS and graceful fallback when Termux:API is absent.
- [ ] Keep microphone off by default; no background listening.

## P8 — Service supervisor
- [ ] Implement PID/lock ownership and health supervision for Qwen, API and UI.
- [ ] Add bounded startup sequencing, readiness checks and rollback on failure.
- [ ] Add explicit stop/restart/status commands.
- [ ] No hidden daemon or automatic microphone activation.

## P9 — One-touch shortcut
- [x] Widget shortcut now starts the Termux entry point with `--web`.
- [x] Widget starts managed Qwen then the local UI; legacy port 8002 API is not required by this direct runtime path.
- [ ] Handle already-running instances and stale locks safely (supervisor reuses healthy external Qwen, but no global PID/lock supervisor yet).
- [ ] Verify Termux:Widget installation and launcher permissions on-device.
- [ ] Verify browser opens directly to the local JARVIS console.

## P10 — Device acceptance
- [ ] Run all Termux Python tests.
- [ ] Run all sync/federation tests.
- [ ] Test cold boot, app relaunch, force-stop, low-memory and model failure.
- [ ] Verify data persistence after restart and safe shutdown.
- [ ] Record RAM, storage, temperature, ports and logs from the Infinix X6725.
- [ ] Do not call the release functional until all acceptance checks pass.

## Current validation truth
- Web console source and six focused tests: ADDED; NOT RUN.\n- PDF/OCR adapter tests: ADDED; 4 isolated adapter checks PASS in this development container, including real pypdf + Poppler + Tesseract smoke test; full repository test file NOT RUN.\n- Widget installer and generated shortcut: bash syntax and temporary-HOME generation PASS in this development container; Termux:Widget device test NOT RUN.
- Qwen supervisor source and four focused tests: ADDED; NOT RUN.
- Conversation restart-persistence integration test: ADDED; NOT RUN.
- Local validation runner: ADDED; NOT RUN (must be executed in Termux).
- Python test suite: NOT RUN in this development session.
- Qwen, API 8002, browser, Widget and voice: NOT TESTED on device.
- Android build and Infinix acceptance: NOT TESTED.
- No claim of a complete or launch-ready Termux build is made here.


## Additional work in this iteration
- Added `orion_qwen_supervisor.py` and its focused tests.
- Added `--manage-model` to the Termux entry point; the Widget now requires explicit `ORION_LLAMA_SERVER` and `ORION_GGUF_MODEL` paths and starts Qwen before the UI.
- Added `docs/TERMUX_QUICK_START.md` with setup steps.
- All newly added tests remain NOT RUN in this session; no Termux shell or target phone was available.
- The old API port 8002 is not part of this new direct runtime + web console path; no claim is made that the separate API service is started.

- Runtime status now exposes whether conversation persistence is enabled; the web console can display it in a later UI pass.


## Latest audit and correction pass
- Launcher lifecycle: moved model-client import and runtime construction inside the supervisor cleanup scope. A failure after Qwen startup now reaches the same guaranteed cleanup path.
- Widget environment: stopped sourcing arbitrary interactive ~/.bashrc commands. The shortcut now reads only ~/.orion-env; the quick-start guide documents the dedicated file and its permissions.
- Added a restart-persistence integration test that opens the same data root in a second runtime instance and checks that both conversation turns remain.
- Added a local runner: bash run_termux_checks.sh. It compiles Python sources, checks installer shell syntax, then runs the complete Termux-runtime unittest discovery set. It does not load the GGUF model or modify user data.
- Static source review completed for the launcher, shortcut, web console and Qwen supervisor. Automated execution remains NOT RUN because no live Termux shell or repository checkout is available in this session.


## Latest shared-data, document and history iteration
- Confirmed the portable Kotlin repository stores files under `<root>/data/<area>/<domain>/`;
  the Termux adapter follows the same contract. The old Termux default pointed at
  `$HOME/ORION_DATA/data`, which would have created `data/data/`; corrected the
  launcher and Widget default to the container root `$HOME/ORION_DATA`.
- Termux portable memory now applies private directory permissions (0700) and a
  private lock file (0600). Added tests for permissions, symlink-root rejection
  and expected shared data layout.
- Conversation records now receive unique turn identities, so repeating the
  same exact question no longer overwrites the earlier turn. Added a bounded
  recent-history service, a loopback-only `/api/history` endpoint and UI restore.
- Added optional pypdf extraction and explicit PDF OCR via Poppler/Tesseract.
  OCR is only activated by `/document --ocr PATH`; it renders at most 8 pages
  at a maximum 1600-pixel dimension and limits each command's runtime.
- Offline translation output now includes its quality label and coverage so a
  dictionary-only partial result cannot be mistaken for a full translation.
- Executed an isolated adapter verification in the development container:
  4 unit checks PASS; real pypdf extraction PASS; real Poppler rendering plus
  Tesseract OCR PASS. Also generated the Widget shortcut under a temporary HOME
  and validated both installer and generated script with `bash -n` (PASS).
- These are focused local checks, not a full repository test run and not an
  Infinix/Termux acceptance test. Full Termux suite remains NOT RUN.


## Latest shared-data, document and history iteration
- Confirmed the portable Kotlin repository stores files under `<root>/data/<area>/<domain>/`; Termux follows the same contract. Corrected the old default from `$HOME/ORION_DATA/data` to container root `$HOME/ORION_DATA`, preventing `data/data/` nesting.
- Termux portable memory now applies private directory permissions (0700) and a private lock file (0600). Added tests for permissions, symlink-root rejection and expected shared data layout.
- Conversation turns now have unique IDs, so repeating an identical question no longer overwrites the earlier turn. Added a bounded recent-history service, a loopback-only `/api/history` endpoint and UI restoration.
- Added optional pypdf extraction and explicit PDF OCR via Poppler/Tesseract. OCR is only activated with `/document --ocr PATH`; rendering is capped at 8 pages and 1600 pixels with bounded command timeouts.
- Offline translation output now includes quality and coverage, so dictionary-only partial results are not presented as complete translations.
- Confirmed the Qwen supervisor requires `ORION_GGUF_SHA256`, hashes the model in 1 MiB blocks, and rejects mismatches before spawning llama-server.
- Executed isolated adapter checks in the development container: 4 tests PASS; real pypdf extraction PASS; real Poppler rendering plus Tesseract OCR PASS. Generated the Widget shortcut under a temporary HOME and validated both installer and generated script with `bash -n` (PASS).
- These focused checks are not a full repository test run and not an Infinix/Termux acceptance test. Full Termux suite remains NOT RUN.
